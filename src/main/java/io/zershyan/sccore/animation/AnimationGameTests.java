package io.zershyan.sccore.animation;

import com.mojang.authlib.GameProfile;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.AnimationClip;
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

import static io.zershyan.sccore.api.animation.AnimationClip.MovementChannel.Y;

@PrefixGameTestTemplate(false)
public final class AnimationGameTests {
    private static final ResourceLocation FALL = SCCore.id("gametest/fall");
    private static final ResourceLocation RISE = SCCore.id("gametest/rise");

    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        if (!GameTestHooks.isGametestServer()) return;
        modBus.addListener((RegisterGameTestsEvent event) -> event.register(AnimationGameTests.class));
        gameBus.addListener((RegisterAnimationMovementsEvent event) -> {
            event.register(FALL, AnimationClip.builder(8).movement(Y, 0, 0).movement(Y, 8, -8).build());
            event.register(RISE, AnimationClip.builder(4).movement(Y, 0, 0).movement(Y, 4, 4).build());
        });
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", skyAccess = true)
    public static void animationFall(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "motion-test")) {
            int hits;
            float damage;

            @Override
            public boolean hurt(DamageSource source, float amount) {
                if (!source.is(DamageTypes.FALL)) return false;
                hits++;
                damage += amount;
                SCCoreApi.animations(this).stop(FALL);
                return true;
            }
        };
        var floor = test.absolutePos(BlockPos.ZERO);
        test.getLevel().setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        var start = Vec3.atBottomCenterOf(floor.above(7));
        player.absMoveTo(start.x, start.y, start.z, 0, 0);
        player.setOnGround(false);
        player.fallDistance = 2;
        var animations = SCCoreApi.animations(player);
        animations.play(FALL, FALL, 8);
        // FakePlayer 没有客户端连接驱动的玩家 tick。
        test.onEachTick(() -> AnimationMovementHandler.advance(player));
        test.startSequence().thenExecuteAfter(3, () -> {
            double drop = start.y - player.getY();
            test.assertTrue(drop > 0 && drop < 6 && Math.abs(player.fallDistance - 2 - drop) < 1e-5, "下降未按实际距离累计");
            test.assertTrue(animations.stop(FALL) && !player.hasData(AnimationAttachments.MOVEMENT), "中断未释放移动");
            test.assertTrue(Math.abs(player.fallDistance - 2 - drop) < 1e-5, "中断清掉了空中坠距");
            animations.play(FALL, FALL, 8);
        }).thenExecuteAfter(6, () -> {
            test.assertTrue(player.onGround() && player.getY() == floor.getY() + 1, "恰好到地时没有检测到支撑：" + player.position());
            test.assertTrue(player.fallDistance == 0 && player.hits == 1 && player.damage == 5,
                    "八格坠距应只结算一次并造成五点伤害，实际：" + player.hits + " 次，" + player.damage + " 点");
            test.assertTrue(animations.layers().isEmpty() && !player.hasData(AnimationAttachments.MOVEMENT), "伤害回调停止后控制被旧帧重建");
            player.fallDistance = 2;
            animations.play(RISE, RISE, 4);
        }).thenExecuteAfter(2, () -> {
            test.assertTrue(player.getY() > floor.getY() + 1 && !player.onGround() && player.fallDistance == 0, "实际上升未重置坠距");
            animations.stop(RISE);
        }).thenSucceed();
    }
}
