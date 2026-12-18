package io.zershyan.sccore.features.cinematics.server;

import io.netty.buffer.Unpooled;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.clip.AnimationJson;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.scene.CinematicFraming;
import io.zershyan.sccore.api.cinematics.CinematicApi;
import io.zershyan.sccore.api.cinematics.npc.CinematicNpcAction;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import io.zershyan.sccore.features.cinematics.CinematicClock;
import io.zershyan.sccore.features.cinematics.CinematicCodecs;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition.Curve;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition.Effect;
import io.zershyan.sccore.features.cinematics.CinematicJson;
import io.zershyan.sccore.features.cinematics.CinematicPoseBuffer;
import io.zershyan.sccore.features.cinematics.CinematicPresentation;
import io.zershyan.sccore.features.cinematics.CinematicVisuals;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Pose;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import io.zershyan.sccore.example.cinematics.ExampleCinematics;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.ActorPose;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.Clock;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.ToClient;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.util.Mth;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.payload.MinecraftRegisterPayload;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.UUID;

@PrefixGameTestTemplate(false)
public final class CinematicGameTests {
    private static final String TEMPLATE = "cinematics_test";

    private CinematicGameTests() {
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void sceneRoundTrip(GameTestHelper test) {
        var scene = ExampleCinematics.hall();
        try {
            var restored = CinematicJson.read(CinematicCodecs.SCENE, CinematicJson.write(CinematicCodecs.SCENE, scene));
            test.assertTrue(scene.equals(restored), "场景 JSON 往返必须保留所有轨道");
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        test.assertTrue(CinematicValidation.validate(new CinematicScene(300, scene.options(), List.of())).isError(), "不得接收没有镜头的场景");
        var loaded = CinematicServer.get(test.getLevel().getServer());
        test.assertTrue(loaded != null && scene.equals(loaded.catalog().find(SCCore.id(ExampleCinematics.ID))), "大厅数据包必须在服务器启动时实际载入");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void sampleCutsAndAnchors(GameTestHelper test) {
        var camera = CinematicSampler.camera(ExampleCinematics.hall());
        Vec3 origin = new Vec3(20, 3, 30);
        var anchor = new CinematicAnchor(origin, 90);
        var target = new CinematicSampler.Target(anchor, origin.add(0, 1.6, 0));
        var first = Objects.requireNonNull(CinematicSampler.view(camera, 0, anchor, role -> target));
        test.assertTrue(first.position().distanceToSqr(anchor.toWorld(new Vec3(-3, 2.4, -4))) < 1.0e-10, "镜头起点必须随锚点变换");
        var before = Objects.requireNonNull(CinematicSampler.view(camera, 154.9, anchor, role -> target));
        var cut = Objects.requireNonNull(CinematicSampler.view(camera, 155, anchor, role -> target));
        test.assertTrue(cut.fov() == 46 && before.fov() > 57 && cut.position().distanceToSqr(before.position()) > 1, "硬切不能跨镜插值");
        test.assertTrue(CinematicSampler.view(camera, 155, anchor, role -> null) == null, "缺少演员锚点时不能使用世界原点替代");
        var yawCamera = new CameraTrack(List.of(new Shot(0, 10, Space.WORLD, Interpolation.LINEAR, Easing.LINEAR, null, List.of(
                new CameraKey(0, Vec3.ZERO, 179, 0, 0, 60), new CameraKey(10, Vec3.ZERO, -179, 0, 0, 70)))));
        var midpoint = Objects.requireNonNull(CinematicSampler.view(yawCamera, 5, anchor, role -> null));
        test.assertTrue(Math.abs(midpoint.yaw()) == 180 && midpoint.fov() == 65, "角度须走最短弧，FOV 须独立插值");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void perspectiveAndReturn(GameTestHelper test) {
        var scene = ExampleCinematics.reveal();
        var camera = CinematicSampler.camera(scene);
        var subject = new CinematicSampler.Target(CinematicAnchor.WORLD, new Vec3(0, 1.6, 0), 20, -12);
        CinematicSampler.Targets targets = role -> "lead".equals(role) ? subject : null;
        var first = Objects.requireNonNull(CinematicSampler.view(camera, 55, CinematicAnchor.WORLD, targets));
        var start = Objects.requireNonNull(CinematicSampler.view(camera, 60, CinematicAnchor.WORLD, targets));
        var mid = Objects.requireNonNull(CinematicSampler.view(camera, 90.5, CinematicAnchor.WORLD, targets));
        var far = Objects.requireNonNull(CinematicSampler.view(camera, 120, CinematicAnchor.WORLD, targets));
        test.assertTrue("lead".equals(first.eyeRole()) && first.position().equals(subject.eyes()) && first.yaw() == 20 && first.pitch() == -12,
                "第一人称必须取头部而非身体方向");
        test.assertTrue(start.position().equals(first.position()) && start.pitch() == first.pitch() && start.fov() == first.fov(), "平滑切换首帧不得跳变");
        test.assertTrue(mid.position().z < 0 && mid.position().z > -9 && mid.fov() > 70 && mid.fov() < 76 && mid.eyeRole() == null,
                "慢起步贝塞尔必须按横坐标求参并插值视场角");
        test.assertTrue(far.position().equals(new Vec3(0, 6, -18)) && far.fov() == 82, "远景需准确到达终点");
        test.assertValueEqual(CinematicSampler.view(camera, 90.5, CinematicAnchor.WORLD, targets), mid, "倒带再定位应得到完全相同的运镜");
        var close = Objects.requireNonNull(CinematicSampler.view(camera, 235, CinematicAnchor.WORLD, targets));
        var head = new CinematicSampler.View(0, new Vec3(-.12, 1.59, 1.08), 180, 8, 2, 70, "lead");
        var blend = new CinematicSampler.CameraBlend();
        var last = head;
        for (int i = 0; i <= 240; i++) {
            var frame = Objects.requireNonNull(CinematicSampler.frame(camera, 60 + i * .25, CinematicAnchor.WORLD, targets, null));
            var sample = blend.compose(frame, last, frame.to());
            test.assertTrue(sample.position().distanceTo(last.position()) < .22 && Math.abs(Mth.wrapDegrees(sample.yaw() - last.yaw())) < 2,
                    "脱离真实头部时位置或角度跳变：" + i);
            double travel = sample.position().distanceTo(head.position());
            if (travel < .75) test.assertTrue("lead".equals(sample.eyeRole()), "镜头尚未越过头部时不能绘制头模");
            if (travel > 1) test.assertTrue(sample.eyeRole() == null, "镜头离开角色后应显示完整模型");
            last = sample;
        }
        var orbit = Objects.requireNonNull(CinematicSampler.view(camera, 184, CinematicAnchor.WORLD, targets));
        var direction = subject.eyes().subtract(orbit.position()).normalize();
        test.assertTrue(direction.dot(Vec3.directionFromRotation(orbit.pitch(), orbit.yaw())) > .999, "共享注视点的两镜过渡时主体应留在画面中心");
        test.assertTrue(close.position().distanceTo(subject.eyes()) < 1.4 && close.fov() == 42, "定格在主角侧脸");
        var lead = scene.tracks().stream().filter(PoseTrack.class::isInstance).map(PoseTrack.class::cast).findFirst().orElseThrow();
        var pose = Objects.requireNonNull(CinematicSampler.pose(lead, 160, CinematicAnchor.WORLD));
        test.assertTrue(pose.position().equals(Vec3.ZERO), "示例须在侧脸镜头前归位，避免服务端恢复位置时主角消失");
        var back = new CinematicSampler.View(-1, new Vec3(4, 5, 6), -179, -30, -15, 95);
        var from = new CinematicSampler.View(0, Vec3.ZERO, 179, 30, 15, 45);
        var blended = new CinematicSampler.CameraFrame(from, back, .5, null).sample();
        test.assertTrue(Math.abs(blended.yaw()) == 180 && blended.pitch() == 0 && blended.roll() == 0 && blended.fov() == 70
                && blended.position().equals(back.position().scale(.5)), "回镜应同时移动、按最短弧转向并恢复 FOV");
        var forward = new CinematicSampler.View(1, Vec3.ZERO, 0, 0, 0, 70);
        var turning = new CinematicSampler.View(-1, Vec3.ZERO, 179, 0, 0, 70);
        var left = blend.compose(new CinematicSampler.CameraFrame(forward, turning, .49, null), forward, turning);
        var right = blend.compose(new CinematicSampler.CameraFrame(forward, back, .51, null), left, back);
        test.assertTrue(Math.abs(right.yaw() - left.yaw()) < 5, "回镜目标越过正后方时不能反向跳转");
        var viewer = CinematicSampler.camera(ExampleCinematics.transitions());
        test.assertTrue(CinematicSampler.view(viewer, 1, CinematicAnchor.WORLD, targets) == null, "没有观众不能退回世界原点");
        var pov = Objects.requireNonNull(CinematicSampler.view(viewer, 1, CinematicAnchor.WORLD, targets, subject));
        var front = Objects.requireNonNull(CinematicSampler.view(viewer, 30, CinematicAnchor.WORLD, targets, subject));
        var rear = Objects.requireNonNull(CinematicSampler.view(viewer, 60, CinematicAnchor.WORLD, targets, subject));
        test.assertTrue("".equals(pov.eyeRole()) && front.pitch() == 12 && rear.pitch() == -12 && Math.abs(front.yaw() - rear.yaw()) == 180
                && Math.abs(front.position().distanceTo(rear.position()) - 8) < .001, "观众的第一人称、第三人称正反面须区分");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void thirdPersonOrbit(GameTestHelper test) {
        var eyes = new Vec3(0, 1.62, 0);
        var viewer = new CinematicSampler.Target(CinematicAnchor.WORLD, eyes, 15, -12);
        var track = new CameraTrack(List.of(
                new Shot(0, 20, Space.SCENE, Perspective.THIRD_PERSON_FRONT, CinematicTransition.CUT),
                new Shot(20, 40, Space.SCENE, Perspective.THIRD_PERSON_BACK, CinematicTransition.RETURN)));
        var front = Objects.requireNonNull(CinematicSampler.view(track, 0, CinematicAnchor.WORLD, role -> null, viewer));
        var rear = Objects.requireNonNull(CinematicSampler.view(track, 39, CinematicAnchor.WORLD, role -> null, viewer));
        var focus = Objects.requireNonNull(front.focusOn(eyes));
        var nextEyes = eyes.add(1, 0, 0);
        var back = new CinematicSampler.View(-1, rear.position().add(1, 0, 0), rear.yaw(), rear.pitch(), 0, 70);
        for (int i = 0; i <= 64; i++) {
            double t = i / 64d;
            var shot = Objects.requireNonNull(CinematicSampler.view(track, 20 + 16 * t, CinematicAnchor.WORLD, role -> null, viewer));
            var returning = CinematicSampler.CameraFrame.returning(front, back, t, focus, nextEyes).sample();
            test.assertTrue(Math.abs(shot.position().distanceTo(eyes) - 4) < 1e-5, "第三人称正反切换不得穿过头部");
            test.assertTrue(Math.abs(returning.position().distanceTo(eyes.lerp(nextEyes, t)) - 4) < 1e-5, "回镜时须跟随移动的观众绕行");
        }
        var eye = new CinematicSampler.View(-1, eyes, 0, 0, 0, 70, "");
        var side = new CinematicSampler.View(0, eyes.add(1.4, 0, 0), 90, 0, 0, 42);
        var behind = new CinematicSampler.View(0, eyes.add(0, 0, -1.4), 0, 0, 0, 70);
        test.assertTrue(CinematicSampler.CameraFrame.returning(side, eye, .5, eyes, eyes).sample().eyeRole() == null
                && "".equals(CinematicSampler.CameraFrame.returning(behind, eye, .5, eyes, eyes).sample().eyeRole()),
                "回镜须保留尚未出画的侧脸，但从脑后接近时应先隐藏头模");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void cinematicFramingAndTransitions(GameTestHelper test) throws IOException {
        var framing = Options.DEFAULT.framing();
        test.assertTrue(framing.hud() == CinematicFraming.Hud.FADE && framing.aspect() == CinematicFraming.Aspect.SCOPE,
                "未配置时使用电影宽屏和 HUD 渐隐");
        test.assertTrue(CinematicFraming.Aspect.WIDE.barHeight(1600, 1000) == 50 && CinematicFraming.Aspect.WIDE.barHeight(2560, 1080) == 0
                && CinematicFraming.Aspect.NATIVE.barHeight(1600, 1000) == 0, "16:10 到 16:9 每侧 50 像素，超宽屏不得产生负黑边");
        test.assertTrue(framing.entrance(0) == 0 && framing.entrance(8) == .5 && framing.entrance(16) == 1, "黑边入场应连续");
        for (Curve curve : Curve.values()) {
            var transition = new CinematicTransition(Effect.MOVE, 20, curve);
            test.assertTrue(transition.progress(0) == 0 && transition.progress(20) == 1
                    && transition.progress(4) < transition.progress(4.5) && transition.progress(4.5) < transition.progress(19), "曲线进度无效：" + curve);
        }
        var server = Objects.requireNonNull(CinematicServer.get(test.getLevel().getServer()));
        var gallery = ExampleCinematics.transitions();
        test.assertValueEqual(server.catalog().find(SCCore.id(ExampleCinematics.TRANSITIONS_ID)), gallery, "转场示例必须由资源真实加载");
        test.assertValueEqual(server.catalog().find(SCCore.id(ExampleCinematics.REVEAL_ID)), ExampleCinematics.reveal(), "回镜示例必须由资源真实加载");
        long effects = CinematicSampler.camera(gallery).shots().stream().map(shot -> shot.transition().effect()).filter(Effect::composite).distinct().count();
        test.assertTrue(effects == 11, "必须包含全部 11 种合成转场");
        for (var hud : CinematicFraming.Hud.values()) {
            var frame = new CinematicFraming(CinematicFraming.Aspect.WIDE, hud, 12, new CinematicTransition(Effect.MOVE, 30, Curve.BEZIER, .3, .1, .7, .9));
            var scene = new CinematicScene(gallery.durationTicks(), new Options(frame, false, false, SkipMode.DISABLED), gallery.tracks());
            var presentation = CinematicPresentation.of(scene, Map.of());
            test.assertValueEqual(CinematicJson.read(CinematicPresentation.CODEC, CinematicJson.write(CinematicPresentation.CODEC, presentation)),
                    presentation, "网络表现往返必须保留转场、HUD 和回镜参数");
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void preserveLegacyFraming(GameTestHelper test) {
        var doc = CinematicSceneJson.fromScene(ExampleCinematics.hall()).json();
        var options = doc.getAsJsonObject("options");
        options.addProperty("hud", "fade");
        for (boolean hidden : List.of(false, true)) {
            options.addProperty("hide_hud", hidden);
            var hud = CinematicSceneJson.fromJson(doc).scene().options().framing().hud();
            test.assertTrue(hud == (hidden ? CinematicFraming.Hud.HIDE : CinematicFraming.Hud.KEEP), "旧场景显式指定的 HUD 不得变成渐隐");
        }
        options.remove("hud");
        options.remove("hide_hud");
        test.assertValueEqual(CinematicSceneJson.fromJson(doc).scene().options().framing(), CinematicFraming.DEFAULT, "未配置时应使用默认画幅和渐隐");
        var manual = new CinematicVisualTrack(List.of(new CinematicVisualTrack.OverlayKey(20, .1f, 0)),
                List.of(), List.of(), List.of(), List.of(), List.of());
        var scene = CinematicScene.builder(360).track(CinematicSampler.camera(ExampleCinematics.transitions())).track(manual).build();
        var view = CinematicPresentation.of(scene, Map.of());
        test.assertTrue(view.barHeight(1600, 1000, 16, 1) == 0 && view.barHeight(1600, 1000, 20, 1) == 100
                && view.barHeight(1600, 1000, 360, .5) == 50, "手动画幅首帧之前不得插入默认黑边，退场须与回镜同步");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void smoothActorPoseStream(GameTestHelper test) {
        var current = new Pose(Vec3.ZERO, 179, 0);
        var motion = new CinematicPoseBuffer(current, new ActorPose(new Pose(new Vec3(0, 0, 1), -179, 4), true, 4));
        test.assertValueEqual(motion.advance(), current, "收包刻只建立起点");
        var arrivals = Map.of(3, 8, 9, 12, 12, 16);
        for (int i = 1; i <= 16; i++) {
            var end = arrivals.get(i);
            if (end != null) {
                motion.receive(current, new ActorPose(new Pose(new Vec3(0, 0, end * .25), -181 + end * .5f, end), true, 4));
            }
            current = motion.advance();
            test.assertTrue(current.position().z == i * .25 && current.pitch() == i && Mth.wrapDegrees(current.yaw() - 179 - i * .5f) == 0,
                    "连续位姿每刻应等距且按最短弧转动：" + i);
        }
        test.assertValueEqual(motion.advance(), current, "失去后续位姿时应停在已知终点");
        motion.receive(current, new ActorPose(new Pose(new Vec3(0, 0, 5), 0, 0), true, 4));
        motion.advance();
        var seek = new ActorPose(new Pose(Vec3.ZERO, 0, 0), false, 0);
        motion.receive(current, seek);
        test.assertTrue(motion.advance().equals(seek.pose()) && !motion.onGround(), "主动定位应丢弃插值段并立即落位");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void periodicClockCorrectionIsContinuous(GameTestHelper test) {
        var clock = new CinematicClock();
        clock.synchronize(0, 10, 1, 0);
        clock.synchronize(0, 15, 1, 0);
        for (int i = 0; i < 36; i++) {
            double boundary = clock.elapsed(1);
            double rate = boundary - clock.elapsed(0);
            clock.advance();
            double nextRate = clock.elapsed(1) - clock.elapsed(0);
            test.assertTrue(Math.abs(boundary - clock.elapsed(0)) < 1e-8 && Math.abs(nextRate - rate) < .07 && nextRate > 0,
                    "周期对时不能瞬移、倒退或突变速率");
        }
        test.assertTrue(Math.abs(clock.elapsed(0) - 51) < .1, "软校时须收敛到服务端时间");
        clock.synchronize(1, 3, 0, 0);
        test.assertTrue(clock.elapsed(.9f) == 3, "主动定位和暂停不可被平滑推迟");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void partnerSquatsHoldAndCut(GameTestHelper test) throws IOException {
        var server = Objects.requireNonNull(CinematicServer.get(test.getLevel().getServer()));
        var scene = Objects.requireNonNull(server.catalog().find(SCCore.id(ExampleCinematics.PARTNER_SQUATS_ID)));
        var anchor = new CinematicAnchor(new Vec3(20, 3, 30), 45);
        var camera = CinematicSampler.camera(scene);
        var first = sampleView(camera, anchor, 0);
        Vec3 previous = first.position().subtract(anchor.origin());
        double sweep = 0;
        for (int tick = 5; tick <= 160; tick += 5) {
            var current = sampleView(camera, anchor, tick).position().subtract(anchor.origin());
            double turn = Math.atan2(previous.x * current.z - previous.z * current.x,
                    previous.x * current.x + previous.z * current.z);
            test.assertTrue(turn > 0 && Math.abs(current.horizontalDistance() - 5) < 1e-7, "镜头须沿同一方向绕场");
            sweep += turn;
            previous = current;
        }
        var held = sampleView(camera, anchor, 179.99);
        var wide = sampleView(camera, anchor, 180);
        test.assertTrue(Math.abs(sweep - Math.TAU) < 1e-7 && first.position().equals(held.position()), "镜头须绕一圈后定住");
        test.assertTrue(wide.position().distanceTo(held.position()) > 5 && wide.equals(sampleView(camera, anchor, 239)),
                "第 180 tick 须直接切到固定远景");

        var actors = scene.tracks().stream().filter(PoseTrack.class::isInstance).map(PoseTrack.class::cast).toList();
        test.assertTrue(actors.size() == 2 && CinematicSampler.bindingRoles(scene).equals(Set.of("left", "right")), "必须绑定两名玩家");
        var firstPose = Objects.requireNonNull(CinematicSampler.pose(actors.get(0), 0, CinematicAnchor.WORLD));
        var secondPose = Objects.requireNonNull(CinematicSampler.pose(actors.get(1), 0, CinematicAnchor.WORLD));
        test.assertTrue(firstPose.position().x < 0 && firstPose.yaw() == -90 && secondPose.position().x > 0 && secondPose.yaw() == 90,
                "两名玩家必须面对面");
        var expected = List.of(new Clip(0, scene.durationTicks(), ExampleCinematics.PARTNER_SQUAT));
        var tracks = scene.tracks().stream().filter(AnimationTrack.class::isInstance).map(AnimationTrack.class::cast).toList();
        test.assertTrue(tracks.size() == 2 && tracks.stream().allMatch(track -> track.clips().equals(expected)), "两名玩家须同步蹲到收尾");

        var animationFile = FileToIdConverter.json("sccore/animations").idToFile(ExampleCinematics.PARTNER_SQUAT);
        try (var resource = ExampleCinematics.class.getResourceAsStream("/assets/" + animationFile.getNamespace() + "/" + animationFile.getPath())) {
            var squat = AnimationJson.read(Objects.requireNonNull(resource, "缺少生成的深蹲动作"));
            test.assertTrue(squat.equals(ExampleCinematics.partnerSquat()) && squat.loopFrom() == 0
                    && scene.durationTicks() % squat.duration() == 0 && squat.movement().isEmpty() && squat.camera().isEmpty(), "动作须循环且只含姿态");
            test.assertTrue(squat.joints().values().stream().flatMap(channels -> channels.values().stream())
                    .allMatch(keys -> keys.getFirst().value() == keys.getLast().value()), "深蹲循环首尾须连续");
        }
        test.succeed();
    }

    private static CinematicSampler.View sampleView(CameraTrack camera, CinematicAnchor anchor, double tick) {
        return Objects.requireNonNull(CinematicSampler.view(camera, tick, anchor, role -> null));
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void reloadRetainsOnlyBrokenEntries(GameTestHelper test) {
        var id = SCCore.id("reload_test");
        var javaScene = ExampleCinematics.hall();
        var packScene = new CinematicScene(javaScene.durationTicks(), new Options(false, false, false), javaScene.tracks());
        var catalog = new CinematicCatalog(Map.of(id, javaScene));
        catalog.publish(new CinematicCatalog.Scan(Set.of(id), Map.of(id, CinematicSceneJson.fromScene(packScene))));
        var pinned = catalog.find(id);
        catalog.publish(new CinematicCatalog.Scan(Set.of(id), Map.of()));
        test.assertTrue(catalog.find(id) == packScene, "坏文件应保留上一份有效覆盖");
        catalog.publish(new CinematicCatalog.Scan(Set.of(), Map.of()));
        test.assertTrue(catalog.find(id) == javaScene && pinned == packScene, "删除覆盖不应改变正在播放的旧快照");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void scheduleAndClock(GameTestHelper test) {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        var schedule = new CinematicSchedule(Set.of(a, b), 100);
        test.assertTrue(!schedule.ready(UUID.randomUUID()) && schedule.ready(a) && !schedule.ready(a), "无效或者重复就绪不得通过");
        test.assertTrue(!schedule.schedule(105, 100) && schedule.ready(b) && schedule.schedule(106, 100), "仅在全部参与者就绪后排期");
        test.assertTrue(!schedule.start(113) && schedule.start(114) && schedule.elapsed(120) == 6, "演员不能在预定 tick 前开始");
        var expired = new CinematicSchedule(Set.of(a), 0);
        test.assertTrue(expired.expired(100) && !expired.schedule(100, 0), "超时不能开始演出");
        var clock = new CinematicClock();
        clock.synchronize(106, 114, 100);
        for (int i = 0; i < 7; i++) clock.advance();
        test.assertTrue(Math.abs(clock.elapsed(0)) < .01 && clock.elapsed(.5f) > 0, "应补偿单程延迟并支持帧间采样");
        for (int i = 0; i < 70; i++) clock.advance();
        double halted = clock.elapsed(0);
        clock.advance();
        test.assertTrue(clock.elapsed(.9f) == halted, "丢失时标时外推不得无限进行");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    @SuppressWarnings("removal")
    public static void rejectAlpha43BeforePrepare(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var player = test.makeMockServerPlayerInLevel();
        try {
            var legacy = Set.of(SCCore.id("cg/v2/state"), SCCore.id("cg/v2/response"));
            var current = Set.of(ToClient.TYPE.id(), CinematicPackets.Response.TYPE.id());
            player.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(new MinecraftRegisterPayload(legacy)));
            test.assertTrue(legacy.stream().allMatch(player.connection::hasChannel) && current.stream().noneMatch(player.connection::hasChannel),
                    "新版状态和回执通道均不得与 Alpha 43 重名");
            var sessions = CinematicServer.sessionIds(server);
            var request = new CinematicApi.PlayRequest(SCCore.id(ExampleCinematics.TRANSITIONS_ID), Set.of(player.getUUID()),
                    level.dimension(), CinematicAnchor.WORLD, Map.of());
            var rejected = new CinematicApi.Rejected(CinematicApi.Failure.MISSING_CHANNEL, player.getScoreboardName());
            test.assertValueEqual(SCCoreApi.cinematics(server).play(request), rejected, "Alpha 43 客户端须在准备默认过场前被拒绝");
            test.assertValueEqual(CinematicServer.sessionIds(server), sessions, "协议不匹配时不得创建会话");

            player.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(new MinecraftRegisterPayload(current)));
            test.assertTrue(CinematicPackets.available(player), "同版客户端具备状态与回执通道时应可播放");
        } finally {
            server.getPlayerList().remove(player);
        }
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void rejectsMissingParticipants(GameTestHelper test) {
        var api = SCCoreApi.cinematics(test.getLevel().getServer());
        var id = SCCore.id(ExampleCinematics.ID);
        var request = new CinematicApi.PlayRequest(id, Set.of(UUID.randomUUID()), test.getLevel().dimension(),
                CinematicAnchor.WORLD, Map.of("lead", UUID.randomUUID()));
        test.assertTrue(api.play(request) instanceof CinematicApi.Rejected rejected
                && rejected.reason() == CinematicApi.Failure.INVALID_PARTICIPANT, "无法绑定演员时应在开播前拒绝");
        UUID missing = UUID.randomUUID();
        test.assertTrue(!api.stop(missing) && api.status(missing).isEmpty(), "停止不存在的会话应为幂等空操作");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void timelineControlsAndEvents(GameTestHelper test) {
        var first = SCCore.id("first");
        var second = SCCore.id("second");
        var third = SCCore.id("third");
        var timeline = new CinematicTimeline(30, List.of(new TimelineEvent(0, first), new TimelineEvent(3, first),
                new TimelineEvent(3, second), new TimelineEvent(6, third)));
        var fired = new ArrayList<TimelineEvent>();
        timeline.start(100);
        timeline.fire(fired::add);
        timeline.rate(4);
        timeline.advance(101);
        timeline.fire(fired::add);
        test.assertTrue(fired.stream().map(TimelineEvent::event).toList().equals(List.of(first, first, second)),
                "倍速跨刻必须保留起始事件和同刻顺序");
        timeline.pause(true);
        int revision = timeline.revision();
        timeline.advance(180);
        test.assertTrue(timeline.position() == 4 && revision == 2, "暂停不得推进游标");
        timeline.seek(8, 180);
        timeline.fire(fired::add);
        test.assertTrue(fired.size() == 3, "向前定位不得补发事件");
        timeline.seek(2, 180);
        timeline.pause(false);
        timeline.rate(.25);
        timeline.advance(196);
        timeline.fire(fired::add);
        test.assertTrue(timeline.position() == 6 && fired.size() == 4 && fired.getLast().event().equals(third),
                "倒回后只能触发尚未执行的事件");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void voteCountsOnlyCurrentViewers(GameTestHelper test) {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        var viewers = new HashSet<>(Set.of(a, b, c));
        var majority = new CinematicVotes(SkipMode.MAJORITY);
        var unanimous = new CinematicVotes(SkipMode.UNANIMOUS);
        test.assertTrue(!majority.cast(UUID.randomUUID(), viewers), "旁观者不得投票");
        test.assertTrue(majority.cast(a, viewers) && !majority.cast(a, viewers) && !majority.passed(3), "重复投票不得计数");
        test.assertTrue(majority.cast(b, viewers) && majority.passed(3), "两票达到三人严格多数");
        test.assertTrue(unanimous.cast(a, viewers) && unanimous.cast(b, viewers) && !unanimous.passed(3), "全票仍差一人");
        viewers.remove(c);
        unanimous.remove(c);
        test.assertTrue(unanimous.passed(2), "离线后以当前观众重算全票");
        viewers.remove(a);
        majority.remove(a);
        test.assertTrue(majority.count() == 1 && majority.passed(1) && !majority.passed(0), "离场者的票不得保留");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void playbackClockAndSceneRoundTrip(GameTestHelper test) throws IOException {
        var hall = ExampleCinematics.hall();
        var scene = CinematicScene.builder(hall.durationTicks())
                .options(new Options(true, true, true, SkipMode.MAJORITY))
                .track(CinematicSampler.camera(hall)).track(new EventTrack(List.of(new TimelineEvent(0, SCCore.id("marker")))))
                .build();
        var encoded = CinematicSceneJson.write(CinematicSceneJson.fromScene(scene));
        var restored = CinematicSceneJson.read(encoded).scene();
        test.assertTrue(hall.formatVersion() == 1 && restored.formatVersion() == 1 && scene.equals(restored), "完整过场统一使用 V1");
        test.assertTrue(CinematicValidation.validate(new CinematicScene(2, scene.durationTicks(), scene.options(), scene.tracks())).isError(),
                "播放模型只接受 V1；Alpha 编号由 JSON 文档入口归一");
        var packet = new ToClient(UUID.randomUUID(), 1, new Clock(3, 1, 18.5, 4, true, 100));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ToClient.CODEC.encode(buffer, packet);
            test.assertTrue(packet.equals(ToClient.CODEC.decode(buffer)) && !buffer.isReadable(), "播控包必须保持既有协议并完整往返");
        } finally {
            buffer.release();
        }
        var clock = new CinematicClock();
        clock.synchronize(1, 2.0, 4, 0);
        clock.advance();
        test.assertTrue(clock.elapsed(.5f) == 8, "四倍速应保留渲染小数刻");
        test.assertTrue(clock.synchronize(2, 6.5, 0, 100), "暂停应发布新修订");
        clock.advance();
        test.assertTrue(!clock.synchronize(1, 200.0, 4, 0) && clock.elapsed(.9f) == 6.5, "旧修订不得恢复已暂停时间轴");
        test.assertTrue(clock.synchronize(3, 1.0, .25, 0) && clock.elapsed(.5f) == 1.125, "向后定位必须立即生效");
        test.assertTrue(!CinematicPackets.validRate(Double.NaN) && !CinematicPackets.validRate(5), "不得接收非有限或超限速率");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void stagePresentationAndAudienceBindings(GameTestHelper test) {
        var stage = ExampleCinematics.stage();
        test.assertTrue(CinematicSampler.bindingRoles(stage).equals(Set.of("lead", "guide")), "替身不得要求服务端 UUID 绑定");
        var presentation = CinematicPresentation.of(stage, Map.of());
        test.assertTrue(presentation.virtualActors().size() == 1 && !presentation.visuals().sounds().isEmpty(), "观众应得到替身与表现轨道");
        var sky = Objects.requireNonNull(CinematicVisuals.environment(presentation.visuals(), 27.5));
        test.assertTrue(sky.dayTime() == 6900 && Math.abs(sky.rain() - .275f) < .001f, "天色和降雨应取相同游标的插值");
        var target = CinematicSampler.virtualTarget(presentation.virtualActors().getFirst(), 155, CinematicAnchor.WORLD);
        var view = Objects.requireNonNull(CinematicSampler.view(presentation.camera(), 160, CinematicAnchor.WORLD, role -> target));
        var shaken = CinematicVisuals.shake(presentation.visuals(), view, 160);
        test.assertTrue(!shaken.equals(view) && shaken.equals(CinematicVisuals.shake(presentation.visuals(), view, 160)), "同一游标的抖动必须可重现");
        test.assertTrue(CinematicVisuals.subtitle(presentation.visuals(), 160) != null && CinematicVisuals.subtitle(presentation.visuals(), 140) == null,
                "定位后的字幕按区间重算");
        var server = Objects.requireNonNull(CinematicServer.get(test.getLevel().getServer()));
        test.assertTrue(stage.equals(server.catalog().find(SCCore.id(ExampleCinematics.P1_ID))), "专用服必须实际加载新样片");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void npcPoseAndActionAreRestored(GameTestHelper test) {
        var npc = test.spawn(EntityType.VILLAGER, new BlockPos(0, 6, 0));
        var level = test.getLevel();
        Vec3 initial = npc.position();
        float initialHead = npc.getYHeadRot();
        var actionId = SCCore.id("test_action");
        var counter = new AtomicInteger();
        var stopped = new AtomicInteger();
        CinematicNpcAction action = actor -> new CinematicNpcAction.Playback() {
            @Override public void sample(double position, double rate) {
                if (actor == npc && position == 2 && rate == 0) counter.incrementAndGet();
            }
            @Override public void stop() { stopped.incrementAndGet(); }
        };
        var actors = new CinematicNpcs(CinematicAnchor.WORLD, true, Map.of(actionId, action));
        var track = new NpcTrack("npc", Space.WORLD, true, List.of(
                new NpcKey(0, initial, 0, 0, 0, NpcStance.STANDING), new NpcKey(4, initial.add(.4, 0, 0), 15, 70, -5, NpcStance.STANDING)),
                List.of(new NpcAction(0, 4, actionId, false)));
        actors.add(npc, track);
        test.assertTrue(actors.freezes(npc) && !npc.isNoAi() && CinematicNpcs.valid(npc, level), "AI 抑制不得持久化为 NoAI");
        test.assertTrue(actors.advance(2, 0), "NPC 的空地移动预检应通过");
        test.assertTrue(npc.position().distanceToSqr(initial.add(.2, 0, 0)) < .0001, "NPC 位移应按暂停游标采样");
        test.assertTrue(Math.abs(npc.getYHeadRot() - 35) < .1 && counter.get() == 1, "头部旋转和动作应接收准确的暂停游标");
        actors.release(null);
        test.assertTrue(stopped.get() == 1 && npc.position().distanceToSqr(initial) < .0001 && Math.abs(npc.getYHeadRot() - initialHead) < .01,
                "结束时应只清理自己的动作并恢复位置和头部朝向");
        test.succeed();
    }
}
