package io.zershyan.sccore.features.hitbox;

import com.mojang.authlib.GameProfile;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.events.RegisterAnimationMovementsEvent;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

@PrefixGameTestTemplate(false)
public final class HitboxGameTests {
    private static final ResourceLocation ARM = SCCore.id("gametest/extended_arm");
    private static final ResourceLocation SHIFT = SCCore.id("gametest/through_wall");
    private static final ResourceLocation DASH = SCCore.id("gametest/arm_dash");

    public static void registerPoses(RegisterAnimationMovementsEvent event) {
        event.registerPose(ARM, AnimationClip.builder(10).key(LEFT_ARM, PITCH, 0, -90).key(LEFT_ARM, ROLL, 0, 0).build());
        event.registerPose(SHIFT, AnimationClip.builder(10).key(ROOT, Z, 0, -48).build());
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

    // FakePlayer 默认吞掉移动和传送确认包；只替换出站网络，入站走完整原版处理。
    private static final class MovementListener extends ServerGamePacketListenerImpl implements AutoCloseable {
        private @Nullable ClientboundPlayerPositionPacket correction;

        MovementListener(FakePlayer player) {
            super(player.server, player.connection.getConnection(), player, CommonListenerCookie.createInitial(player.getGameProfile(), false));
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
            var packet = correction;
            if (packet == null) {
                test.fail("未向客户端同步裁决位置");
                return;
            }
            test.assertTrue(expected.distanceToSqr(packet.getX(), packet.getY(), packet.getZ()) < 1e-10
                    && packet.getYRot() == 25 && packet.getXRot() == -10, "位置修正包应携带实际落点与朝向");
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
