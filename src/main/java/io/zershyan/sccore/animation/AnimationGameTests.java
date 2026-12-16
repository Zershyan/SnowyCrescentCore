package io.zershyan.sccore.animation;

import com.mojang.authlib.GameProfile;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.AnimationClip;
import io.zershyan.sccore.api.animation.AnimationPlayer;
import io.zershyan.sccore.api.animation.RegisterAnimationMovementsEvent;
import io.zershyan.sccore.registry.AnimationAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHooks;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;
import java.util.function.Consumer;

import static io.zershyan.sccore.api.animation.AnimationClip.MovementChannel.Y;
import static io.zershyan.sccore.api.animation.AnimationClip.MovementChannel.Z;

@PrefixGameTestTemplate(false)
public final class AnimationGameTests {
    private static final ResourceLocation FALL = SCCore.id("gametest/fall");
    private static final ResourceLocation RISE = SCCore.id("gametest/rise");
    private static final ResourceLocation LAND = SCCore.id("gametest/land");

    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        if (!GameTestHooks.isGametestServer()) return;
        modBus.addListener((RegisterGameTestsEvent event) -> event.register(AnimationGameTests.class));
        gameBus.addListener((RegisterAnimationMovementsEvent event) -> {
            event.register(FALL, AnimationClip.builder(8).movement(Y, 0, 0).movement(Y, 8, -8).build());
            event.register(RISE, AnimationClip.builder(4).movement(Y, 0, 0).movement(Y, 4, 4).build());
            event.register(LAND, AnimationClip.builder(8)
                    .movement(Y, 0, 0).movement(Y, 4, -4)
                    .movement(Z, 0, 0).movement(Z, 8, 0.125f).build());
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void animationFall(GameTestHelper test) {
        var player = new FallingPlayer(test, 6, layers -> layers.stop(FALL));
        player.fallDistance = 2;
        var animations = SCCoreApi.animations(player);
        animations.play(FALL, FALL, 8);
        // FakePlayer 没有客户端连接驱动的玩家 tick。
        test.onEachTick(() -> AnimationMovementHandler.advance(player));
        test.startSequence().thenExecuteAfter(3, () -> {
            double drop = player.start.y - player.getY();
            test.assertTrue(drop > 0 && drop < 6 && Math.abs(player.fallDistance - 2 - drop) < 1e-5, "下降未按实际距离累计");
            test.assertTrue(animations.stop(FALL) && !player.hasData(AnimationAttachments.MOVEMENT), "中断未释放移动");
            test.assertTrue(Math.abs(player.fallDistance - 2 - drop) < 1e-5, "中断清掉了空中坠距");
            animations.play(FALL, FALL, 8);
        }).thenExecuteAfter(6, () -> {
            test.assertTrue(player.onGround() && player.getY() == player.groundY, "恰好到地时没有检测到支撑：" + player.position());
            test.assertTrue(player.fallDistance == 0 && player.hits == 1 && player.damage == 5,
                    "八格坠距应只结算一次并造成五点伤害，实际：" + player.hits + " 次，" + player.damage + " 点");
            test.assertTrue(animations.layers().isEmpty() && !player.hasData(AnimationAttachments.MOVEMENT), "伤害回调停止后控制被旧帧重建");
            player.fallDistance = 2;
            animations.play(RISE, RISE, 4);
        }).thenExecuteAfter(2, () -> {
            test.assertTrue(player.getY() > player.groundY && !player.onGround() && player.fallDistance == 0, "实际上升未重置坠距");
            animations.stop(RISE);
        }).thenSucceed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void animationFallChangesPoseLayer(GameTestHelper test) {
        var pose = SCCore.id("am_stand_to_lying");
        var player = new FallingPlayer(test, 4, layers -> layers.play(pose, pose, 20, 10, 1, 1));
        var animations = SCCoreApi.animations(player);
        animations.play(LAND, LAND, 12);
        var movement = animations.layers().get(LAND);
        test.onEachTick(() -> {
            AnimationMovementHandler.advance(player);
            long age = player.level().getGameTime() - movement.start();
            double distance = player.getZ() - player.start.z;
            test.assertTrue(Math.abs(distance - age / 64.0) < 1e-6, "第 " + age + " tick 的水平位移异常：" + distance);
            if (age < 4) return;
            test.assertTrue(player.hits == 1 && player.onGround() && animations.layers().containsKey(pose), "落地未切换纯姿态层");
            test.assertTrue(animations.layers().get(LAND) == movement, "原移动轨被中断");
            var frame = player.getExistingDataOrNull(AnimationAttachments.MOVEMENT);
            test.assertTrue(frame != null && frame.onGround() && frame.position().equals(player.position()), "落地后的移动帧未同步");
            if (age == 8) {
                animations.clear();
                test.succeed();
            }
        });
    }

    private static final class FallingPlayer extends FakePlayer {
        private final Consumer<AnimationPlayer> onFall;
        private final Vec3 start;
        private final int groundY;
        private int hits;
        private float damage;

        FallingPlayer(GameTestHelper test, int height, Consumer<AnimationPlayer> onFall) {
            super(test.getLevel(), new GameProfile(UUID.randomUUID(), "motion-test"));
            this.onFall = onFall;
            var floor = test.absolutePos(BlockPos.ZERO);
            test.getLevel().setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            groundY = floor.getY() + 1;
            start = Vec3.atBottomCenterOf(floor.above(height + 1));
            absMoveTo(start.x, start.y, start.z, 0, 0);
            setOnGround(false);
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            if (!source.is(DamageTypes.FALL)) return false;
            hits++;
            damage += amount;
            onFall.accept(SCCoreApi.animations(this));
            return true;
        }
    }
}
