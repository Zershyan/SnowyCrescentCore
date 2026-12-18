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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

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
