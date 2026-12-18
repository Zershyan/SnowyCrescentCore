package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.npc.CinematicNpcAction;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicSampler.NpcPose;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Target;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class CinematicNpcs {
    private final Map<UUID, Actor> actors = new LinkedHashMap<>();
    private final CinematicAnchor anchor;
    private final boolean restorePose;
    private final Map<ResourceLocation, CinematicNpcAction> actions;

    CinematicNpcs(CinematicAnchor anchor, boolean restorePose, Map<ResourceLocation, CinematicNpcAction> actions) {
        this.anchor = anchor;
        this.restorePose = restorePose;
        this.actions = actions;
    }

    void add(Mob mob, NpcTrack track) {
        actors.put(mob.getUUID(), new Actor(mob, (ServerLevel) mob.level(), track));
    }

    Set<UUID> ids() {
        return actors.keySet();
    }

    boolean freezes(Mob mob) {
        Actor actor = actors.get(mob.getUUID());
        return actor != null && actor.mob == mob && actor.track.freezeAi();
    }

    boolean validStage() {
        for (Actor actor : actors.values()) {
            NpcTrack track = actor.track;
            var first = CinematicSampler.npc(track, track.keys().getFirst().tick(), anchor);
            if (first == null || actor.mob.position().distanceToSqr(first.pose().position()) > CinematicActors.MAX_STEP_SQUARED) return false;
            for (NpcKey key : track.keys()) {
                Vec3 position = track.space().kind() == SpaceKind.SCENE ? anchor.toWorld(key.position()) : key.position();
                if (!CinematicActors.loaded(actor.level, position)) return false;
            }
        }
        return true;
    }

    static boolean valid(Mob mob, ServerLevel level) {
        return mob.level() == level && mob.isAlive() && !mob.isRemoved() && !mob.isPassenger() && !mob.isVehicle()
                && level.getEntity(mob.getUUID()) == mob && CinematicActors.loaded(level, mob.position());
    }

    @Nullable UUID invalid() {
        for (Actor actor : actors.values()) if (!valid(actor.mob, actor.level)) return actor.mob.getUUID();
        return null;
    }

    @Nullable Target target(Mob mob, double time) {
        Actor actor = actors.get(mob.getUUID());
        if (actor == null) return null;
        Snapshot pose = poseAt(actor, time);
        if (pose == null) return null;
        return new Target(new CinematicAnchor(pose.position(), pose.bodyYaw()), pose.position().add(0, mob.getEyeHeight(pose.stance()), 0), pose.headYaw(), pose.pitch());
    }

    @Nullable Map<UUID, Snapshot> plan(double time) {
        Map<UUID, Snapshot> result = new LinkedHashMap<>();
        for (Actor actor : actors.values()) {
            Snapshot pose = poseAt(actor, time);
            if (pose == null) continue;
            if (!valid(actor.mob, actor.level) || !safe(actor, pose)) return null;
            result.put(actor.mob.getUUID(), pose);
        }
        return result;
    }

    void seek(Map<UUID, Snapshot> poses) {
        poses.forEach((id, pose) -> {
            Actor actor = actors.get(id);
            actor.remember();
            actor.mob.setPos(pose.position());
            apply(actor.mob, pose);
        });
    }

    boolean advance(double time, double rate) {
        for (Actor actor : actors.values()) {
            NpcPose sampled = CinematicSampler.npc(actor.track, time, anchor);
            if (sampled != null) {
                var pose = Snapshot.of(sampled);
                Vec3 delta = pose.position().subtract(actor.mob.position());
                if (delta.lengthSqr() > CinematicActors.MAX_STEP_SQUARED || !safe(actor, pose)) return false;
                actor.remember();
                if (delta.lengthSqr() > 1.0e-8) actor.mob.move(MoverType.SELF, delta);
                if (actor.mob.position().distanceToSqr(pose.position()) > .04) return false;
                apply(actor.mob, pose);
            }
        }
        sampleActions(time, rate);
        return true;
    }

    void sampleActions(double time, double rate) {
        for (Actor actor : actors.values()) {
            NpcAction cue = CinematicSampler.npcAction(actor.track, time);
            if (actor.cue != cue) {
                stopAction(actor);
                actor.cue = cue;
                var action = cue == null ? null : actions.get(cue.action());
                if (action != null) actor.playback = action.start(actor.mob);
            }
            var playback = actor.playback;
            if (playback != null && cue != null) playback.sample(time - cue.start(), rate);
        }
    }

    void release(@Nullable UUID invalid) {
        for (Actor actor : actors.values()) {
            try {
                stopAction(actor);
            } catch (RuntimeException exception) {
                SCCore.LOGGER.warn("无法清理 NPC {} 的过场动作", actor.mob.getUUID(), exception);
            }
            try {
                Snapshot pose = actor.original;
                if (pose != null && !actor.mob.getUUID().equals(invalid) && valid(actor.mob, actor.level)) {
                    if (restorePose && safe(actor, pose)) actor.mob.setPos(pose.position());
                    if (restorePose) apply(actor.mob, pose);
                    else actor.mob.setPose(pose.stance());
                }
            } catch (RuntimeException exception) {
                SCCore.LOGGER.warn("无法还原 NPC {} 的过场状态", actor.mob.getUUID(), exception);
            }
        }
    }

    private static boolean safe(Actor actor, Snapshot pose) {
        return CinematicActors.loaded(actor.level, pose.position())
                && actor.level.noCollision(actor.mob, actor.mob.getDimensions(pose.stance()).makeBoundingBox(pose.position()));
    }

    private @Nullable Snapshot poseAt(Actor actor, double time) {
        NpcPose sampled = CinematicSampler.npc(actor.track, time, anchor);
        return sampled != null ? Snapshot.of(sampled) : actor.original;
    }

    private static void stopAction(Actor actor) {
        var playback = actor.playback;
        actor.playback = null;
        actor.cue = null;
        if (playback != null) playback.stop();
    }

    private static void apply(Mob mob, Snapshot pose) {
        mob.setYRot(pose.yaw());
        mob.setYBodyRot(pose.bodyYaw());
        mob.setYHeadRot(pose.headYaw());
        mob.setXRot(pose.pitch());
        mob.setPose(pose.stance());
        mob.setDeltaMovement(Vec3.ZERO);
    }

    record Snapshot(Vec3 position, float yaw, float bodyYaw, float headYaw, float pitch, Pose stance) {
        static Snapshot of(NpcPose sampled) {
            var pose = sampled.pose();
            var stance = switch (sampled.stance()) {
                case STANDING -> Pose.STANDING;
                case CROUCHING -> Pose.CROUCHING;
                case SWIMMING -> Pose.SWIMMING;
            };
            return new Snapshot(pose.position(), pose.yaw(), pose.yaw(), sampled.headYaw(), pose.pitch(), stance);
        }
    }

    private static final class Actor {
        final Mob mob;
        final ServerLevel level;
        final NpcTrack track;
        @Nullable Snapshot original;
        @Nullable NpcAction cue;
        @Nullable CinematicNpcAction.Playback playback;

        Actor(Mob mob, ServerLevel level, NpcTrack track) {
            this.mob = mob;
            this.level = level;
            this.track = track;
        }

        void remember() {
            if (original == null) original = new Snapshot(mob.position(), mob.getYRot(), mob.yBodyRot, mob.getYHeadRot(), mob.getXRot(), mob.getPose());
        }
    }
}
