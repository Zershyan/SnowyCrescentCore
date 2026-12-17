package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.CinematicApi.*;
import io.zershyan.sccore.api.cinematics.events.CinematicLifecycleEvent;
import io.zershyan.sccore.api.cinematics.events.CinematicLifecycleEvent.EndReason;
import io.zershyan.sccore.api.cinematics.events.CinematicRegistrationEvent.EventContext;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

final class CinematicSession {
    final UUID id = UUID.randomUUID();
    final PlayRequest request;
    final ServerLevel level;
    final Map<UUID, ServerPlayer> viewers;
    final Map<UUID, ServerPlayer> participants;
    final CinematicActors actors;
    private final CinematicSchedule schedule;
    private final CinematicTimeline timeline;
    private final CinematicVotes votes;
    private final Prepare prepare;
    private final CameraTrack camera;
    private final Map<ResourceLocation, Consumer<EventContext>> handlers;
    private final CinematicLifecycleEvent.Session lifecycle;
    private int sequence;
    private int lastClock;
    private boolean updating;
    private @Nullable Completion pendingEnd;

    CinematicSession(PlayRequest request, ServerLevel level, Map<UUID, ServerPlayer> viewers,
                     Map<UUID, ServerPlayer> participants, CinematicActors actors, Prepare prepare, CameraTrack camera,
                     List<TimelineEvent> events, Map<ResourceLocation, Consumer<EventContext>> handlers, int now) {
        this.request = request;
        this.level = level;
        this.viewers = new LinkedHashMap<>(viewers);
        this.participants = new LinkedHashMap<>(participants);
        this.actors = actors;
        this.prepare = prepare;
        this.camera = camera;
        this.handlers = handlers;
        schedule = new CinematicSchedule(participants.keySet(), now);
        timeline = new CinematicTimeline(prepare.duration(), events);
        votes = new CinematicVotes(prepare.skipMode());
        lifecycle = new CinematicLifecycleEvent.Session(id, request.sceneId(), level, request.anchor());
    }

    void prepare() {
        Prepare withoutCamera = new Prepare(prepare.dimension(), prepare.anchor(), prepare.duration(), SkipMode.DISABLED, new byte[0]);
        participants.forEach((uuid, player) -> send(player, viewers.containsKey(uuid) ? prepare : withoutCamera));
    }

    void ready(UUID player) {
        schedule.ready(player);
    }

    boolean playing() {
        return schedule.phase() == Phase.PLAYING;
    }

    boolean updating() {
        return updating;
    }

    void deferEnd(EndReason reason, @Nullable UUID invalid) {
        if (pendingEnd == null || invalid != null && pendingEnd.invalid() == null) pendingEnd = new Completion(reason, invalid);
    }

    @Nullable Completion pendingEnd() {
        return pendingEnd;
    }

    Status status() {
        return new Status(request.sceneId(), schedule.phase(), (int) timeline.position(), viewers.size());
    }

    PlaybackStatus playbackStatus() {
        return new PlaybackStatus(status(), timeline.position(), timeline.rate(), timeline.paused());
    }

    @Nullable EndReason advance(int now) {
        updating = true;
        try {
            if (schedule.phase() == Phase.PREPARING) {
                if (schedule.expired(now)) return EndReason.TIMEOUT;
                int latency = participants.values().stream().mapToInt(player -> player.connection.latency()).max().orElse(0);
                if (!schedule.schedule(now, latency)) return null;
                sendClock(now);
            }
            if (schedule.phase() == Phase.SCHEDULED) {
                if (!schedule.start(now)) return null;
                start(now);
            }
            if (pendingEnd != null) return null;
            timeline.advance(now);
            if (!actors.advance(timeline.position(), speed(), timeline.revision(), now, this::send)) return EndReason.ACTOR_BLOCKED;
            if (pendingEnd != null) return null;
            timeline.fire(this::fire);
            if (timeline.position() >= prepare.duration()) return EndReason.COMPLETE;
            if (now - lastClock >= CinematicPackets.SYNC_INTERVAL) sendClock(now);
            return null;
        } finally {
            updating = false;
        }
    }

    private void start(int now) {
        timeline.start(now);
        for (ServerPlayer player : participants.values()) {
            player.stopUsingItem();
            player.setSprinting(false);
            player.setPlayerInput(0, 0, false, false);
            if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        }
        publish(new CinematicLifecycleEvent.Started(lifecycle));
        sendVotes();
    }

    ControlResult control(Control command, int now) {
        if (updating) return ControlResult.BUSY;
        if (!playing()) return ControlResult.WRONG_PHASE;
        updating = true;
        try {
            switch (command) {
                case Pause ignored -> timeline.pause(true);
                case Resume ignored -> timeline.pause(false);
                case Rate rate -> {
                    if (!CinematicPackets.validRate(rate.value())) return ControlResult.OUT_OF_RANGE;
                    timeline.rate(rate.value());
                }
                case Seek seek -> {
                    double target = seek.tick();
                    if (!(target >= 0 && target < prepare.duration())) return ControlResult.OUT_OF_RANGE;
                    if (!seek(target, now)) return ControlResult.OUTSIDE_STAGE;
                }
            }
            if (!(command instanceof Seek)) sendClock(now);
            actors.syncAnimations(timeline.position(), speed(), timeline.revision(), now, this::send);
            return ControlResult.APPLIED;
        } finally {
            updating = false;
        }
    }

    private boolean seek(double target, int now) {
        var view = CinematicSampler.view(camera, target, request.anchor(), role -> actors.target(role, target));
        if (view == null || !CinematicActors.loaded(level, view.position())
                || viewers.values().stream().anyMatch(viewer -> !sentChunk(viewer, view.position()))) return false;
        var poses = actors.planSeek(target);
        if (poses == null) return false;
        timeline.seek(target, now);
        actors.seek(poses);
        sendClock(now);
        actors.syncSeek(poses, now, this::send);
        return true;
    }

    SkipMode skipMode() {
        return prepare.skipMode();
    }

    boolean vote(UUID viewer) {
        if (!votes.cast(viewer, viewers.keySet())) return false;
        sendVotes();
        return true;
    }

    boolean votePassed() {
        return votes.passed(viewers.size());
    }

    void removeViewer(UUID uuid, EndReason reason, boolean keepActor) {
        ServerPlayer viewer = viewers.remove(uuid);
        if (viewer == null) return;
        votes.remove(uuid);
        if (keepActor) send(viewer, new LeaveAudience());
        else {
            participants.remove(uuid);
            send(viewer, new End(reason));
        }
        sendVotes();
    }

    void syncTracking(ServerPlayer observer, UUID actor) {
        actors.syncTracking(observer, actor, timeline.position(), speed(), timeline.revision(), this::send);
    }

    void close(EndReason reason, @Nullable UUID invalid) {
        try {
            actors.release(invalid, this::send);
        } finally {
            participants.values().forEach(player -> send(player, new End(reason)));
            publish(new CinematicLifecycleEvent.Ended(lifecycle, reason));
        }
    }

    private void fire(TimelineEvent marker) {
        if (pendingEnd != null) return;
        var handler = handlers.get(marker.event());
        if (handler == null) return;
        try {
            handler.accept(new EventContext(lifecycle, marker.event(), marker.tick()));
        } catch (RuntimeException exception) {
            SCCore.LOGGER.warn("过场 {} 的时间轴事件 {} 执行失败", request.sceneId(), marker.event(), exception);
        }
    }

    private void publish(CinematicLifecycleEvent event) {
        try {
            NeoForge.EVENT_BUS.post(event);
        } catch (RuntimeException exception) {
            SCCore.LOGGER.warn("过场 {} 的生命周期通知失败", request.sceneId(), exception);
        }
    }

    private double speed() {
        return timeline.paused() ? 0 : timeline.rate();
    }

    private void send(ServerPlayer player, Message message) {
        if (player.hasDisconnected() || !CinematicPackets.available(player)) return;
        try {
            PacketDistributor.sendToPlayer(player, new ToClient(id, ++sequence, message));
        } catch (RuntimeException exception) {
            if (message instanceof Prepare) throw exception;
            SCCore.LOGGER.debug("无法向 {} 发送过场 {} 的状态", player.getUUID(), id, exception);
        }
    }

    private void sendClock(int now) {
        lastClock = now;
        double position = playing() ? timeline.position() : now - schedule.startTick();
        participants.values().forEach(player -> send(player, new Clock(timeline.revision(), timeline.seekEpoch(), position, timeline.rate(), timeline.paused(), player.connection.latency())));
    }

    private void sendVotes() {
        int required = votes.required(viewers.size());
        if (required > 0) viewers.values().forEach(viewer -> send(viewer, new VoteState(votes.count(), required)));
    }

    static boolean sentChunk(ServerPlayer viewer, Vec3 position) {
        ChunkPos chunk = new ChunkPos(BlockPos.containing(position));
        return viewer.getChunkTrackingView().isInViewDistance(chunk.x, chunk.z)
                && !viewer.connection.chunkSender.isPending(chunk.toLong());
    }

    record Completion(EndReason reason, @Nullable UUID invalid) {
    }
}
