package io.zershyan.sccore.features.cinematics.server;

import io.netty.buffer.Unpooled;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.clip.AnimationJson;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.CinematicApi;
import io.zershyan.sccore.api.cinematics.npc.CinematicNpcAction;
import io.zershyan.sccore.features.cinematics.CinematicPresentation;
import io.zershyan.sccore.features.cinematics.CinematicVisuals;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson;
import io.zershyan.sccore.features.cinematics.CinematicClock;
import io.zershyan.sccore.features.cinematics.CinematicCodecs;
import io.zershyan.sccore.features.cinematics.CinematicJson;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import io.zershyan.sccore.example.cinematics.ExampleCinematics;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.Clock;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.ToClient;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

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
