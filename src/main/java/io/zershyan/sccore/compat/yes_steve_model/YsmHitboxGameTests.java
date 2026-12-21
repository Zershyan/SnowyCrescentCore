package io.zershyan.sccore.compat.yes_steve_model;

import com.elfmcys.ysm.capability.YsmAttachments;
import com.elfmcys.ysm.model.catalog.source.CatalogLocation;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

@PrefixGameTestTemplate(false)
public final class YsmHitboxGameTests {
    // GameTestServer 不按 20 TPS 限速，首次转换内置模型的耗时不能按普通游戏刻估算。
    private static final int MODEL_TIMEOUT = 300_000;

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", timeoutTicks = MODEL_TIMEOUT)
    public static void ysmModelGeometry(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "ysm-body"));
        var info = player.getData(YsmAttachments.MODEL_INFO);
        info.setModelSelection(PublishedModelId.INTRINSIC_DEFAULT, "default");
        info.setDisabled(false);
        var sequence = test.startSequence();
        sequence.thenWaitUntil(() -> test.assertTrue(YsmServer.sample(player, PlayerBody.REST) != null, "未取得 YSM 内置模型"));
        sequence.thenExecute(() -> {
            var source = ServerModelService.current().flatMap(ServerModelService::catalog).flatMap(catalog -> catalog.defaultModel());
            var settings = source.orElseThrow(() -> new GameTestAssertException("未加载 YSM 默认目录"))
                    .view().getMetadata().getPlayerSettings();
            var sample = Objects.requireNonNull(YsmServer.sample(player, PlayerBody.REST));
            var geometry = (YsmGeometry) sample.model();
            double height = sample.shape().bounds().getYsize();
            test.assertTrue(geometry.parts().size() >= 10 && height > 1.6 && height < 1.95, "主体部件丢失或内置模型未应用倍率：" + height);
            test.assertTrue(geometry.parts().stream().noneMatch(part -> part.name().contains("Hair")), "头发被计入碰撞");
            var root = YsmGeometry.base(player, settings.widthScale(), settings.heightScale());
            halfTurn(test, player, geometry, root);
            var transforms = geometry.sample(new Matrix4f(root).translateLocal(0.05f, 0, 0), PlayerBody.REST);
            double rest = sample.shape().bounds().minX;
            YsmServer.receive(player, geometry.signature() + 1, transforms);
            test.assertTrue(Math.abs(minX(player) - rest) < 1e-6, "错误模型签名被接受");
            YsmServer.receive(player, geometry.signature(), transforms);
            test.assertTrue(Math.abs(minX(player) - rest - 0.05) < 1e-6, "正确模型倍率下的合法骨架未生效");
            player.tickCount += 5;
            test.assertTrue(Math.abs(minX(player) - rest) < 1e-6, "已过期的姿态仍在生效");
            movingLimbs(test, player, geometry, root);
            info.setDisabled(true);
            test.assertTrue(YsmServer.sample(player, PlayerBody.REST) == null, "禁用模型后仍有旧碰撞");
        });
        sequence.thenSucceed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = "cinematics_test", timeoutTicks = MODEL_TIMEOUT)
    public static void wineFoxBodies(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "ysm-fox"));
        var info = player.getData(YsmAttachments.MODEL_INFO);
        info.setDisabled(false);
        var sequence = test.startSequence();
        for (String outfit : List.of("07_jk", "11_salesperson", "18_wedding", "17_mini")) {
            var location = CatalogLocation.parse("builtin:wine_fox/" + outfit);
            sequence.thenWaitUntil(() -> {
                var source = ServerModelService.current().flatMap(ServerModelService::catalog)
                        .flatMap(catalog -> catalog.find(location))
                        .orElseThrow(() -> new GameTestAssertException("未加载内置酒狐：" + outfit));
                info.setModelAndTexture(source.modelId(), "default");
            }).thenWaitUntil(() -> {
                var sample = YsmServer.sample(player, PlayerBody.REST);
                if (sample == null) throw new GameTestAssertException("未解析酒狐：" + outfit);
                var shape = sample.shape();
                test.assertTrue(shape.boxes().size() >= 10 && shape.boxes().size() <= 15, "服饰被当作独立实体部件：" + outfit);
                var geometry = (YsmGeometry) sample.model();
                for (var joint : List.of(LEFT_FOOT, RIGHT_FOOT)) {
                    var foot = geometry.parts().stream().filter(part -> part.joint() == joint).findFirst()
                            .orElseThrow(() -> new GameTestAssertException("未解析脚部：" + outfit + " / " + joint));
                    var box = shape.boxes().get(geometry.parts().indexOf(foot)).bounds();
                    test.assertTrue(Math.abs(box.minY) < 0.05 && box.getYsize() > 0.02, "脚部偏离地面：" + box);
                }
                if (outfit.equals("17_mini")) {
                    test.assertTrue(shape.bounds().getYsize() < 1.2 && shape.bounds().getZsize() < 0.3, "迷你模型被无效定位器拉长");
                    return;
                }
                test.assertTrue(shape.bounds().getZsize() < 0.4 && shape.bounds().getYsize() > 1.5, "衣物外沿或身高异常：" + outfit);
                var waist = new Vec3(0, 0.95, 0);
                var chest = new Vec3(0, 1.2, 0);
                test.assertTrue(shape.boxes().stream().anyMatch(box -> box.contains(waist))
                        && shape.boxes().stream().anyMatch(box -> box.contains(chest)), "躯干中空：" + outfit);
            });
        }
        sequence.thenSucceed();
    }

    private static void movingLimbs(GameTestHelper test, FakePlayer player, YsmGeometry geometry, Matrix4f root) {
        var pose = new AnimationPose();
        pose.blend(AnimationClip.builder(1).key(LEFT_FOREARM, PITCH, 0, -45).key(RIGHT_FOOT, PITCH, 0, 30).build(), 0, 1);
        var transforms = geometry.sample(root, pose);
        var before = PlayerBody.shape(player);
        YsmServer.receive(player, geometry.signature(), transforms);
        var after = PlayerBody.shape(player);
        for (var joint : List.of(LEFT_FOREARM, RIGHT_FOOT)) {
            var part = geometry.parts().stream().filter(bone -> bone.joint() == joint).findFirst().orElseThrow();
            int index = geometry.parts().indexOf(part);
            var expected = part.box().transform(transforms[index]);
            var actual = after.boxes().get(index);
            test.assertTrue(expected.center().distanceToSqr(before.boxes().get(index).center()) > 1e-5, "部位未发生位移：" + joint);
            test.assertTrue(actual.center().distanceToSqr(expected.center()) < 1e-10, "同刻查询仍命中旧部位：" + joint);
            for (int axis = 0; axis < 3; axis++) {
                test.assertTrue(actual.edge(axis).distanceToSqr(expected.edge(axis)) < 1e-10, "部位未跟随骨骼旋转：" + joint);
            }
        }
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
