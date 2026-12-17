package io.zershyan.sccore.features.animation;

import io.zershyan.sccore.registry.attachment.AnimationLayers;
import io.zershyan.sccore.registry.attachment.MovementFrame;
import io.netty.buffer.Unpooled;
import io.zershyan.sccore.features.animation.client.AnimationCamera;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.clip.AnimationJson;
import io.zershyan.sccore.api.animation.Playback;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static io.zershyan.sccore.features.animation.AnimationChecks.check;
import static io.zershyan.sccore.features.animation.AnimationChecks.near;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.CameraChannel;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.MovementChannel;

final class AnimationTrackChecks {
    private static final ResourceLocation A = ResourceLocation.parse("test:a");
    private static final ResourceLocation B = ResourceLocation.parse("test:b");

    static void run() throws IOException {
        formats();
        documentExtensions();
        movement();
        camera();
        control();
    }

    private static void formats() throws IOException {
        String json = """
                {"format_version":1,"duration":10,"movement":{"z":[[0,0],[10,2,"quad_in_out"]]},
                 "camera":{"x":[[0,1]],"fov":[[0,70],[10,50]]},"joints":{"chest":{"roll":[[0,10]]}}}
                """;
        var clip = AnimationJson.read(json);
        check(clip.equals(AnimationJson.read(AnimationJson.write(clip))), "关节、移动和镜头往返失败");
        var timeline = new AnimationTimeline(clip, new Playback(A, 10, 0, 20, .5f, 1));
        vector(timeline.displacement(10, 15, 0), 0, 0, .25);
        vector(timeline.displacement(10, 30, 90), -2, 0, 0);
        vector(timeline.displacement(30, 60, 90), 0, 0, 0);
        near(AnimationTimeline.sample(clip.camera().get(CameraChannel.FOV), timeline.tick(14, .5f)), 65.5);
        for (String invalid : new String[]{json.replace("\"z\"", "\"roll\""), json.replace("[0,0]", "[0,2]"),
                json.replace("[0,0]", "[1,0]"), json.replace("[0,70]", "[0,180]"), json.replace("[0,1]", "[0,33]"),
                json.replace("\"x\"", "\"zoom\""), json.replace("\"x\"", "\"fov\""), json.replace("[10,50]", "[0,50]"),
                json.replace("\"camera\":", "\"camera\":{\"y\":[[0,0]]},\"camera\":"), json.replace("[0,1]", "[11,1]")}) {
            try {
                AnimationJson.read(invalid);
                throw new AssertionError("接受了非法控制轨：" + invalid);
            } catch (IOException expected) {
                check(expected.getMessage() != null, "控制轨错误应提供原因");
            }
        }
        var builder = AnimationClip.builder(AnimationClip.MAX_KEYS).movement(MovementChannel.X, 0, 0);
        for (int i = 0; i < AnimationClip.MAX_KEYS; i++) builder.camera(CameraChannel.YAW, i, 0);
        try {
            builder.build();
            throw new AssertionError("移动和镜头必须共享关键帧上限");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("关键帧"), "应拒绝总数超限");
        }
    }

    private static void documentExtensions() throws IOException {
        String json = """
                {"format_version":1,"duration":10,"author":"示例",
                 "extensions":{"test:a":{"gain":2},"other:unknown":{"extensions":[true]}},
                 "camera":{"fov":[[0,70],{"tick":10,"value":50,"interpolation_hint":"next",
                                        "extensions":{"test:key":{"note":"末帧"}}}]}}
                """;
        var document = AnimationJson.readDocument(json);
        check(document.clip().camera().get(CameraChannel.FOV).size() == 2, "支持混合元组和对象关键帧");
        var root = document.json();
        var gain = io.zershyan.sccore.api.json.JsonExtensions.read(root, A,
                com.mojang.serialization.Codec.INT.fieldOf("gain").codec()).getOrThrow();
        check(gain.orElseThrow() == 2, "下游可用自己的 Codec 读取已知扩展");
        root.remove("extensions");
        var restored = AnimationJson.readDocument(AnimationJson.writeDocument(document));
        check(restored.json().equals(document.json()) && restored.json().has("extensions"), "未知扩展及关键帧字段应无损往返");
        for (String invalid : List.of(json.replace("test:a", "unqualified"),
                json.replace("\"gain\":2", "\"gain\":2,\"gain\":3"),
                json.replace("\"tick\":10", "\"tick\":99"))) {
            try {
                AnimationJson.readDocument(invalid);
                throw new AssertionError("接受了非法扩展文档");
            } catch (IOException expected) {
                check(expected.getMessage() != null, "非法扩展文档应提供错误原因");
            }
        }
    }

    private static void movement() throws IOException {
        var clip = AnimationClip.builder(10).loopFrom(2)
                .movement(MovementChannel.X, 0, 0).movement(MovementChannel.X, 2, 1)
                .movement(MovementChannel.Z, 0, 0).movement(MovementChannel.Z, 10, 5)
                .movement(MovementChannel.YAW, 0, 0).movement(MovementChannel.YAW, 10, 90).build();
        check(AnimationJson.read(AnimationJson.write(clip)).equals(clip), "应允许纯服务端位移");
        var motion = new AnimationTimeline(clip, new Playback(A, 100, 0, -1, 1, 1));
        vector(motion.displacement(100, 110, 0), 1, 0, 5);
        vector(motion.displacement(109, 111, 0), 0, 0, 1);
        vector(motion.displacement(110, 134, 0), 0, 0, 12);
        near(motion.yaw(110, 15), 105);
        near(motion.yaw(118, 15), 177);
        var shortPlay = new AnimationTimeline(clip, new Playback(A, 100, 0, 3, 2, 1));
        vector(shortPlay.displacement(100, 180, 0), 1, 0, 3);
        near(shortPlay.yaw(180, 0), 54);
        var paused = new AnimationTimeline(clip, new Playback(A, 100, 0, -1, 0, 1));
        vector(paused.displacement(100, 120, 20), 0, 0, 0);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var frame = new MovementFrame(new Vec3(3.5, 64, -180.125), -46, 12, true);
            MovementFrame.CODEC.encode(buffer, frame);
            check(MovementFrame.CODEC.decode(buffer).equals(frame) && !buffer.isReadable(), "玩家位置同步往返失败");
        } finally {
            buffer.release();
        }
    }

    private static void camera() throws IOException {
        var builder = AnimationClip.builder(10).camera(CameraChannel.X, 0, 0).camera(CameraChannel.X, 10, 2)
                .camera(CameraChannel.Y, 0, 1.4f).camera(CameraChannel.Z, 0, -4);
        var playback = new Playback(A, 0, 0, 10, 1, 1);
        var auto = new AnimationTimeline(builder.build(), playback);
        check(AnimationJson.read(AnimationJson.write(auto.clip())).equals(auto.clip()), "应允许独立的镜头动画");
        var feet = new Vec3(2, 64, 1);
        var view = AnimationCamera.at(auto, 0, feet, 90, 2);
        vector(view.position(10), 6, 65.4, 1);
        vector(view.position(1.5f), 3.5, 65.4, 1);
        near(view.yaw(), 90);
        near(view.pitch(), 0);
        var manual = new AnimationTimeline(builder.camera(CameraChannel.YAW, 0, -60).camera(CameraChannel.PITCH, 0, 20)
                .camera(CameraChannel.ROLL, 0, 0).camera(CameraChannel.ROLL, 10, 10).build(), playback);
        var shot = AnimationCamera.at(manual, 5, feet, 90, 2);
        vector(shot.position(10), 6, 65.4, 2);
        near(shot.yaw(), 30);
        near(shot.pitch(), 20);
        near(shot.roll(), 5);
        check(shot.aimYaw() != shot.yaw(), "自定义取景不能改变遮挡检测方向");
    }

    private static void control() {
        var movement = AnimationClip.builder(4).movement(MovementChannel.Z, 0, 0).build();
        var camera = AnimationClip.builder(4).camera(CameraChannel.Z, 0, -2).build();
        var clips = Map.of(A, movement, B, camera);
        var lower = new Playback(A, 0, 2, -1, 1, 1);
        var higher = new Playback(B, 0, 3, 4, 1, 1);
        var server = new AnimationLayers(Map.of(A, lower));
        var local = new AnimationLayers(Map.of(A, higher, B, higher));
        var selectedMotion = server.select(local, 1, clips, clip -> !clip.movement().isEmpty());
        var selectedCamera = server.select(local, 1, clips, clip -> !clip.camera().isEmpty());
        check(selectedMotion != null && selectedMotion.playback() == lower, "镜头不能覆盖移动");
        check(selectedCamera != null && selectedCamera.playback() == higher, "高优先级镜头未生效");
        check(server.select(local, 4, clips, clip -> !clip.camera().isEmpty()) == null, "过期镜头应释放");
        var muted = new AnimationLayers(Map.of(A, higher, B, new Playback(B, 0, 9, -1, 1, 0)));
        check(server.select(muted, 1, clips, clip -> !clip.camera().isEmpty()) == null, "同名本地层或零权重层不应夺取视角");
    }

    private static void vector(Vec3 value, double x, double y, double z) {
        check(value.distanceToSqr(new Vec3(x, y, z)) < 1e-9, "位置不匹配：" + value);
    }
}
