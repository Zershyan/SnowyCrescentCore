package io.zershyan.sccore.example.cinematics;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.cinematics.scene.CinematicFraming;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition.Curve;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition.Effect;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

public final class ExampleCinematics {
    public static final String ID = "example_hall";
    public static final String P1_ID = "example_stage";
    public static final String PARTNER_SQUATS_ID = "example/partner_squats";
    public static final String REVEAL_ID = "example/reveal";
    public static final String TRANSITIONS_ID = "example/transitions";
    public static final ResourceLocation PARTNER_SQUAT = SCCore.id("example/partner_squat");

    private ExampleCinematics() {
    }

    public static CinematicScene hall() {
        return CinematicScene.builder(300)
                .options(new Options(true, true, true))
                .track(new CameraTrack(List.of(
                        new Shot(0, 155, Space.SCENE, Interpolation.CATMULL_ROM, Easing.SMOOTHSTEP, Aim.actor("lead"), List.of(
                                key(0, -3, 2.4, -4, 0, 70),
                                key(70, -4, 2.8, 1, -6, 63),
                                key(155, -1, 3.5, 5, 0, 58))),
                        new Shot(155, 300, Space.actor("lead"), Interpolation.LINEAR, Easing.SMOOTHSTEP, Aim.actor("lead"), List.of(
                                key(155, 3, 1.9, 4, 0, 46),
                                key(300, 4, 3, 6, 4, 59))))))
                .track(new PoseTrack("lead", Space.SCENE, List.of(
                        new PoseKey(0, new Vec3(0, 0, 2), 0, 0),
                        new PoseKey(80, new Vec3(0, 0, 5), 0, 0),
                        new PoseKey(155, new Vec3(0, 0, 5), 55, 0),
                        new PoseKey(300, new Vec3(0, 0, 5), 55, 0))))
                .track(new AnimationTrack("lead", List.of(new Clip(155, 265, SCCore.id("waltz_lady")))))
                .build();
    }

    public static CinematicScene stage() {
        var hall = hall();
        return CinematicScene.builder(300)
                .options(new Options(true, true, true, SkipMode.MAJORITY))
                .track(new CameraTrack(List.of(
                        new Shot(0, 155, Space.SCENE, Interpolation.CATMULL_ROM, Easing.SMOOTHSTEP, Aim.point(new Vec3(0, 1.3, 4), true), List.of(
                                key(0, -2, 2.4, -4, 0, 76), key(75, -4, 2.8, 0, -3, 69), key(155, -1, 3, 2, 0, 65))),
                        new Shot(155, 300, Space.SCENE, Interpolation.LINEAR, Easing.SMOOTHSTEP, Aim.actor("puppet"), List.of(
                                key(155, 4, 2.6, 0, 0, 65), key(300, 4, 3, 1, 3, 69))))))
                .track(hall.tracks().get(1)).track(hall.tracks().get(2))
                .track(new NpcTrack("guide", Space.SCENE, true, List.of(
                        new NpcKey(0, new Vec3(-2, 0, 2), 0, 0, 0, NpcStance.STANDING),
                        new NpcKey(95, new Vec3(-2, 0, 5), 0, 0, 0, NpcStance.STANDING),
                        new NpcKey(220, new Vec3(-2, 0, 5), 0, 45, -5, NpcStance.STANDING)), List.of()))
                .track(new VirtualTrack("puppet", VirtualModel.PLAYER, Space.SCENE, List.of(
                        new PoseKey(0, new Vec3(2, 0, 4), 180, 0), new PoseKey(300, new Vec3(3, 0, 5), 160, 0)),
                        List.of(new Clip(0, 260, SCCore.id("waltz_lady")))))
                .track(new CinematicVisualTrack(
                        List.of(new OverlayKey(0, .11f, .8f), new OverlayKey(20, .11f, 0), new OverlayKey(268, .11f, 0), new OverlayKey(300, 0, 1)),
                        List.of(new Subtitle(8, 94, "cinematic.sccore.stage.opening", true),
                                new Subtitle(156, 250, "cinematic.sccore.stage.cut", true)),
                        List.of(new Shake(155, 178, 2.5f, 3)),
                        List.of(new Sound(24, ResourceLocation.withDefaultNamespace("block.note_block.chime"), null, .85f, 1)),
                        List.of(new Particles(30, ResourceLocation.withDefaultNamespace("end_rod"), new Vec3(0, 2.4, 4), new Vec3(0, .03, 0), 12, .7f)),
                        List.of(new EnvironmentKey(0, 1200, 0f, 0f, 0xaabbcc, 140f), new EnvironmentKey(55, 12_600, .55f, .15f, 0x454a77, 54f),
                                new EnvironmentKey(300, 17_000, 0f, 0f, 0x606994, 100f))))
                .build();
    }

    public static CinematicScene reveal() {
        var lead = Space.actor("lead");
        var pullBack = new CinematicTransition(Effect.MOVE, 60, Curve.BEZIER, .72, .02, .82, 1);
        var closeUp = new CinematicTransition(Effect.MOVE, 44, Curve.SMOOTHSTEP);
        var framing = new CinematicFraming(CinematicFraming.Aspect.SCOPE, CinematicFraming.Hud.FADE, 20,
                new CinematicTransition(Effect.MOVE, 32, Curve.BEZIER));
        return CinematicScene.builder(240)
                .options(new Options(framing, false, true, SkipMode.INDIVIDUAL))
                .track(new CameraTrack(List.of(
                        new Shot(0, 60, lead, Perspective.FIRST_PERSON, CinematicTransition.CUT),
                        new Shot(60, 160, lead, Interpolation.LINEAR, Easing.SMOOTHSTEP, Aim.actor("lead"),
                                List.of(key(60, 0, 17, -18, 0, 82), key(112, 0, 6, -18, 0, 82)), Perspective.CAMERA, pullBack),
                        new Shot(160, 240, lead, Interpolation.LINEAR, Easing.LINEAR, Aim.actor("lead"),
                                List.of(key(160, 1.18, 1.65, .68, 0, 42)), Perspective.CAMERA, closeUp))))
                .track(new PoseTrack("lead", Space.SCENE, List.of(
                        new PoseKey(0, Vec3.ZERO, 0, 0), new PoseKey(48, new Vec3(0, 0, 4), 0, -12),
                        new PoseKey(110, new Vec3(0, 0, 4), 0, 0),
                        new PoseKey(120, new Vec3(0, 0, 3.6), 0, 0),
                        new PoseKey(144, new Vec3(0, 0, .4), 0, 0), new PoseKey(154, Vec3.ZERO, 0, 0))))
                .track(new AnimationTrack("lead", List.of(new Clip(78, 159, SCCore.id("waltz_gentleman")))))
                .build();
    }

    public static CinematicScene transitions() {
        var shots = new ArrayList<Shot>();
        shots.add(new Shot(0, 30, Space.SCENE, Perspective.FIRST_PERSON, CinematicTransition.CUT));
        for (Effect effect : Effect.values()) {
            if (!effect.composite()) continue;
            int start = shots.size() * 30;
            var perspective = shots.size() % 2 == 0 ? Perspective.THIRD_PERSON_BACK : Perspective.THIRD_PERSON_FRONT;
            shots.add(new Shot(start, start + 30, Space.SCENE, perspective, new CinematicTransition(effect, 20, Curve.SMOOTHSTEP)));
        }
        return CinematicScene.builder(shots.getLast().end()).track(new CameraTrack(shots)).build();
    }

    public static CinematicScene partnerSquats() {
        int orbitEnd = 160, cut = 180, duration = 240;
        var aim = Aim.point(new Vec3(0, 1.05, 0), true);
        var orbit = new ArrayList<CameraKey>();
        for (int tick = 0; tick < orbitEnd; tick += 5) {
            double angle = Math.PI / 4 + Math.TAU * tick / orbitEnd;
            orbit.add(key(tick, 5 * Math.cos(angle), 2.35, 5 * Math.sin(angle), 0, 62));
        }
        var start = orbit.getFirst();
        orbit.add(new CameraKey(orbitEnd, start.position(), 0, 0, 0, start.fov()));
        var clip = new Clip(0, duration, PARTNER_SQUAT);
        return CinematicScene.builder(duration)
                .options(new Options(true, true, true))
                .track(new CameraTrack(List.of(
                        new Shot(0, orbitEnd, Space.SCENE, Interpolation.CATMULL_ROM, Easing.LINEAR, aim, orbit),
                        new Shot(orbitEnd, cut, Space.SCENE, Interpolation.LINEAR, Easing.LINEAR, aim, List.of(orbit.getLast())),
                        new Shot(cut, duration, Space.SCENE, Interpolation.LINEAR, Easing.LINEAR, aim,
                                List.of(key(cut, -8, 4.5, -8, 0, 57))))))
                .track(new PoseTrack("left", Space.SCENE, List.of(new PoseKey(0, new Vec3(-1.25, 0, 0), -90, 0))))
                .track(new PoseTrack("right", Space.SCENE, List.of(new PoseKey(0, new Vec3(1.25, 0, 0), 90, 0))))
                .track(new AnimationTrack("left", List.of(clip)))
                .track(new AnimationTrack("right", List.of(clip)))
                .build();
    }

    public static AnimationClip partnerSquat() {
        var clip = AnimationClip.builder(40).loopFrom(0);
        squatPose(clip, 0, 0);
        for (int step = 1; step <= 4; step++) squatPose(clip, step * 4, squatDepth(step));
        squatPose(clip, 22, 1);
        for (int step = 1; step <= 4; step++) squatPose(clip, 22 + step * 4, squatDepth(4 - step));
        squatPose(clip, 40, 0);
        return clip.build();
    }

    private static float squatDepth(int step) {
        float t = step / 4f;
        return t * t * (3 - 2 * t);
    }

    private static void squatPose(AnimationClip.Builder clip, int tick, float depth) {
        float thigh = -80 * depth;
        float shin = 110 * depth;
        double upper = Math.toRadians(thigh);
        double lower = Math.toRadians(thigh + shin);
        // 用原版大腿和小腿的分段长度补偿髋部位移，让脚尽量留在原地。
        float drop = (float) (10 - 6 * Math.cos(upper) - 4 * Math.cos(lower));
        float back = (float) -(6 * Math.sin(upper) + 4 * Math.sin(lower));
        clip.key(ROOT, Y, tick, drop).key(ROOT, Z, tick, back)
                .key(WAIST, PITCH, tick, 21 * depth).key(HEAD, PITCH, tick, -14 * depth)
                .key(LEFT_LEG, PITCH, tick, thigh).key(RIGHT_LEG, PITCH, tick, thigh)
                .key(LEFT_SHIN, PITCH, tick, shin).key(RIGHT_SHIN, PITCH, tick, shin)
                .key(LEFT_FOOT, PITCH, tick, -thigh - shin).key(RIGHT_FOOT, PITCH, tick, -thigh - shin)
                .key(LEFT_ARM, PITCH, tick, -86 * depth).key(RIGHT_ARM, PITCH, tick, -86 * depth);
    }

    private static CameraKey key(int tick, double x, double y, double z, float roll, float fov) {
        return new CameraKey(tick, new Vec3(x, y, z), 0, 0, roll, fov);
    }
}
