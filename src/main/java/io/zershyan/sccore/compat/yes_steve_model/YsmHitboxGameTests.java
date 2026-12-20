package io.zershyan.sccore.compat.yes_steve_model;

import com.elfmcys.ysm.capability.YsmAttachments;
import com.elfmcys.ysm.model.domain.PublishedModelId;
import com.elfmcys.ysm.model.service.ServerModelService;
import com.mojang.authlib.GameProfile;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;

import java.util.UUID;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.HEAD;

@PrefixGameTestTemplate(false)
public final class YsmHitboxGameTests {
    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", timeoutTicks = 200)
    public static void ysmModelGeometry(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "ysm-body"));
        var info = player.getData(YsmAttachments.MODEL_INFO);
        info.setModelSelection(PublishedModelId.INTRINSIC_DEFAULT, "default");
        info.setDisabled(false);
        test.succeedWhen(() -> {
            var source = ServerModelService.current().flatMap(ServerModelService::catalog).flatMap(catalog -> catalog.defaultModel());
            var settings = source.orElseThrow(() -> new GameTestAssertException("未加载 YSM 默认目录"))
                    .view().getMetadata().getPlayerSettings();
            var sample = YsmServer.sample(player, PlayerBody.REST);
            if (sample == null) {
                test.fail("未取得 YSM 内置模型");
                return;
            }
            var geometry = (YsmGeometry) sample.model();
            double height = sample.shape().bounds().getYsize();
            test.assertTrue(geometry.parts().size() >= 10 && height > 1.6 && height < 1.95, "主体部件丢失或内置模型未应用倍率：" + height);
            test.assertTrue(geometry.parts().stream().noneMatch(part -> part.name().contains("Hair")), "头发被计入碰撞");
            var root = YsmGeometry.base(player, settings.widthScale(), settings.heightScale());
            halfTurn(test, player, geometry, root);
            var transforms = geometry.sample(root.translateLocal(0.05f, 0, 0), PlayerBody.REST);
            double rest = sample.shape().bounds().minX;
            YsmServer.receive(player, geometry.signature() + 1, transforms);
            test.assertTrue(Math.abs(minX(player) - rest) < 1e-6, "错误模型签名被接受");
            YsmServer.receive(player, geometry.signature(), transforms);
            test.assertTrue(Math.abs(minX(player) - rest - 0.05) < 1e-6, "正确模型倍率下的合法骨架未生效");
            player.tickCount += 5;
            test.assertTrue(Math.abs(minX(player) - rest) < 1e-6, "已过期的姿态仍在生效");
            info.setDisabled(true);
            test.assertTrue(YsmServer.sample(player, PlayerBody.REST) == null, "禁用模型后仍有旧碰撞");
        });
    }

    private static void halfTurn(GameTestHelper test, FakePlayer player, YsmGeometry geometry, Matrix4f root) {
        float previous = player.yHeadRot;
        for (int sign : new int[]{1, -1}) {
            var pose = new AnimationPose();
            pose.blend(AnimationClip.builder(1).key(HEAD, YAW, 0, 10)
                    .key(HEAD, sign > 0 ? YAW_MAX : YAW_MIN, 0, sign * 180).build(), 0, 1);
            for (int angle : new int[]{-180 * sign, 177 * sign}) {
                player.yHeadRot = player.yBodyRot + angle;
                pose.look(player, 1);
                var fixed = new AnimationPose();
                fixed.blend(AnimationClip.builder(1).key(HEAD, YAW, 0, 10 + sign * Math.abs(angle)).build(), 0, 1);
                var actual = geometry.sample(root, pose);
                var expected = geometry.sample(root, fixed);
                for (int i = 0; i < actual.length; i++) {
                    test.assertTrue(actual[i].equals(expected[i], 1e-5f), "YSM 半圈碰撞变换错误：" + geometry.parts().get(i).name());
                }
            }
        }
        player.yHeadRot = previous;
    }

    private static double minX(FakePlayer player) {
        var sample = YsmServer.sample(player, PlayerBody.REST);
        return sample == null ? Double.NaN : sample.shape().bounds().minX;
    }
}
