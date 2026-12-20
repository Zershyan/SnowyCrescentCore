package io.zershyan.sccore.features.hitbox;

import com.mojang.authlib.GameProfile;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.events.RegisterAnimationMovementsEvent;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

@PrefixGameTestTemplate(false)
public final class HitboxGameTests {
    private static final ResourceLocation ARM = SCCore.id("gametest/extended_arm");
    private static final ResourceLocation SHIFT = SCCore.id("gametest/through_wall");
    private static final ResourceLocation OUTSIDE = SCCore.id("gametest/outside_body");
    private static final ResourceLocation DASH = SCCore.id("gametest/arm_dash");

    public static void registerPoses(RegisterAnimationMovementsEvent event) {
        event.registerPose(ARM, AnimationClip.builder(10).key(LEFT_ARM, PITCH, 0, -90).key(LEFT_ARM, ROLL, 0, 0).build());
        event.registerPose(SHIFT, AnimationClip.builder(10).key(ROOT, Z, 0, -48).build());
        event.registerPose(OUTSIDE, AnimationClip.builder(10).key(ROOT, Z, 0, -96).build());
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
    public static void dashUsesVanillaBounds(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var animation = SCCoreApi.animations(player);
        animation.play(DASH, DASH, 2);
        test.startSequence().thenExecuteAfter(1, () -> {
            AnimationMovementHandler.advance(player);
            var bounds = PlayerContacts.searchBox(player);
            double travel = player.getZ() - start.z;
            test.assertTrue(Math.abs(travel + player.getBbWidth() / 2 - 1.5) < 1e-5 && bounds.maxZ > start.z + 1.7,
                    "位移轨道应由原版框挡墙，伸出的手臂不回缩：" + travel + " / " + bounds);
            animation.clear();
        }).thenSucceed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void wallDoesNotDisplacePose(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        var animation = SCCoreApi.animations(player);
        animation.play(SHIFT, SHIFT, 10);
        var bounds = PlayerContacts.searchBox(player);
        test.assertTrue(bounds.minZ > start.z + 2.5 && player.position().equals(start), "根骨位移不能被墙截断：" + bounds);
        animation.play(SHIFT, ARM, 10);
        double extent = PlayerBody.shape(player).bounds().maxZ;
        player.move(MoverType.SELF, new Vec3(0, 0, 4));
        test.assertTrue(Math.abs(player.getBoundingBox().maxZ - start.z - 1.5) < 1e-5, "原版框未停在墙边");
        test.assertTrue(extent > 0.5 && Math.abs(PlayerContacts.searchBox(player).maxZ - player.getZ() - extent) < 1e-5, "撞墙后姿态被移走");
        test.runAfterDelay(1, () -> {
            player.move(MoverType.SELF, new Vec3(0, 0, -0.625));
            var current = PlayerContacts.searchBox(player);
            test.assertTrue(Math.abs(current.maxZ - player.getZ() - extent) < 1e-5 && current.maxZ < start.z + 1.5,
                    "离墙后碰撞箱没有跟随脚点：" + current);
            test.succeed();
        });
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
        test.assertTrue(extent > 0.5 && Math.abs(travel + player.getBbWidth() / 2 - 1.5) < 1e-5,
                "超界姿态不应改变原版挡墙距离：" + travel);
        test.succeed();
    }

    // FakePlayer 默认吞掉移动和传送确认包；只替换出站网络，入站走完整原版处理。
    private static final class MovementListener extends ServerGamePacketListenerImpl implements AutoCloseable {
        private @Nullable ClientboundPlayerPositionPacket correction;

        MovementListener(ServerPlayer player) {
            super(player.server, new Connection(PacketFlow.SERVERBOUND), player, CommonListenerCookie.createInitial(player.getGameProfile(), false));
            player.serverLevel().addNewPlayer(player);
        }

        @Override
        public void send(Packet<?> packet, @Nullable PacketSendListener listener) {
            if (packet instanceof ClientboundPlayerPositionPacket position) correction = position;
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
    public static void walkAcrossPartialBlocks(GameTestHelper test) {
        var player = actor(test);
        var ground = floor(test);
        var start = place(player, ground);
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var step = ground.offset(0, 1, 1);
        for (var block : List.of(Blocks.STONE_SLAB.defaultBlockState(),
                Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH), Blocks.WHITE_CARPET.defaultBlockState())) {
            test.getLevel().setBlockAndUpdate(step, block);
            player.setOnGround(true);
            for (int i = 1; i <= 8; i++) {
                player.move(MoverType.SELF, new Vec3(0, -0.08, 0.125));
                test.assertTrue(Math.abs(player.getZ() - start.z - i * 0.125) < 1e-5, "水平移动被截断：" + block + " / " + i);
            }
            double height = block.getCollisionShape(test.getLevel(), step).max(Direction.Axis.Y);
            test.assertTrue(Math.abs(player.getY() - start.y - height) < 1e-5 && player.onGround(), "未站稳：" + block);
            player.move(MoverType.SELF, new Vec3(0, 0, -1));
            player.move(MoverType.SELF, new Vec3(0, -1.1, 0));
            test.assertTrue(player.onGround() && player.position().distanceToSqr(start) < 1e-10, "解析框阻碍落地：" + block);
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
            var slide = contact.add(0.25, 0, 0.125);
            test.assertTrue(test.getLevel().noCollision(player, player.getBoundingBox().move(0.25, 0, 0.125)), "测试终点应仅手臂触墙");
            listener.moveTo(slide);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(slide) < 1e-10,
                    "仅手臂入墙不得触发传送修正：" + player.position());
            listener.moveTo(contact);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(contact) < 1e-10, "离墙时应可立即移动");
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
    public static void solidEntityUsesArm(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var boat = new Boat(test.getLevel(), start.x, start.y + 1, start.z + 1.75);
        test.getLevel().addFreshEntity(boat);
        try {
            player.move(MoverType.SELF, new Vec3(0, 0, 0.75));
            double front = boat.getBoundingBox().minZ;
            test.assertTrue(player.getBoundingBox().maxZ < front - 0.2 && Math.abs(PlayerContacts.searchBox(player).maxZ - front) < 1e-5,
                    "实体障碍应由前伸的手臂挡住，不能使用原版框");
            player.move(MoverType.SELF, new Vec3(0, 0, -0.25));
            test.assertTrue(Math.abs(PlayerContacts.searchBox(player).maxZ - front + 0.25) < 1e-5, "手臂无法离开实体");
        } finally {
            boat.discard();
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void incomingEntityUsesArm(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test).north());
        var mob = new Zombie(test.getLevel());
        mob.setPos(start.add(0, 0, 1.6));
        test.assertTrue(!mob.isWithinMeleeAttackRange(player), "站立时生物不应够到玩家");
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        test.assertTrue(mob.isWithinMeleeAttackRange(player), "生物近战未检测原版框外的手臂");
        var boat = new Boat(test.getLevel(), start.x, start.y + 1, start.z + 1.45);
        var cart = new Minecart(test.getLevel(), start.x, start.y + 1, start.z + 1.45);
        test.getLevel().addNewPlayer(player);
        try {
            for (var vehicle : List.of(boat, cart)) {
                vehicle.move(MoverType.SELF, new Vec3(0, 0, -0.6));
                var contact = vehicle.getBoundingBox();
                test.assertTrue(Math.abs(contact.minZ - PlayerContacts.searchBox(player).maxZ) < 1e-5,
                        "载具主动移向玩家时未被手臂挡住：" + vehicle);
                test.assertTrue(!test.getLevel().noCollision(vehicle, contact.move(0, 0, -0.125)), "载具位置复核漏掉手臂：" + vehicle);
                vehicle.move(MoverType.SELF, new Vec3(0, 0, 0.25));
                test.assertTrue(vehicle.getBoundingBox().minZ > PlayerContacts.searchBox(player).maxZ + 0.24, "载具未能脱离：" + vehicle);
                test.assertTrue(test.getLevel().noCollision(vehicle), "载具脱离后位置复核仍有阻挡：" + vehicle);
            }
        } finally {
            test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void movementPacketChecksEntity(GameTestHelper test) {
        var player = actor(test);
        var start = place(player, floor(test));
        SCCoreApi.animations(player).play(ARM, ARM, 10);
        var boat = new Boat(test.getLevel(), start.x, start.y + 1, start.z + 1.4);
        test.getLevel().addFreshEntity(boat);
        try (var listener = new MovementListener(player)) {
            var target = start.add(0, 0, 0.2);
            test.assertTrue(!boat.getBoundingBox().intersects(player.getBoundingBox().move(0, 0, 0.2)), "原版框不应与船相交");
            test.assertTrue(!test.getLevel().noCollision(player, player.getBoundingBox().move(0, 0, 0.2)), "玩家位置复核漏掉手臂");
            listener.moveTo(target);
            listener.confirm(test, start);
            boat.discard();
            listener.moveTo(target);
            test.assertTrue(listener.correction == null && player.position().distanceToSqr(target) < 1e-10, "实体移走后仍有阻挡");
        } finally {
            boat.discard();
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
        int interactions;
        int partInteractions;
        @Nullable InteractionHand lastHand;
        boolean sneakingOnUse;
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
        public InteractionResult interact(Player player, InteractionHand hand) {
            interactions++;
            lastHand = hand;
            sneakingOnUse = player.isShiftKeyDown();
            return InteractionResult.SUCCESS;
        }

        @Override
        public InteractionResult interactAt(Player player, Vec3 point, InteractionHand hand) {
            partInteractions++;
            return InteractionResult.PASS;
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
    public static void interactWithArm(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var hand = InteractionHand.MAIN_HAND;
            var use = ServerboundInteractPacket.createInteractionPacket(target, false, hand);
            use.handle(listener);
            test.assertTrue(target.interactions == 0, "背对玩家时不能仅凭编号交互");
            new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
            test.assertTrue(target.interactions == 0, "没有部位命中时不能用后续转向补交互");
            var hit = armPacket(listener, target, hand);
            hit.handle(listener);
            use.handle(listener);
            test.assertTrue(target.partInteractions == 1 && target.interactions == 1, "原版框外的手臂应可交互");
            ServerboundInteractPacket.createInteractionPacket(target, false, hand, new Vec3(0, 0.8, 0.48)).handle(listener);
            test.assertTrue(target.partInteractions == 1, "部件间的空隙不能作为交互点");
        }
        test.succeed();
    }

    private static ServerboundInteractPacket armPacket(MovementListener listener, MeleeTarget target, InteractionHand hand) {
        var eye = listener.player.getEyePosition();
        var point = PlayerBody.shape(target).clip(target.position(), eye, eye.add(-3, 0, 0));
        if (point == null) throw new GameTestAssertException("测试射线未命中手臂");
        return ServerboundInteractPacket.createInteractionPacket(target, false, hand, point.subtract(target.position()));
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactPacketOrder(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            var hand = InteractionHand.MAIN_HAND;
            var hit = armPacket(listener, target, hand);
            var use = ServerboundInteractPacket.createInteractionPacket(target, false, hand);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            turn.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            test.assertTrue(target.partInteractions == 1 && target.interactions == 1, "转向先到，部位 PASS 后应立即普通交互");
            new ServerboundMovePlayerPacket.Rot(-90, 0, false).handle(listener);
            hit.handle(listener);
            use.handle(listener);
            test.assertTrue(target.partInteractions == 2 && target.interactions == 1, "转向晚到，确认朝向前只应结算部位交互");
            new ServerboundPlayerCommandPacket(listener.player, ServerboundPlayerCommandPacket.Action.PRESS_SHIFT_KEY).handle(listener);
            turn.handle(listener);
            test.assertTrue(target.interactions == 2 && target.lastHand == hand, "转向晚到丢失部位 PASS 后的普通交互");
            test.assertTrue(target.sneakingOnUse && listener.player.isShiftKeyDown(), "补交互不能回放旧潜行状态");
            turn.handle(listener);
            test.assertTrue(target.partInteractions == 2 && target.interactions == 2, "后续转向不能重放部位或普通交互");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactPacketLimits(GameTestHelper test) {
        var ground = floor(test);
        try (var target = new MeleeTarget(test, ground); var listener = attacker(test, target, 2.1)) {
            var player = listener.player;
            var hand = InteractionHand.OFF_HAND;
            var hit = armPacket(listener, target, hand);
            var use = ServerboundInteractPacket.createInteractionPacket(target, false, hand);
            var turn = new ServerboundMovePlayerPacket.Rot(90, 0, false);
            var away = new ServerboundMovePlayerPacket.Rot(-90, 0, false);
            ServerboundInteractPacket.createInteractionPacket(target, false, hand, new Vec3(0, 0.8, 0.48)).handle(listener);
            use.handle(listener);
            turn.handle(listener);
            test.assertTrue(target.partInteractions == 0 && target.interactions == 0, "无效部位不能触发普通交互补判");
            away.handle(listener);
            hit.handle(listener);
            ServerboundInteractPacket.createInteractionPacket(target, false, InteractionHand.MAIN_HAND).handle(listener);
            turn.handle(listener);
            test.assertTrue(target.interactions == 0, "不同手的部位包不能配对");
            away.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            new ServerboundMovePlayerPacket.Rot(0, 0, false).handle(listener);
            turn.handle(listener);
            test.assertTrue(target.interactions == 0, "首次转向未命中不能继续等待");
            away.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            player.setItemInHand(hand, Items.STICK.getDefaultInstance());
            turn.handle(listener);
            test.assertTrue(target.interactions == 0, "更换副手物品应取消待补交互");
            away.handle(listener);
            int beforeWall = target.partInteractions;
            hit.handle(listener);
            use.handle(listener);
            var wall = ground.offset(1, 2, 0);
            test.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            turn.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            test.assertTrue(target.interactions == 0 && target.partInteractions == beforeWall + 1, "两种包序都不得隔墙交互");
            test.getLevel().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            away.handle(listener);
            hit.handle(listener);
            use.handle(listener);
            var step = player.position().add(1.65, 0, 0);
            new ServerboundMovePlayerPacket.PosRot(step.x, step.y, step.z, 90, 0, false).handle(listener);
            test.assertTrue(target.interactions == 0, "转向时已越距，不能从旧眼位补交互");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactPacketExpires(GameTestHelper test) {
        var target = new MeleeTarget(test, floor(test));
        var listener = attacker(test, target, 2.1);
        var hand = InteractionHand.MAIN_HAND;
        armPacket(listener, target, hand).handle(listener);
        ServerboundInteractPacket.createInteractionPacket(target, false, hand).handle(listener);
        test.runAfterDelay(2, () -> {
            try (target; listener) {
                new ServerboundMovePlayerPacket.Rot(90, 0, false).handle(listener);
                test.assertTrue(target.partInteractions == 1 && target.interactions == 0, "过期的普通交互不能补判");
                test.succeed();
            }
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void interactBothHands(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test)); var listener = attacker(test, target, 2.1)) {
            for (var hand : InteractionHand.values()) {
                armPacket(listener, target, hand).handle(listener);
                ServerboundInteractPacket.createInteractionPacket(target, false, hand).handle(listener);
            }
            var step = listener.player.position().add(0, 0, 0.25);
            new ServerboundMovePlayerPacket.PosRot(step.x, step.y, step.z, 90, 0, false).handle(listener);
            test.assertTrue(target.interactions == 2 && target.lastHand == InteractionHand.OFF_HAND,
                    "同次转向应按序处理两手的普通交互，使用点击时的眼位");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void sweepHitsArm(GameTestHelper test) {
        try (var target = new MeleeTarget(test, floor(test).north())) {
            var attacker = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "sweep-test")) {
                @Override
                public float getAttackStrengthScale(float adjustTicks) { return 1; }
            };
            attacker.setPos(target.position().add(1.5, 0, 1.75));
            attacker.setOnGround(true);
            attacker.setSpeed(0.1f);
            var sword = Items.IRON_SWORD.getDefaultInstance();
            attacker.setItemInHand(InteractionHand.MAIN_HAND, sword);
            var mob = new Zombie(test.getLevel());
            mob.setPos(target.position().add(0, 0, 1.75));
            var range = sword.getSweepHitBox(attacker, mob);
            test.assertTrue(!range.intersects(target.getBoundingBox()) && PlayerContacts.touches(target, range), "横扫用例应仅覆盖手臂");
            attacker.attack(mob);
            test.assertTrue(target.hits == 1, "横扫未命中原版框外的手臂");
        }
        test.succeed();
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
