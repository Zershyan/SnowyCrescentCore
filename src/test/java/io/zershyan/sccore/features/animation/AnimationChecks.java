package io.zershyan.sccore.features.animation;

import io.zershyan.sccore.registry.attachment.AnimationLayers;
import io.netty.buffer.Unpooled;
import io.zershyan.sccore.features.animation.client.PoseChecks;
import io.zershyan.sccore.features.animation.client.FirstPersonAimChecks;
import io.zershyan.sccore.features.animation.client.vanilla.VanillaChecks;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.clip.AnimationJson;
import io.zershyan.sccore.api.animation.Playback;
import io.zershyan.sccore.features.hitbox.HitboxChecks;
import io.zershyan.sccore.compat.yes_steve_model.YsmGeometryChecks;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmChecks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.Objects;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Easing.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

public final class AnimationChecks {
    public static void main(String[] args) throws IOException {
        formats();
        layers();
        headLimits();
        AnimationTrackChecks.run();
        PoseChecks.run();
        VanillaChecks.run();
        FirstPersonAimChecks.run();
        YsmChecks.run();
        YsmGeometryChecks.run();
        HitboxChecks.run();
        System.out.println("动画格式、资源、时间轴、位移、镜头、网络、挂点、原版模型和 YSM 骨骼验证通过");
    }

    public static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void near(float actual, double expected) {
        check(Math.abs(actual - expected) < 0.00001, actual + " != " + expected);
    }

    private static void formats() throws IOException {
        var builder = AnimationClip.builder(10).key(RIGHT_FOREARM, PITCH, 0, 0).key(RIGHT_FOREARM, PITCH, 10, -90);
        var clip = builder.build();
        builder.key(HEAD, X, 0, 1);
        String json = """
                {"format_version":1,"duration":10,"joints":{"right_forearm":{"pitch":[[0,0],[10,-90]]}}}
                """;
        check(AnimationJson.read(json).equals(clip), "构建器和资源应得到相同快照");
        for (var invalid : new String[]{json.replace(":1,", ":2,"), json.replace("pitch", "unknown"),
                json.replace("10,-90", "0,-90"), json.replace("10,-90", "11,0"), json.replace("-90", "1e80"),
                json.replace("-90", "\"90\""), json + "[]", json.replace("[0,0]", "[0,0,2,3]"),
                json.replace("\"duration\"", "\"duration\":1,\"duration\""), json.replace("right_forearm", "missing"),
                json.replace("\"duration\"", "\"loop_from\":10,\"duration\""),
                json.replace("\"joints\"", "\"author\":\"" + "雪".repeat(AnimationJson.MAX_BYTES / 3) + "\",\"joints\"")}) {
            try {
                AnimationJson.read(invalid);
                throw new AssertionError("错误接受无效动画：" + invalid.substring(0, Math.min(invalid.length(), 80)));
            } catch (IOException expected) {
                check(expected.getMessage() != null, "缺少错误信息");
            }
        }
        try (var over = new ByteArrayInputStream(new byte[AnimationJson.MAX_BYTES + 32])) {
            try {
                AnimationJson.read(over);
                throw new AssertionError("超限资源未拒绝");
            } catch (IOException expected) {
                check(over.available() == 31, "超过上限后不应继续读取");
            }
        }
        for (var id : new String[]{"am_stand_to_lying", "am_lying_to_right_lying", "waltz_lady", "waltz_gentleman"}) {
            try (var stream = Objects.requireNonNull(AnimationChecks.class.getResourceAsStream("/assets/sccore/sccore/animations/" + id + ".json"))) {
                var asset = AnimationJson.read(stream);
                check(AnimationJson.read(AnimationJson.write(asset)).equals(asset), "往返失败：" + id);
                var pose = new AnimationPose();
                pose.blend(asset, 1000, 1);
                if (id.startsWith("waltz")) {
                    check(asset.duration() == 81 && asset.loopFrom() == 2 && pose.has(LEFT_SHIN), "华尔兹缺少循环或膝关节");
                } else if (id.equals("am_stand_to_lying")) {
                    near(pose.resolve(ROOT, PITCH, 0), Math.PI / 2);
                    near(pose.resolve(ROOT, Y, 0), 9.970448);
                    checkHead(pose, -10, 35, -45, 45);
                } else {
                    near(pose.resolve(ROOT, PITCH, 0), 1.5704461);
                    near(pose.resolve(ROOT, ROLL, 0), Math.toRadians(-89.888684));
                    checkHead(pose, -20, 25, -35, 10);
                    var start = new AnimationPose();
                    start.blend(asset, 0, 1);
                    checkHead(start, -10, 35, -45, 45);
                }
            }
        }
    }

    public static AnimationPose halfTurnPose(int sign) {
        var pose = new AnimationPose();
        pose.blend(AnimationClip.builder(1).key(HEAD, YAW, 0, 10)
                .key(HEAD, sign > 0 ? YAW_MAX : YAW_MIN, 0, sign * 180).build(), 0, 1);
        return pose;
    }

    private static void checkHead(AnimationPose pose, int up, int down, int left, int right) {
        near(pose.resolve(HEAD, PITCH, -1), Math.toRadians(up));
        near(pose.resolve(HEAD, PITCH, 1), Math.toRadians(down));
        near(pose.resolve(HEAD, YAW, -1), Math.toRadians(left));
        near(pose.resolve(HEAD, YAW, 1), Math.toRadians(right));
    }

    private static void headLimits() throws IOException {
        String json = """
                {"format_version":1,"duration":10,"loop_from":2,"joints":{"head":{
                  "pitch":[[0,-5],[10,15]],"pitch_min":[[0,-15]],"pitch_max":[[0,30],[10,10,"quad_in_out"]],
                  "yaw":[[0,15],[10,-5]],"yaw_min":[[0,-40],[10,-20]],"yaw_max":[[0,10],[10,0,"step"]]
                }}}
                """;
        var clip = AnimationJson.read(json);
        check(clip.equals(AnimationJson.read(AnimationJson.write(clip))), "头部限位往返丢失");
        var pose = new AnimationPose();
        pose.blend(clip, 13, 1);
        checkHead(pose, -10, 25, -25, 15);
        near(pose.resolve(HEAD, YAW, 0.1f), Math.toRadians(5) + 0.1);
        var displayed = new AnimationPose();
        displayed.blend(clip, 0, 1);
        displayed.approach(pose, 0.25f);
        near(displayed.resolve(HEAD, PITCH_MAX, 0), Math.toRadians(20));
        near(displayed.resolve(HEAD, YAW_MIN, 0), Math.toRadians(-30));
        near(displayed.resolve(RIGHT_FOOT, PITCH_MAX, 0.5f), 0.5);
        pose.blend(AnimationClip.builder(1).key(HEAD, PITCH, 0, 8).build(), 0, 1);
        near(pose.resolve(HEAD, PITCH, 1), Math.toRadians(8));
        near(pose.resolve(HEAD, YAW, 1), Math.toRadians(15));
        var partial = new AnimationPose();
        partial.blend(clip, 2.5, 0.5f);
        near(partial.resolve(HEAD, PITCH, 1), (1 + Math.toRadians(27.5)) / 2);
        near(partial.resolve(HEAD, YAW, -1), (Math.toRadians(-25) - 1) / 2);
        for (String invalid : new String[]{json.replace("head", "chest"), json.replace("\"pitch\"", "\"roll\""),
                json.replace("-15", "-91"), json.replace("30]", "-30]"), json.replace("-40", "1"),
                json.replace("\"yaw_max\":[[0,10]", "\"yaw_max\":[[0,181]")}) {
            try {
                AnimationJson.read(invalid);
                throw new AssertionError("接受了非法头部限位：" + invalid);
            } catch (IOException expected) {
                check(expected.getMessage() != null, "非法限位应提供错误原因");
            }
        }
    }

    private static void layers() {
        var low = ResourceLocation.parse("test:a");
        var high = ResourceLocation.parse("test:b");
        var clip = AnimationClip.builder(10).loopFrom(2).key(HEAD, X, 0, 0).key(HEAD, X, 10, 8, QUAD_IN_OUT)
                .key(HEAD, YAW, 0, 90).key(HEAD, YAW, 5, 45, STEP).build();
        var override = AnimationClip.builder(10).key(HEAD, X, 0, 5).build();
        var server = new AnimationLayers(Map.of(low, new Playback(low, 100, 1, 25, 0.5f, 1)));
        var client = new AnimationLayers(Map.of(high, new Playback(high, 100, 2, -1, 1, 0.5f),
                low, new Playback(high, 100, 3, -1, 1, 1)));
        var pose = new AnimationPose();
        pose.sampleLayers(Map.of(low, clip, high, override), server, client, 121, 0);
        near(pose.resolve(HEAD, X, 4), 3);
        near(pose.resolve(HEAD, YAW, 0), Math.PI / 2);
        near(pose.resolve(HEAD, Y, 9), 9);
        check(server.active(125).entries().isEmpty() && client.active(125) == client, "过期或常驻层处理错误");
        var tied = new AnimationLayers(Map.of(high, new Playback(high, 100, 1, -1, 1, 1)));
        var mixed = new AnimationPose();
        mixed.sampleLayers(Map.of(low, clip, high, override), tied, server, 110, 0);
        near(mixed.resolve(HEAD, X, 0), 5);
        near(mixed.resolve(HEAD, YAW, 0), Math.PI / 4);
        var partial = new AnimationPose();
        partial.blend(clip, 2.5, 0.5f);
        near(partial.resolve(HEAD, X, 3), 2);
        near(partial.resolve(HEAD, YAW, 0), Math.PI / 4);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            AnimationLayers.CODEC.encode(buffer, client);
            check(AnimationLayers.CODEC.decode(buffer).equals(client) && !buffer.isReadable(), "同步数据往返失败");
            buffer.writeVarInt(AnimationLayers.MAX_LAYERS + 1);
            try {
                AnimationLayers.CODEC.decode(buffer);
                throw new AssertionError("同步层数不应越界");
            } catch (IllegalArgumentException expected) {
                check(!buffer.isReadable(), "超限数据应在解码条目前拒绝");
            }
        } finally {
            buffer.release();
        }
    }
}
