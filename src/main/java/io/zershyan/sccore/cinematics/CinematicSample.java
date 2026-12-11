package io.zershyan.sccore.cinematics;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.CinematicScene;
import io.zershyan.sccore.api.cinematics.CinematicScene.*;
import io.zershyan.sccore.api.cinematics.CinematicVisualTrack;
import io.zershyan.sccore.api.cinematics.CinematicVisualTrack.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class CinematicSample {
    public static final String ID = "example_hall";
    public static final String P1_ID = "example_stage";

    private CinematicSample() {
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
    private static CameraKey key(int tick, double x, double y, double z, float roll, float fov) {
        return new CameraKey(tick, new Vec3(x, y, z), 0, 0, roll, fov);
    }
}
