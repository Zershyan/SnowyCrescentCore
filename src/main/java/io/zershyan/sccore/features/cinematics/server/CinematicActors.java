package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.npc.CinematicNpcAction;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Pose;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Target;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.ActorAnimation;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.ActorPose;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.Message;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

final class CinematicActors {
    private static final int POSE_INTERVAL = 4;
    static final double MAX_STEP_SQUARED = 16;
    private final Map<UUID, Actor> actors = new LinkedHashMap<>();
    private final Map<String, VirtualTrack> virtual = new LinkedHashMap<>();
    private final CinematicAnchor anchor;
    private final Map<String, Entity> bindings;
    private final boolean restorePose;
    private final CinematicNpcs npcs;

    CinematicActors(CinematicScene scene, CinematicAnchor anchor, Map<String, Entity> bindings,
                     Map<ResourceLocation, CinematicNpcAction> npcActions) {
        this.anchor = anchor;
        this.bindings = Map.copyOf(bindings);
        restorePose = scene.options().restoreActorPose();
        npcs = new CinematicNpcs(anchor, restorePose, npcActions);
        for (Track track : scene.tracks()) {
            if (track instanceof PoseTrack pose) actor(bindings, pose.role()).pose = pose;
            if (track instanceof AnimationTrack animation) actor(bindings, animation.role()).animation = animation;
            if (track instanceof NpcTrack npc) npcs.add((Mob) bindings.get(npc.role()), npc);
            if (track instanceof VirtualTrack actor) virtual.put(actor.role(), actor);
        }
    }

    static Set<String> roles(CinematicScene scene) {
        Set<String> roles = new LinkedHashSet<>();
        for (Track track : scene.tracks()) {
            if (track instanceof PoseTrack pose) roles.add(pose.role());
            if (track instanceof AnimationTrack animation) roles.add(animation.role());
        }
        return roles;
    }

    Set<UUID> ids() {
        return actors.keySet();
    }

    Set<UUID> npcIds() { return npcs.ids(); }

    @Nullable UUID invalidNpc() { return npcs.invalid(); }

    boolean freezes(Mob mob) { return npcs.freezes(mob); }
    boolean validStage() {
        for (Actor actor : actors.values()) {
            PoseTrack track = actor.pose;
            if (track == null) continue;
            Pose first = CinematicSampler.pose(track, track.keys().getFirst().tick(), anchor);
            if (first == null || actor.player.position().distanceToSqr(first.position()) > MAX_STEP_SQUARED) return false;
            for (PoseKey key : track.keys()) {
                Vec3 position = track.space().kind() == SpaceKind.SCENE ? anchor.toWorld(key.position()) : key.position();
                if (!loaded(actor.player.serverLevel(), position)) return false;
            }
        }
        return npcs.validStage();
    }

    boolean advance(double time, double speed, int revision, int now, BiConsumer<ServerPlayer, Message> send) {
        for (Actor actor : actors.values()) {
            if (!move(actor, time, now, send)) return false;
        }
        if (!npcs.advance(time, speed)) return false;
        updateAnimations(time, speed, revision, now, send, false);
        return true;
    }

    void syncAnimations(double time, double speed, int revision, int now, BiConsumer<ServerPlayer, Message> send) {
        updateAnimations(time, speed, revision, now, send, true);
        npcs.sampleActions(time, speed);
    }

    private void updateAnimations(double time, double speed, int revision, int now, BiConsumer<ServerPlayer, Message> send, boolean force) {
        for (Actor actor : actors.values()) {
            AnimationTrack animation = actor.animation;
            Clip clip = animation == null ? null : CinematicSampler.clip(animation, time);
            Clip previous = actor.active;
            actor.active = clip;
            if (previous != null && previous != clip) clearAnimation(actor.player, previous, send);
            if (clip != null && (force || previous != clip || now - actor.lastAnimation >= CinematicPackets.SYNC_INTERVAL)) {
                actor.lastAnimation = now;
                broadcast(actor.player, recipient -> cue(actor.player, clip, time, speed, revision, recipient), send);
            }
        }
    }

    void syncTracking(ServerPlayer observer, UUID target, double time, double speed, int revision, BiConsumer<ServerPlayer, Message> send) {
        Actor actor = actors.get(target);
        if (actor == null) return;
        Clip clip = actor.active;
        if (clip != null && time < clip.end()) send.accept(observer, cue(actor.player, clip, time, speed, revision, observer));
    }

    boolean visible(ServerPlayer viewer, CameraTrack camera, double time) {
        var view = CinematicSampler.view(camera, time, anchor, role -> target(role, time), target(viewer, time));
        return view != null && loaded(viewer.serverLevel(), view.position()) && CinematicSession.sentChunk(viewer, view.position());
    }

    private @Nullable Target target(String role, double time) {
        VirtualTrack virtualActor = virtual.get(role);
        if (virtualActor != null) return CinematicSampler.virtualTarget(virtualActor, time, anchor);
        Entity entity = bindings.get(role);
        return entity == null || entity.isRemoved() || !entity.isAlive() ? null : target(entity, time);
    }

    private @Nullable Target target(Entity entity, double time) {
        if (entity instanceof Mob mob) {
            Target npc = npcs.target(mob, time);
            if (npc != null) return npc;
        }
        Actor actor = actors.get(entity.getUUID());
        Pose pose = actor == null ? null : seekPose(actor, time);
        if (pose != null) return new Target(new CinematicAnchor(pose.position(), pose.yaw()), pose.position().add(0, entity.getEyeHeight(), 0), pose.yaw(), pose.pitch());
        float yaw = entity instanceof LivingEntity living ? living.yBodyRot : entity.getYRot();
        return new Target(new CinematicAnchor(entity.position(), yaw), entity.getEyePosition(), entity.getYHeadRot(), entity.getXRot());
    }

    @Nullable SeekPoses planSeek(double time) {
        Map<UUID, Pose> poses = new LinkedHashMap<>();
        for (Actor actor : actors.values()) {
            Pose pose = seekPose(actor, time);
            if (pose == null) continue;
            ServerPlayer player = actor.player;
            if (!CinematicServer.validPlayer(player, actor.level) || !loaded(actor.level, pose.position())
                    || !actor.level.noCollision(player, player.getBoundingBox().move(pose.position().subtract(player.position())))) return null;
            poses.put(player.getUUID(), pose);
        }
        var npcPoses = npcs.plan(time);
        return npcPoses == null ? null : new SeekPoses(poses, npcPoses);
    }

    void seek(SeekPoses poses) {
        npcs.seek(poses.npcs());
        poses.players().forEach((id, pose) -> {
            Actor actor = actors.get(id);
            remember(actor);
            ServerPlayer player = actor.player;
            Vec3 destination = pose.position();
            CinematicServer.internalTeleport(player, () -> player.connection.teleport(destination.x, destination.y, destination.z, pose.yaw(), pose.pitch()));
            applyRotation(player, pose);
            player.setKnownMovement(Vec3.ZERO);
            player.setDeltaMovement(Vec3.ZERO);
            actor.sentPose = false;
        });
    }

    void syncSeek(SeekPoses poses, int now, BiConsumer<ServerPlayer, Message> send) {
        poses.players().forEach((id, pose) -> sendPose(actors.get(id), pose, now, 0, send));
    }

    private @Nullable Pose seekPose(Actor actor, double time) {
        PoseTrack track = actor.pose;
        if (track == null) return null;
        Pose pose = CinematicSampler.pose(track, time, anchor);
        return pose != null ? pose : actor.original;
    }

    void release(@Nullable UUID invalid, BiConsumer<ServerPlayer, Message> send) {
        npcs.release(invalid);
        for (Actor actor : actors.values()) {
            ServerPlayer player = actor.player;
            Clip clip = actor.active;
            try {
                if (clip != null) clearAnimation(player, clip, send);
            } catch (RuntimeException exception) {
                SCCore.LOGGER.warn("无法清理演员 {} 的过场动作", player.getUUID(), exception);
            }
            try {
                releasePose(actor, invalid);
            } catch (RuntimeException exception) {
                SCCore.LOGGER.warn("无法还原演员 {} 的过场位姿", player.getUUID(), exception);
            }
        }
    }

    private void releasePose(Actor actor, @Nullable UUID invalid) {
        ServerPlayer player = actor.player;
        Pose saved = actor.original;
        if (saved == null || player.getUUID().equals(invalid) || !CinematicServer.validPlayer(player, actor.level)) return;
        Vec3 position = player.position();
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        if (restorePose && loaded(actor.level, saved.position())
                && actor.level.noCollision(player, player.getBoundingBox().move(saved.position().subtract(position)))) {
            position = saved.position();
            yaw = saved.yaw();
            pitch = saved.pitch();
        }
        // 收尾用一次原版位置同步，避免本地插值停在最后一个权威位置之前。
        player.connection.teleport(position.x, position.y, position.z, yaw, pitch);
    }

    private Actor actor(Map<String, Entity> bindings, String role) {
        ServerPlayer player = (ServerPlayer) bindings.get(role);
        return actors.computeIfAbsent(player.getUUID(), id -> new Actor(player));
    }

    private boolean move(Actor actor, double time, int now, BiConsumer<ServerPlayer, Message> send) {
        Pose pose = actor.pose == null ? null : CinematicSampler.pose(actor.pose, time, anchor);
        if (pose == null) return true;
        ServerPlayer player = actor.player;
        Vec3 destination = pose.position();
        Vec3 delta = destination.subtract(player.position());
        if (!loaded(actor.level, destination) || !loaded(actor.level, player.position().lerp(destination, .5))
                || delta.lengthSqr() > MAX_STEP_SQUARED) return false;
        remember(actor);
        if (delta.lengthSqr() > 1.0e-8) player.move(MoverType.SELF, delta);
        if (player.position().distanceToSqr(destination) > .04) return false;
        applyRotation(player, pose);
        player.setDeltaMovement(Vec3.ZERO);
        player.setKnownMovement(delta);
        player.connection.resetPosition();
        if (!actor.sentPose || now - actor.lastPose >= POSE_INTERVAL) sendPose(actor, pose, now, POSE_INTERVAL, send);
        return true;
    }

    private static void remember(Actor actor) {
        ServerPlayer player = actor.player;
        if (actor.original == null) actor.original = new Pose(player.position(), player.getYRot(), player.getXRot());
    }

    private static void applyRotation(LivingEntity entity, Pose pose) {
        entity.setYRot(pose.yaw());
        entity.setXRot(pose.pitch());
        entity.setYHeadRot(pose.yaw());
        entity.setYBodyRot(pose.yaw());
    }

    private static void sendPose(Actor actor, Pose pose, int now, int interpolation, BiConsumer<ServerPlayer, Message> send) {
        actor.sentPose = true;
        actor.lastPose = now;
        ServerPlayer player = actor.player;
        send.accept(player, new ActorPose(new Pose(player.position(), pose.yaw(), pose.pitch()), player.onGround(), interpolation));
    }

    static boolean loaded(ServerLevel level, Vec3 position) {
        if (!CinematicValidation.validPosition(position)) return false;
        BlockPos block = BlockPos.containing(position);
        return !level.isOutsideBuildHeight(block) && level.getWorldBorder().isWithinBounds(block) && level.getChunkSource().getChunkNow(block.getX() >> 4, block.getZ() >> 4) != null;
    }

    private static ActorAnimation cue(ServerPlayer player, Clip clip, double time, double speed, int revision, ServerPlayer recipient) {
        return new ActorAnimation(player.getId(), player.getUUID(), clip.animation(), revision, time - clip.start(), clip.end() - clip.start(),
                speed, recipient.connection.latency());
    }

    private static void clearAnimation(ServerPlayer player, Clip clip, BiConsumer<ServerPlayer, Message> send) {
        var clear = new ActorAnimation(player.getId(), player.getUUID(), clip.animation(), 0, 0, 0, 0, 0);
        broadcast(player, recipient -> clear, send);
    }

    private static void broadcast(ServerPlayer player, Function<ServerPlayer, ActorAnimation> message, BiConsumer<ServerPlayer, Message> send) {
        send.accept(player, message.apply(player));
        for (ServerPlayer tracker : player.serverLevel().getChunkSource().chunkMap.getPlayersWatching(player)) {
            if (tracker != player) send.accept(tracker, message.apply(tracker));
        }
    }

    record SeekPoses(Map<UUID, Pose> players, Map<UUID, CinematicNpcs.Snapshot> npcs) {
    }
    private static final class Actor {
        final ServerPlayer player;
        final ServerLevel level;
        @Nullable PoseTrack pose;
        @Nullable AnimationTrack animation;
        @Nullable Pose original;
        @Nullable Clip active;
        boolean sentPose;
        int lastPose;
        int lastAnimation;

        Actor(ServerPlayer player) {
            this.player = player;
            level = player.serverLevel();
        }
    }
}
