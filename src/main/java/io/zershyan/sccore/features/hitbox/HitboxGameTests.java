package io.zershyan.sccore.features.hitbox;

import com.mojang.authlib.GameProfile;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.events.RegisterAnimationMovementsEvent;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.Objects;
import java.util.UUID;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

@PrefixGameTestTemplate(false)
public final class HitboxGameTests {
    private static final ResourceLocation ARM = SCCore.id("gametest/extended_arm");
    private static final ResourceLocation SHIFT = SCCore.id("gametest/through_wall");
    private static final ResourceLocation OUTSIDE = SCCore.id("gametest/outside_body");
    private static final ResourceLocation DASH = SCCore.id("gametest/arm_dash");
    private static final ResourceLocation LOOK = SCCore.id("gametest/limited_head");
    private static final ResourceLocation RIGHT = SCCore.id("gametest/right_half_turn");
    private static final ResourceLocation LEFT = SCCore.id("gametest/left_half_turn");

    public static void registerPoses(RegisterAnimationMovementsEvent event) {
        event.registerPose(ARM, AnimationClip.builder(10).key(LEFT_ARM, PITCH, 0, -90).key(LEFT_ARM, ROLL, 0, 0).build());
        event.registerPose(SHIFT, AnimationClip.builder(10).key(ROOT, Z, 0, -48).build());
        event.registerPose(OUTSIDE, AnimationClip.builder(10).key(ROOT, Z, 0, -96).build());
        event.registerPose(LOOK, AnimationClip.builder(10).key(HEAD, PITCH, 0, 5).key(HEAD, PITCH_MAX, 0, 15)
                .key(HEAD, YAW, 0, -10).key(HEAD, YAW_MAX, 0, 30).build());
        event.registerPose(RIGHT, AnimationClip.builder(10).key(HEAD, YAW, 0, 10).key(HEAD, YAW_MAX, 0, 180).build());
        event.registerPose(LEFT, AnimationClip.builder(10).key(HEAD, YAW, 0, 10).key(HEAD, YAW_MIN, 0, -180).build());
        event.register(DASH, AnimationClip.builder(2).key(LEFT_ARM, PITCH, 0, -90).key(LEFT_ARM, ROLL, 0, 0)
                .movement(AnimationClip.MovementChannel.Z, 0, 0).movement(AnimationClip.MovementChannel.Z, 1, 4).build());
    }

    private static BlockPos floor(GameTestHelper test) {
        var floor = test.absolutePos(BlockPos.ZERO).above(5);
        var level = test.getLevel();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 3; z++) level.setBlockAndUpdate(floor.offset(x, 0, z), Blocks.STONE.defaultBlockState());
            for (int y = 1; y <= 3; y++) level.setBlockAndUpdate(floor.offset(x, y, 2), Blocks.STONE.defaultBlockState());
        }
        return floor;
    }

    private static Vec3 place(ServerPlayer player, BlockPos floor) {
        var position = Vec3.atBottomCenterOf(floor.above());
        player.absMoveTo(position.x, position.y, position.z, 0, 0);
        player.yBodyRot = player.yHeadRot = 0;
        return position;
    }

    private static FakePlayer actor(GameTestHelper test) {
        return new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "body-test"));
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void rotatedArmStopsMovement(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var animation = SCCoreApi.animations(player);
        animation.play(DASH, DASH, 2);
        test.startSequence().thenExecuteAfter(1, () -> {
            AnimationMovementHandler.advance(player);
            var bounds = PlayerContacts.searchBox(player);
            double travel = player.getZ() - start.z;
            test.assertTrue(travel > 0.8 && travel < 1.0 && Math.abs(bounds.maxZ - start.z - 1.5) < 1e-4,
                    "移动轨道应由伸出的手臂挡住，而非原版框：" + travel + " / " + bounds);
            animation.clear();
        }).thenSucceed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void solidWallAndFloor(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(SHIFT, SHIFT, 10);
        var bounds = PlayerContacts.searchBox(player);
        test.assertTrue(bounds.maxZ <= start.z + 1.50001 && bounds.maxZ > start.z + 1.49, "动画应停在入口侧：" + bounds);
        SCCoreApi.animations(player).clear();
        player.setPos(start.add(0, -0.125, 0));
        player.move(MoverType.SELF, new Vec3(0, -2, 0));
        test.assertTrue(Math.abs(player.getY() - start.y) < 1e-5, "脚已压入地板时应向上脱离：" + player.position());
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void outsidePoseFollowsMovement(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(OUTSIDE, OUTSIDE, 10);
        var center = PlayerContacts.searchBox(player).getCenter();
        var step = new Vec3(0.375, 0, 0);
        player.move(MoverType.SELF, step);
        test.assertTrue(player.position().distanceToSqr(start.add(step)) < 1e-10, "超界姿态不应冻结空地平移");
        test.runAfterDelay(1, () -> {
            var bounds = PlayerContacts.searchBox(player);
            test.assertTrue(bounds.intersects(player.getBoundingBox()) && bounds.getCenter().distanceToSqr(center.add(step)) < 1e-10,
                    "持续超界时，回退碰撞箱应随脚点移动而非留在原地：" + bounds);
            test.succeed();
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void outsidePoseAllowsFalling(GameTestHelper test) {
        var player = actor(test);
        var surface = place(player, floor(test));
        player.setPos(surface.add(0, 1, 0));
        SCCoreApi.animations(player).play(OUTSIDE, OUTSIDE, 10);
        player.removeData(SCCAttachments.BODY);
        player.move(MoverType.SELF, new Vec3(0, -0.375, 0));
        test.assertTrue(Math.abs(player.getY() - surface.y - 0.625) < 1e-5 && !player.onGround(), "无历史姿态时不得悬空");
        player.move(MoverType.SELF, new Vec3(0, -2, 0));
        test.assertTrue(player.onGround() && Math.abs(player.getY() - surface.y) < 1e-5, "回退碰撞箱应在地板上落地");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void outsidePoseStillStopsAtWall(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var animation = SCCoreApi.animations(player);
        animation.play(ARM, ARM, 10);
        double extent = PlayerBody.shape(player).bounds().maxZ;
        animation.play(ARM, OUTSIDE, 10);
        player.move(MoverType.SELF, new Vec3(0, 0, 4));
        double travel = player.getZ() - start.z;
        test.assertTrue(extent > 0.5 && travel > 0 && Math.abs(travel + extent - 1.5) < 1e-5,
                "超界后仍应由上一安全姿态的手臂挡墙：" + travel);
        test.succeed();
    }

    // FakePlayer 默认吞掉移动和传送确认包；只替换出站网络，入站走完整原版处理。
    private static final class MovementListener extends ServerGamePacketListenerImpl implements AutoCloseable {
        private @Nullable ClientboundPlayerPositionPacket correction;
        private @Nullable ClientboundContainerSetSlotPacket handCorrection;

        MovementListener(ServerPlayer player) {
            super(player.server, new Connection(PacketFlow.SERVERBOUND), player, CommonListenerCookie.createInitial(player.getGameProfile(), false));
            player.serverLevel().addNewPlayer(player);
        }

        @Override
        public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
            if (packet instanceof ClientboundPlayerPositionPacket position) correction = position;
            if (packet instanceof ClientboundContainerSetSlotPacket slot
                    && slot.getContainerId() == ClientboundContainerSetSlotPacket.PLAYER_INVENTORY) handCorrection = slot;
        }

        void moveTo(Vec3 target) {
            new ServerboundMovePlayerPacket.PosRot(target.x, target.y, target.z, 25, -10, true).handle(this);
        }

        void confirm(GameTestHelper test, Vec3 expected) {
            confirm(test, expected, 25, -10);
        }

        void confirm(GameTestHelper test, Vec3 expected, float yaw, float pitch) {
            var packet = correction;
            if (packet == null) {
                test.fail("未向客户端同步裁决位置");
                return;
            }
            test.assertTrue(expected.distanceToSqr(packet.getX(), packet.getY(), packet.getZ()) < 1e-10
                    && packet.getYRot() == yaw && packet.getXRot() == pitch, "位置修正包应携带实际落点与朝向");
            new ServerboundAcceptTeleportationPacket(packet.getId()).handle(this);
            correction = null;
            test.assertTrue(player.position().distanceToSqr(expected) < 1e-10, "确认后不应回退：" + player.position());
        }

        @Override
        public void close() {
            player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketRecoversFromFloor(GameTestHelper test) {
        var player = actor(test);
        var surface = place(player, floor(test));
        player.setPos(surface.add(0, -0.125, 0));
        try (var listener = new MovementListener(player)) {
            listener.moveTo(surface.add(0, -0.2, 0));
            test.assertTrue(player.position().distanceToSqr(surface) < 1e-10 && Math.abs(player.getKnownMovement().y - 0.125) < 1e-5,
                    "移动包不应撤销向上解穿：" + player.position() + " / " + player.getKnownMovement());
            listener.confirm(test, surface);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketSlidesAlongWall(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var contact = start.add(0, 0, 1.5 - PlayerBody.shape(player).bounds().maxZ);
        player.setPos(contact);
        try (var listener = new MovementListener(player)) {
            var slide = contact.add(0.25, 0, 0);
            test.assertTrue(test.getLevel().noCollision(player, player.getBoundingBox().move(0.25, 0, 0.125)), "测试终点应仅手臂触墙");
            listener.moveTo(slide.add(0, 0, 0.125));
            test.assertTrue(player.position().distanceToSqr(slide) < 1e-10 && player.getKnownMovement().distanceToSqr(0.25, 0, 0) < 1e-10,
                    "移动包应保留切向滑移、截断入墙分量：" + player.position() + " / " + player.getKnownMovement());
            listener.moveTo(contact);
            test.assertTrue(player.position().distanceToSqr(slide) < 1e-10, "确认前的旧移动包不得覆盖修正位置");
            listener.confirm(test, slide);
            listener.moveTo(contact);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(contact) < 1e-10, "确认后应能继续沿墙移动");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketRejectsNewCollision(GameTestHelper test) {
        var player = actor(test);
        var before = place(player, floor(test)).add(0, 0, 1.125);
        player.setPos(before);
        try (var listener = new MovementListener(player)) {
            listener.moveTo(before.add(0.25, 0, 0.125));
            test.assertTrue(player.position().equals(before), "原版碰撞箱新进入墙体时仍应拒绝整包");
            listener.confirm(test, before);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void animatedRaycast(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var source = actor(test);
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var from = start.add(0.33, 2.5, 0.5);
        var to = from.add(0, -3, 0);
        var area = new AABB(from, to).inflate(0.02);
        test.getLevel().addNewPlayer(player);
        try {
            var pick = ProjectileUtil.getEntityHitResult(source, from, to, area, e -> e == player, 9);
            var shot = ProjectileUtil.getEntityHitResult(test.getLevel(), source, from, to, area, e -> e == player, 0.3f);
            test.assertTrue(pick != null && shot != null && pick.getLocation().distanceTo(shot.getLocation()) < 1e-5, "原框外的手臂应可选取且能挡箭");
            test.succeed();
        } finally {
            test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void limitedHead(GameTestHelper test) {
        var player = actor(test);
        place(player, floor(test));
        player.setXRot(60);
        player.yBodyRot = 179;
        player.yHeadRot = -179;
        SCCoreApi.animations(player).play(LOOK, LOOK, 10);
        assertHead(test, player, 20, -8);
        test.assertTrue(player.getXRot() == 60 && player.yHeadRot == -179, "采样碰撞箱不应改写玩家角度");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void halfTurnHead(GameTestHelper test) {
        var ground = floor(test);
        for (int sign : new int[]{1, -1}) {
            var player = actor(test);
            place(player, ground);
            var layer = sign > 0 ? RIGHT : LEFT;
            for (int angle : new int[]{-180 * sign, 177 * sign}) {
                player.yHeadRot = angle;
                SCCoreApi.animations(player).play(layer, layer, 10);
                assertHead(test, player, 0, 10 + sign * Math.abs(angle));
            }
        }
        test.succeed();
    }

    private static void assertHead(GameTestHelper test, ServerPlayer player, float pitch, float yaw) {
        var fixed = new AnimationPose();
        fixed.blend(AnimationClip.builder(1).key(HEAD, PITCH, 0, pitch).key(HEAD, YAW, 0, yaw).build(), 0, 1);
        var expected = VanillaBody.model(false).sample(player, fixed).boxes().stream()
                .max(Comparator.comparingDouble(box -> box.center().y)).orElseThrow();
        test.assertTrue(PlayerBody.shape(player).boxes().stream().anyMatch(box -> box.turn(expected) > 0.99999
                && box.center().distanceTo(expected.center()) < 1e-5), "头部碰撞姿态不符，期望俯仰和偏航：" + pitch + " / " + yaw);
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void vanillaSwing(GameTestHelper test) {
        var player = actor(test);
        place(player, floor(test));
        var model = VanillaBody.model(false);
        double idle = model.sample(player, PlayerBody.REST).bounds().maxZ;
        player.attackAnim = 0.15f;
        var swinging = model.sample(player, PlayerBody.REST);
        test.assertTrue(swinging.bounds().maxZ > idle + 0.2, "服务端挥臂时未更新手部范围");
        test.succeed();
    }

    private static final class MeleeTarget extends FakePlayer implements AutoCloseable {
        int hits;
        boolean sneakingOnHit;

        MeleeTarget(GameTestHelper test, BlockPos ground) {
            super(test.getLevel(), new GameProfile(UUID.randomUUID(), "melee-target"));
            place(this, ground);
            SCCoreApi.animations(this).play(ARM, ARM, 10);
            test.getLevel().addNewPlayer(this);
        }

        @Override
        public void close() {
            serverLevel().removePlayerImmediately(this, Entity.RemovalReason.DISCARDED);
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            if (source.getEntity() instanceof ServerPlayer attacker && amount > 0) {
                hits++;
                sneakingOnHit = attacker.isShiftKeyDown();
            }
            return false;
        }
    }

    private static MovementListener attacker(GameTestHelper test, MeleeTarget target, double distance) {
        var player = actor(test);
        player.absMoveTo(target.getX() + distance, target.getY() + 1.29 - player.getEyeHeight(), target.getZ() + 0.48, -90, 0);
        return new MovementListener(player);
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePacketOrder(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            turn.handle(listener);
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "先转向应立即命中伸出的手臂");
            new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "没有对应转向不能凭目标编号命中");
            turn.handle(listener);
            test.assertTrue(target.hits == 2, "先攻击、后转向也应命中同一手臂");
            turn.handle(listener);
            test.assertTrue(target.hits == 2, "后续转向不能重复结算");
            new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
            attack.handle(listener);
            var step = listener.player.position().add(0, 0, 0.25);
            new ServerboundMovePlayerPacket.PosRot(step.x, step.y, step.z, 90, 0, false).handle(listener);
            test.assertTrue(target.hits == 3 && PlayerContacts.aimedPoint(listener.player, target, listener.player.getEyePosition()) == null,
                    "同包侧移与转向应使用点击时的眼位，不应改从侧移后瞄准");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedInput(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var eye = player.getEyePosition();
        var down = new Vec3(0, -1, 0);
        var input = new InteractionRay.Input(true, 7, new InteractionRay(eye, down));
        input.remember(player);
        test.assertTrue(InteractionRay.take(player, false, 7) == null, "物品视线不能用于攻击");
        input.remember(player);
        test.assertTrue(InteractionRay.take(player, true, 8) == null, "物品预测序号不匹配");
        for (var invalid : new InteractionRay[]{new InteractionRay(eye, Vec3.ZERO), new InteractionRay(eye, down.scale(2)),
                new InteractionRay(eye.add(Double.NaN, 0, 0), down), new InteractionRay(eye.add(3, 0, 0), down)}) {
            new InteractionRay.Input(true, 7, invalid).remember(player);
            test.assertTrue(InteractionRay.take(player, true, 7) == null, "无效射线被接受");
        }
        input.remember(player);
        var ray = InteractionRay.take(player, true, 7);
        if (ray == null) {
            test.fail("物品射线丢失");
            return;
        }
        var hit = ray.useItem(player, () -> Item.getPlayerPOVHitResult(player.level(), player, ClipContext.Fluid.NONE), null);
        test.assertTrue(hit.getBlockPos().equals(ground) && InteractionRay.itemHit(player, ClipContext.Fluid.NONE) == null,
                "物品没有从准星重新拾取或使用后泄漏射线");
        input.remember(player);
        test.runAfterDelay(2, () -> {
            test.assertTrue(InteractionRay.take(player, true, 7) == null, "过期输入不可复用");
            test.succeed();
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedBucket(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var level = test.getLevel();
        var vanilla = ground.south().above(2);
        var projected = ground.east().above();
        var eye = player.getEyePosition();
        var target = Vec3.atBottomCenterOf(projected);
        var outside = eye.add(2.5, 0, 0);
        var rejected = new InteractionRay(outside, target.subtract(outside).normalize());
        var valid = new InteractionRay(eye, target.subtract(eye).normalize());
        try (var listener = new MovementListener(player)) {
            player.setItemInHand(InteractionHand.MAIN_HAND, Items.WATER_BUCKET.getDefaultInstance());
            var predicted = rejected.useItem(player, () -> Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE),
                    () -> new InteractionRay.Input(true, 1, rejected).remember(player));
            test.assertTrue(predicted.getType() == HitResult.Type.BLOCK && predicted.getDirection() == Direction.UP
                    && predicted.getBlockPos().equals(projected.below()), "偏移眼位应预测在身侧放水");
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(vanilla).isEmpty() && level.getFluidState(projected).isEmpty()
                    && player.getMainHandItem().is(Items.WATER_BUCKET), "拒收补充射线后不能改在原版目标放水或消耗物品");
            player.noPhysics = true;
            new InteractionRay.Input(true, 2, valid).remember(player);
            player.noPhysics = false;
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 2, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(vanilla).isEmpty() && level.getFluidState(projected).isEmpty(),
                    "收包时不可用的射线不能在恢复后按原版结算");
            player.setItemInHand(InteractionHand.OFF_HAND, Items.WATER_BUCKET.getDefaultInstance());
            new InteractionRay.Input(true, 3, valid).remember(player);
            player.removeData(SCCAttachments.BODY);
            new ServerboundUseItemPacket(InteractionHand.OFF_HAND, 3, 0, 0).handle(listener);
            var correction = listener.handCorrection;
            test.assertTrue(correction != null && correction.getSlot() == Inventory.SLOT_OFFHAND && correction.getItem().is(Items.WATER_BUCKET)
                    && level.getFluidState(vanilla).isEmpty() && level.getFluidState(projected).isEmpty(), "快照失效后应拒收并校正副手物品");
            new InteractionRay.Input(true, 4, valid).remember(player);
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 4, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(projected).isSource() && level.getFluidState(vanilla).isEmpty(),
                    "合法补充射线应只在身侧放水");
            player.setItemInHand(InteractionHand.MAIN_HAND, Items.WATER_BUCKET.getDefaultInstance());
            new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 5, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(vanilla).isSource(), "没有补充射线的下一次使用仍走原版");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedBucketLostTargetMainHand(GameTestHelper test) {
        checkLostBucketTarget(test, InteractionHand.MAIN_HAND);
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedBucketLostTargetOffHand(GameTestHelper test) {
        checkLostBucketTarget(test, InteractionHand.OFF_HAND);
    }

    private static void checkLostBucketTarget(GameTestHelper test, InteractionHand hand) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var level = test.getLevel();
        var target = ground.above(4);
        var vanilla = ground.south().above(2);
        var ray = new InteractionRay(player.getEyePosition(), new Vec3(0, 1, 0));
        try (var listener = new MovementListener(player)) {
            player.getInventory().selected = 4;
            player.setItemInHand(hand, Items.WATER_BUCKET.getDefaultInstance());
            level.setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
            var predicted = ray.useItem(player, () -> Item.getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE),
                    () -> new InteractionRay.Input(true, 1, ray).remember(player));
            test.assertTrue(predicted.getType() == HitResult.Type.BLOCK && predicted.getBlockPos().equals(target)
                    && predicted.getDirection() == Direction.DOWN, "水桶应先预测命中头顶方块的底面");

            level.removeBlock(target, false);
            new ServerboundUseItemPacket(hand, 1, 0, 0).handle(listener);
            test.assertTrue(level.getFluidState(target.below()).isEmpty() && level.getFluidState(vanilla).isEmpty()
                    && player.getItemInHand(hand).is(Items.WATER_BUCKET), "目标消失后不能放水或消耗水桶");
            var correction = listener.handCorrection;
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
            test.assertTrue(correction != null && correction.getSlot() == slot && correction.getItem().is(Items.WATER_BUCKET),
                    "补充射线有效但目标消失后应校正水桶：" + hand);

            listener.handCorrection = null;
            new ServerboundUseItemPacket(hand, 2, 0, -90).handle(listener);
            test.assertTrue(listener.handCorrection == null && player.getItemInHand(hand).is(Items.WATER_BUCKET),
                    "无补充射线时朝天空使用水桶不应额外校正");

            level.setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
            new InteractionRay.Input(true, 3, ray).remember(player);
            new ServerboundUseItemPacket(hand, 3, 0, 0).handle(listener);
            test.assertTrue(listener.handCorrection == null && level.getFluidState(target.below()).isSource()
                    && level.getFluidState(vanilla).isEmpty(), "恢复目标后同一射线应正常放水且不额外校正");
        }
        test.succeed();
    }

    private static BlockHitResult useRay(ServerPlayer player, Vec3 origin, Vec3 direction, ClipContext.Fluid fluid) {
        var ray = new InteractionRay(origin, direction.normalize());
        new InteractionRay.Input(true, 9, ray).remember(player);
        var input = Objects.requireNonNull(InteractionRay.take(player, true, 9), "测试眼位应通过包校验");
        return input.useItem(player, () -> Item.getPlayerPOVHitResult(player.level(), player, fluid), null);
    }

    private static BlockHitResult outline(ServerPlayer player, Vec3 from, Vec3 to) {
        return player.level().clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedItemFace(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var eye = player.getEyePosition();
        var block = ground.south().above(2);
        test.getLevel().setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
        var origin = eye.add(0.9, 0, 0);
        var front = useRay(player, origin, new Vec3(-0.65, 0, 0.5), ClipContext.Fluid.NONE);
        test.assertTrue(front.getType() == HitResult.Type.BLOCK && front.getBlockPos().equals(block)
                && front.getDirection() == Direction.NORTH && front.getLocation().closerThan(eye.add(0.25, 0, 0.5), 1e-6),
                "偏移眼位仍可命中可见的正面");
        var side = useRay(player, origin, new Vec3(-0.4, 0, 1), ClipContext.Fluid.NONE);
        test.assertTrue(side.getType() == HitResult.Type.MISS, "正面遮挡的同格侧面不能用于放桶");
        var edgeOrigin = eye.add(1, 0, 0.5);
        var west = new Vec3(-1, 0, 0);
        var eastFace = outline(player, edgeOrigin, edgeOrigin.add(west));
        var northFace = outline(player, eye, eye.add(1, 0, 1));
        test.assertTrue(eastFace.getBlockPos().equals(block) && northFace.getBlockPos().equals(block)
                && eastFace.getDirection() == Direction.EAST && northFace.getDirection() == Direction.NORTH
                && eastFace.getLocation().closerThan(northFace.getLocation(), 1e-6), "棱边应有同点异面的两个命中");
        var edge = useRay(player, edgeOrigin, west, ClipContext.Fluid.NONE);
        test.assertTrue(edge.getType() == HitResult.Type.MISS, "同一棱边的相同交点也不能更换命中面");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedItemPoint(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        place(player, ground);
        var step = ground.south().above();
        var level = test.getLevel();
        level.setBlockAndUpdate(step, Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH));
        var eye = player.getEyePosition();
        var over = eye.add(0, 0, 1.15);
        var down = new Vec3(0, -1, 0);
        var low = outline(player, over, over.add(down.scale(2)));
        var high = outline(player, eye, low.getLocation());
        test.assertTrue(low.getBlockPos().equals(step) && high.getBlockPos().equals(step)
                && low.getDirection() == Direction.UP && high.getDirection() == Direction.UP
                && high.getLocation().y - low.getLocation().y > 0.49, "楼梯应有同格同面、深度不同的两个交点");
        test.assertTrue(useRay(player, over, down, ClipContext.Fluid.NONE).getType() == HitResult.Type.MISS,
                "不能穿过上级台阶拾取下级台阶");
        level.setBlockAndUpdate(step, Blocks.WATER.defaultBlockState());
        var water = useRay(player, over, down, ClipContext.Fluid.SOURCE_ONLY);
        var floor = useRay(player, over, down, ClipContext.Fluid.NONE);
        test.assertTrue(water.getType() == HitResult.Type.BLOCK && water.getBlockPos().equals(step) && water.getDirection() == Direction.UP
                && floor.getType() == HitResult.Type.BLOCK && floor.getBlockPos().equals(step.below()), "复核须沿用物品的流体模式");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void projectedMelee(GameTestHelper test) {
        var ground = floor(test);
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            var eye = player.getEyePosition();
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var ray = new InteractionRay(eye.add(0, 0.2, 0), new Vec3(-2.1, -0.2, 0).normalize());
            var input = new InteractionRay.Input(false, target.getId(), ray);
            input.remember(player);
            attack.handle(listener);
            test.assertTrue(target.hits == 1 && player.getYRot() == -90 && player.getXRot() == 0,
                    "头部视线应能命中旋转手臂，不能回写角色朝向");
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "点击射线只能消费一次");
            new InteractionRay.Input(false, target.getId(), new InteractionRay(eye.add(0, 1, 0), new Vec3(-1, 0, 0))).remember(player);
            attack.handle(listener);
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.hits == 1, "准星未命中时不能再用角色转向补判");
            test.getLevel().setBlockAndUpdate(ground.offset(1, 2, 0), Blocks.STONE.defaultBlockState());
            input.remember(player);
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "模型眼位不能隔墙命中");
            test.getLevel().removeBlock(ground.offset(1, 2, 0), false);
        }
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 3.75)) {
            var player = listener.player;
            var near = new InteractionRay(player.getEyePosition().add(-1, 0, 0), new Vec3(-1, 0, 0));
            new InteractionRay.Input(false, target.getId(), near).remember(player);
            ServerboundInteractPacket.createAttackPacket(target, false).handle(listener);
            test.assertTrue(target.hits == 0, "前探的眼位不能增加服务器攻击距离");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleeTurnsAboveSlab(GameTestHelper test) {
        var ground = floor(test);
        var player = actor(test);
        test.getLevel().setBlockAndUpdate(ground.east(2), Blocks.STONE.defaultBlockState());
        place(player, ground.east(2));
        test.getLevel().setBlockAndUpdate(ground.offset(1, 2, 0), Blocks.STONE_SLAB.defaultBlockState());
        try (var target = new MeleeTarget(test, ground); var listener = new MovementListener(player)) {
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var blocked = new ServerboundMovePlayerPacket.Rot(90, 15, true);
            var clear = new ServerboundMovePlayerPacket.Rot(90, 0, true);
            blocked.handle(listener);
            test.assertTrue(PlayerContacts.aimedPoint(player, target, player.getEyePosition()) != null
                    && !PlayerContacts.canAttack(player, target), "旧射线应与目标相交，但被半砖挡住");
            attack.handle(listener);
            new ServerboundMovePlayerPacket.Rot(90, 12, true).handle(listener);
            clear.handle(listener);
            test.assertTrue(target.hits == 0, "首次转向仍有遮挡时不能穿过半砖或继续等待");
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "先抬头再攻击应立即命中半砖上方的头部");
            blocked.handle(listener);
            attack.handle(listener);
            test.assertTrue(target.hits == 1, "旧射线不能隔着半砖命中");
            clear.handle(listener);
            test.assertTrue(target.hits == 2, "先攻击再抬头也应命中同一目标的头部");
            clear.handle(listener);
            test.assertTrue(target.hits == 2, "后续转向不得重复结算");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePreservesSneakOnHit(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            ServerboundInteractPacket.createAttackPacket(target, false).handle(listener);
            new ServerboundPlayerCommandPacket(listener.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY).handle(listener);
            test.assertTrue(listener.player.isShiftKeyDown() && target.hits == 0, "转向前应已按下潜行且尚未命中");
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.hits == 1 && target.sneakingOnHit && listener.player.isShiftKeyDown(),
                    "补判命中时和命中后都应保留新按下的潜行");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePreservesSneakReleaseOnMiss(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            ServerboundInteractPacket.createAttackPacket(target, true).handle(listener);
            test.assertTrue(listener.player.isShiftKeyDown(), "初次交互应读取包内潜行状态");
            new ServerboundPlayerCommandPacket(listener.player, ServerboundPlayerCommandPacket.Action.RELEASE_SHIFT_KEY).handle(listener);
            test.assertFalse(listener.player.isShiftKeyDown(), "转向前应已松开潜行");
            new ServerboundMovePlayerPacket.Rot(0, 0, false).handle(listener);
            test.assertTrue(target.hits == 0 && !listener.player.isShiftKeyDown(), "补判未命中时不得恢复点击时的潜行");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleeWhileRiding(GameTestHelper test) {
        var level = test.getLevel();
        var ground = floor(test);
        var rider = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "melee-rider"),
                ClientInformation.createDefault());
        var start = Vec3.atBottomCenterOf(ground.above()).add(2.1, 0, 0);
        var cart = new Minecart(level, start.x, start.y, start.z);
        rider.absMoveTo(start.x, start.y, start.z, -90, 0);
        try (var target = new MeleeTarget(test, ground); var listener = new MovementListener(rider)) {
            test.assertTrue(rider.startRiding(cart, true), "应能乘坐矿车");
            var seat = rider.position();
            listener.confirm(test, seat, rider.getYRot(), rider.getXRot());
            float pitch = (float) Math.toDegrees(Math.atan2(rider.getEyeY() - target.getEyeY(), 2.1));
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var turn = new ServerboundMovePlayerPacket.Rot(90, pitch, false);
            attack.handle(listener);
            test.assertTrue(target.hits == 0, "骑乘时不能仅凭目标编号命中");
            turn.handle(listener);
            test.assertTrue(rider.isPassenger() && rider.position().equals(seat) && rider.getYRot() == 90, "骑乘应只接受转向");
            test.assertTrue(target.hits == 1, "骑乘时先攻击后转向应补判一次");
            turn.handle(listener);
            test.assertTrue(target.hits == 1, "后续骑乘转向不得重复结算");
            attack.handle(listener);
            test.assertTrue(target.hits == 2, "骑乘时先转向后攻击应立即结算");
            new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
            attack.handle(listener);
            new ServerboundMovePlayerPacket.StatusOnly(false).handle(listener);
            turn.handle(listener);
            test.assertTrue(target.hits == 2, "骑乘时不含转向的移动也应消耗等待机会");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePacketExpires(GameTestHelper test) {
        var target = new MeleeTarget(test, floor(test));
        var listener = attacker(test, target, 2.1);
        ServerboundInteractPacket.createAttackPacket(target, false).handle(listener);
        test.runAfterDelay(2, () -> {
            try (target; listener) {
                new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
                test.assertTrue(target.hits == 0, "过期攻击不能由后续转向补命中");
                test.succeed();
            }
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleePacketLimits(GameTestHelper test) {
        var ground = floor(test);
        try (var target = new MeleeTarget(test, ground)) {
            var attack = ServerboundInteractPacket.createAttackPacket(target, false);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            try (var listener = attacker(test, target, 3.75)) {
                test.assertTrue(listener.player.canInteractWithEntity(PlayerContacts.searchBox(target), 1), "越距用例应通过原版粗筛");
                attack.handle(listener);
                turn.handle(listener);
                attack.handle(listener);
                test.assertTrue(target.hits == 0, "两种包序均不得越距命中");
            }
            try (var listener = attacker(test, target, 2.1)) {
                attack.handle(listener);
                listener.player.setItemInHand(InteractionHand.MAIN_HAND, Items.STICK.getDefaultInstance());
                turn.handle(listener);
                test.assertTrue(target.hits == 0, "等待转向时更换主手物品应取消攻击");
            }
            try (var listener = attacker(test, target, 2.1)) {
                attack.handle(listener);
                var away = listener.player.position().add(1.65, 0, 0);
                new ServerboundMovePlayerPacket.PosRot(away.x, away.y, away.z, 90, 0, false).handle(listener);
                test.assertTrue(target.hits == 0, "转向时已移出攻击距离，不能用旧眼位越距命中");
            }
            try (var listener = attacker(test, target, 2.1)) {
                attack.handle(listener);
                new ServerboundMovePlayerPacket.Rot(0, 0, false).handle(listener);
                turn.handle(listener);
                test.assertTrue(target.hits == 0, "首个转向仍未命中时，不得继续等待");
                new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
                test.getLevel().setBlockAndUpdate(ground.offset(1, 2, 0), Blocks.STONE.defaultBlockState());
                attack.handle(listener);
                turn.handle(listener);
                attack.handle(listener);
                test.assertTrue(target.hits == 0, "两种包序均不得隔墙命中");
            }
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void meleeAndBodyContact(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "push-test")) {
            void pushNearby() { pushEntities(); }
        };
        var ground = floor(test);
        var start = place(player, ground);
        var other = actor(test);
        other.setPos(start.add(0, 0, 0.7));
        var source = actor(test);
        source.absMoveTo(start.x + 2.1, start.y + 1.29 - source.getEyeHeight(), start.z + 0.48, 90, 0);
        test.assertTrue(!player.getBoundingBox().intersects(other.getBoundingBox()), "测试原框不应相交");
        test.assertTrue(!PlayerContacts.touching(player, other), "站立时不应隔空接触");
        test.assertTrue(!CommonHooks.onPlayerAttackTarget(source, player), "近战空挥不应命中");
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        test.getLevel().addNewPlayer(other);
        try {
            player.pushNearby();
            test.assertTrue(other.getDeltaMovement().z > 0, "原框外的手部未实际推开玩家");
        } finally {
            test.getLevel().removePlayerImmediately(other, Entity.RemovalReason.DISCARDED);
        }
        test.assertTrue(CommonHooks.onPlayerAttackTarget(source, player), "近战未命中伸出的手臂");
        test.getLevel().setBlockAndUpdate(ground.offset(1, 2, 0), Blocks.STONE.defaultBlockState());
        test.assertTrue(!CommonHooks.onPlayerAttackTarget(source, player), "近战不应隔墙命中手臂");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void lyingPlayer(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, SCCore.id("am_stand_to_lying"), 20);
        test.runAfterDelay(6, () -> {
            var eye = start.add(0, 1.6, -1);
            var end = eye.add(0, 0, 2);
            var source = actor(test);
            test.getLevel().addNewPlayer(player);
            try {
                var hit = ProjectileUtil.getEntityHitResult(test.getLevel(), source, eye, end, new AABB(eye, end).inflate(1), e -> e == player);
                test.assertTrue(hit == null && PlayerBody.shape(player).bounds().maxY < 1, "躺倒后仍命中站立位置");
                test.succeed();
            } finally {
                test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            }
        });
    }
}
