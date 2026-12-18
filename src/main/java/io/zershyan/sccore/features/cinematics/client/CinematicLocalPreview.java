package io.zershyan.sccore.features.cinematics.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.AnimationTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.Clip;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.NpcTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.PoseTrack;
import io.zershyan.sccore.features.cinematics.CinematicPresentation;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicSampler.CameraFrame;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Target;
import io.zershyan.sccore.features.cinematics.client.CinematicVirtualActors.Frame;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class CinematicLocalPreview {
    final UUID id = UUID.randomUUID();
    final LocalPlayer player;
    final ClientLevel level;
    final CinematicPresentation presentation;
    final CinematicVirtualActors actors;
    final Set<String> reportedVisuals = new HashSet<>();
    private final CinematicPreviewStage stage;
    private final CinematicEffects effects;
    private int position;
    private boolean playing;

    CinematicLocalPreview(CinematicScene scene, CinematicPreviewStage stage, LocalPlayer player, ClientLevel level, int tick, boolean play) {
        this.stage = stage.forRoles(CinematicSampler.bindingRoles(scene));
        this.player = player;
        this.level = level;
        presentation = CinematicPresentation.withTargetRefs(scene, Map.of());
        actors = new CinematicVirtualActors(stage.anchor(), presentation.virtualActors());
        effects = new CinematicEffects(id, level, stage.anchor(), presentation.visuals());
        prepareActors(scene);
        position = tick;
        playing = play && tick < duration();
        if (!playing || tick != 0) effects.seek(tick);
    }

    private void prepareActors(CinematicScene scene) {
        Map<String, PoseTrack> poses = new HashMap<>();
        Map<String, List<Clip>> animations = new HashMap<>();
        for (var track : scene.tracks()) {
            switch (track) {
                case PoseTrack pose -> poses.put(pose.role(), pose);
                case AnimationTrack animation -> animations.put(animation.role(), animation.clips());
                case NpcTrack npc -> addNpc(npc);
                default -> { }
            }
        }
        Set<String> players = new HashSet<>(poses.keySet());
        players.addAll(animations.keySet());
        for (String role : players) {
            var pose = poses.get(role);
            actors.add(role, time -> {
                var sample = pose == null ? null : CinematicSampler.pose(pose, time, stage.anchor());
                return Frame.standing(sample == null ? standing(role) : sample);
            }, (world, viewer) -> {
                var bound = stage.entity(world, role);
                return CinematicVirtualActors.player(world, bound instanceof AbstractClientPlayer actor ? actor.getSkin() : viewer.getSkin());
            }, EntityType.PLAYER, animations.getOrDefault(role, List.of()));
        }
    }

    private void addNpc(NpcTrack track) {
        var bound = stage.entity(level, track.role());
        var model = bound instanceof Mob ? bound.getType() : EntityType.VILLAGER;
        actors.add(track.role(), time -> {
            var sample = CinematicSampler.npc(track, time, stage.anchor());
            if (sample == null) return Frame.standing(standing(track.role()));
            return new Frame(sample.pose(), sample.headYaw(), switch (sample.stance()) {
                case STANDING -> Pose.STANDING;
                case CROUCHING -> Pose.CROUCHING;
                case SWIMMING -> Pose.SWIMMING;
            });
        }, (world, viewer) -> model.create(world), model, List.of());
    }

    private CinematicSampler.Pose standing(String role) {
        Target target = stage.target(level, role, 1);
        var anchor = target == null ? stage.anchor() : target.anchor();
        return new CinematicSampler.Pose(anchor.origin(), anchor.yaw(), 0);
    }

    @Nullable CameraFrame frame(float partial) {
        return frameAt(time(partial), partial);
    }

    @Nullable CameraFrame frameAt(double time, float partial) {
        boolean[] missing = {false};
        var view = CinematicSampler.frame(presentation.camera(), time, stage.anchor(), role -> {
            var target = actors.target(role, time);
            if (target == null) target = stage.target(level, role, partial);
            if (target == null || !CinematicController.loaded(level, target.anchor().origin())) {
                missing[0] = true;
                return null;
            }
            return target;
        }, CinematicPreviewStage.target(player, partial));
        return !missing[0] && view != null && CinematicController.loaded(level, view.sample().position()) ? view : null;
    }

    boolean ready() { return stage.valid(level) && frame(0) != null; }
    int duration() { return presentation.duration(); }
    int position() { return position; }
    boolean playing() { return playing; }
    double time(float partial) { return Math.min(duration(), position + (playing ? partial : 0)); }

    boolean advance() {
        if (playing) position++;
        if (!ready()) return false;
        if (playing) {
            effects.advance(position);
            if (position >= duration()) playing = false;
        }
        return true;
    }

    void toggle() {
        if (playing) effects.stop();
        else if (position >= duration()) seek(0);
        playing = !playing;
    }

    void seek(int tick) {
        CinematicController.INSTANCE.resetView();
        position = Math.clamp(tick, 0, duration());
        playing = false;
        effects.seek(position);
    }

    void close() {
        effects.stop();
        actors.close();
        SCCore.LOGGER.debug("过场编辑器已释放私有预览 {}", id);
    }
}
