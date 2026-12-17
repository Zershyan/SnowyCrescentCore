package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.CinematicApi;
import io.zershyan.sccore.api.cinematics.events.CinematicLifecycleEvent.EndReason;
import io.zershyan.sccore.api.cinematics.npc.CinematicNpcAction;
import io.zershyan.sccore.api.cinematics.events.CinematicRegistrationEvent;
import io.zershyan.sccore.api.cinematics.events.CinematicRegistrationEvent.EventContext;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.EventTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.NpcTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.TimelineEvent;
import io.zershyan.sccore.features.cinematics.CinematicCodecs;
import io.zershyan.sccore.features.cinematics.CinematicJson;
import io.zershyan.sccore.features.cinematics.CinematicPresentation;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class CinematicServer implements CinematicApi {
    private static final int MAX_SESSIONS = 32;
    private static final Map<MinecraftServer, CinematicServer> SERVERS = new ConcurrentHashMap<>();
    private final MinecraftServer server;
    private final CinematicCatalog catalog;
    private final CinematicEditorServer editor;
    private final Map<ResourceLocation, Consumer<EventContext>> handlers;
    private final Map<ResourceLocation, CinematicNpcAction> npcActions;
    private final Map<UUID, CinematicSession> npcReservations = new HashMap<>();
    private final Set<UUID> internalTeleports = new HashSet<>();
    private final Set<UUID> closing = new HashSet<>();
    private final Map<UUID, CinematicSession> sessions = new LinkedHashMap<>();
    private final Map<UUID, CinematicSession> reserved = new HashMap<>();

    private CinematicServer(MinecraftServer server, CinematicCatalog catalog, Map<ResourceLocation, Consumer<EventContext>> handlers,
                            Map<ResourceLocation, CinematicNpcAction> npcActions) {
        this.server = server;
        this.catalog = catalog;
        this.handlers = handlers;
        this.npcActions = npcActions;
        editor = new CinematicEditorServer(this, server);
    }

    public static PreparableReloadListener reloadListener() {
        return new CinematicCatalog.Listener();
    }

    public static Set<ResourceLocation> sceneIds(MinecraftServer server) {
        var instance = get(server);
        return instance == null ? Set.of() : instance.catalog.ids();
    }

    public static Set<UUID> sessionIds(MinecraftServer server) {
        var instance = get(server);
        return instance == null ? Set.of() : instance.sessionIds();
    }

    public static boolean requestSkip(ServerPlayer player) {
        var instance = get(player.server);
        return instance != null && instance.skip(player);
    }

    public static CinematicApi api(MinecraftServer server) {
        return Optional.<CinematicApi>ofNullable(SERVERS.get(server)).orElse(Unavailable.INSTANCE);
    }

    static @Nullable CinematicServer get(MinecraftServer server) {
        return SERVERS.get(server);
    }

    CinematicEditorServer editor() {
        return editor;
    }

    boolean editorPlayable(CinematicScene scene) {
        for (var track : scene.tracks()) {
            if (track instanceof EventTrack events && events.events().stream().anyMatch(event -> !handlers.containsKey(event.event()))) return false;
            if (track instanceof NpcTrack npc && npc.actions().stream().anyMatch(action -> !action.optional() && !npcActions.containsKey(action.action()))) return false;
        }
        var bindings = new HashMap<String, CinematicPresentation.TargetRef>();
        for (var role : CinematicSampler.bindingRoles(scene)) {
            bindings.put(role, new CinematicPresentation.TargetRef(new UUID(0x40000000L, 0x8000000000000000L), Integer.MAX_VALUE));
        }
        return CinematicJson.write(CinematicPresentation.CODEC, CinematicPresentation.withTargetRefs(scene, bindings)).length
                <= CinematicCodecs.MAX_PRESENTATION_BYTES;
    }
    CinematicCatalog catalog() {
        return catalog;
    }

    @Override
    public PlayResult play(PlayRequest request) {
        requireThread();
        CinematicScene scene = catalog.find(request.sceneId());
        if (scene == null) return reject(Failure.UNKNOWN_SCENE, request.sceneId());
        List<TimelineEvent> events = scene.tracks().stream()
                .filter(EventTrack.class::isInstance).map(EventTrack.class::cast).findFirst().map(EventTrack::events).orElse(List.of());
        for (TimelineEvent event : events) {
            if (!handlers.containsKey(event.event())) return reject(Failure.INVALID_REQUEST, event.event());
        }
        if (request.viewers().isEmpty() || request.viewers().size() > CinematicValidation.MAX_VIEWERS
                || !request.bindings().keySet().equals(CinematicSampler.bindingRoles(scene))
                || !CinematicValidation.validPosition(request.anchor().origin()) || !CinematicValidation.validAngle(request.anchor().yaw())) {
            return reject(Failure.INVALID_REQUEST, request.sceneId());
        }
        if (sessions.size() >= MAX_SESSIONS) return reject(Failure.BUSY, request.sceneId());
        ServerLevel level = server.getLevel(request.dimension());
        if (level == null) return reject(Failure.INVALID_REQUEST, request.dimension().location());
        Set<String> actorRoles = CinematicActors.roles(scene);
        Set<String> npcRoles = new HashSet<>();
        for (var track : scene.tracks()) {
            if (!(track instanceof NpcTrack npc)) continue;
            npcRoles.add(npc.role());
            for (var action : npc.actions()) {
                if (!action.optional() && !npcActions.containsKey(action.action())) return reject(Failure.INVALID_REQUEST, action.action());
            }
        }
        Set<UUID> assignedNpcs = new HashSet<>();
        Map<UUID, ServerPlayer> actorsAssigned = new LinkedHashMap<>();
        Map<String, Entity> targets = new HashMap<>();
        for (var binding : request.bindings().entrySet()) {
            Entity entity = level.getEntity(binding.getValue());
            if (entity == null || !entity.isAlive() || entity.isRemoved()) return reject(Failure.INVALID_PARTICIPANT, binding.getKey());
            if (actorRoles.contains(binding.getKey())) {
                if (!(entity instanceof ServerPlayer player) || !validPlayer(player, level)) return reject(Failure.INVALID_PARTICIPANT, binding.getKey());
                if (actorsAssigned.putIfAbsent(player.getUUID(), player) != null) return reject(Failure.INVALID_REQUEST, binding.getKey());
                if (!CinematicPackets.available(player)) return reject(Failure.MISSING_CHANNEL, player.getScoreboardName());
            }
            if (npcRoles.contains(binding.getKey())) {
                if (!(entity instanceof Mob mob) || !CinematicNpcs.valid(mob, level)) return reject(Failure.INVALID_PARTICIPANT, binding.getKey());
                if (!assignedNpcs.add(mob.getUUID())) return reject(Failure.INVALID_REQUEST, binding.getKey());
                if (npcReservations.containsKey(mob.getUUID())) return reject(Failure.BUSY, binding.getKey());
            }
            targets.put(binding.getKey(), entity);
        }
        Map<UUID, ServerPlayer> viewers = new LinkedHashMap<>();
        for (UUID uuid : request.viewers()) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null || !validPlayer(player, level)) return reject(Failure.INVALID_PARTICIPANT, uuid);
            if (!CinematicPackets.available(player)) return reject(Failure.MISSING_CHANNEL, player.getScoreboardName());
            viewers.put(uuid, player);
        }
        Map<UUID, ServerPlayer> participants = new LinkedHashMap<>(viewers);
        participants.putAll(actorsAssigned);
        for (UUID uuid : participants.keySet()) {
            if (reserved.containsKey(uuid)) return reject(Failure.BUSY, uuid);
        }
        var presentation = CinematicPresentation.of(scene, targets);
        var actors = new CinematicActors(scene, request.anchor(), targets, npcActions);
        var first = CinematicSampler.view(presentation.camera(), 0, request.anchor(), role -> actors.target(role, 0));
        if (first == null || !CinematicActors.loaded(level, first.position()) || !actors.validStage()
                || viewers.values().stream().anyMatch(viewer -> !CinematicSession.sentChunk(viewer, first.position()))) {
            return reject(Failure.OUTSIDE_STAGE, request.sceneId());
        }
        byte[] encoded = CinematicJson.write(CinematicPresentation.CODEC, presentation);
        if (encoded.length > CinematicCodecs.MAX_PRESENTATION_BYTES) return reject(Failure.SCENE_TOO_LARGE, request.sceneId());
        Prepare prepare = new Prepare(level.dimension().location(), request.anchor(), scene.durationTicks(), scene.options().skipMode(), encoded);
        var session = new CinematicSession(request, level, viewers, participants, actors, prepare, presentation.camera(), events, handlers, server.getTickCount());
        sessions.put(session.id, session);
        participants.keySet().forEach(uuid -> reserved.put(uuid, session));
        actors.npcIds().forEach(uuid -> npcReservations.put(uuid, session));
        try {
            session.prepare();
        } catch (RuntimeException exception) {
            finish(session, EndReason.PARTICIPANT_LOST, null);
            SCCore.LOGGER.warn("无法准备过场 {}", request.sceneId(), exception);
            return reject(Failure.UNAVAILABLE, request.sceneId());
        }
        return new Started(session.id);
    }

    @Override
    public boolean stop(UUID sessionId) {
        requireThread();
        CinematicSession session = sessions.get(sessionId);
        if (session == null || session.updating()) return false;
        finish(session, EndReason.STOPPED, null);
        return true;
    }

    @Override
    public Optional<Status> status(UUID sessionId) {
        requireThread();
        return Optional.ofNullable(sessions.get(sessionId)).map(CinematicSession::status);
    }

    @Override
    public Optional<PlaybackStatus> playbackStatus(UUID sessionId) {
        requireThread();
        return Optional.ofNullable(sessions.get(sessionId)).map(CinematicSession::playbackStatus);
    }

    @Override
    public ControlResult control(UUID sessionId, Control command) {
        requireThread();
        java.util.Objects.requireNonNull(command);
        var session = sessions.get(sessionId);
        if (session == null) return closing.contains(sessionId) ? ControlResult.BUSY : ControlResult.NOT_FOUND;
        try {
            ControlResult result = session.control(command, server.getTickCount());
            finishPending(session);
            return result;
        } catch (RuntimeException exception) {
            SCCore.LOGGER.error("过场 {} 的播控失败", session.request.sceneId(), exception);
            if (!finishPending(session)) finish(session, EndReason.ACTOR_BLOCKED, null);
            return ControlResult.OUTSIDE_STAGE;
        }
    }
    Set<UUID> sessionIds() {
        return Set.copyOf(sessions.keySet());
    }

    public static boolean locked(ServerPlayer player) {
        var instance = SERVERS.get(player.server);
        if (instance == null) return false;
        var session = instance.reserved.get(player.getUUID());
        return session != null && session.playing() && session.level == player.serverLevel();
    }

    public static boolean freezesNpc(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) return false;
        var instance = SERVERS.get(level.getServer());
        if (instance == null) return false;
        var session = instance.npcReservations.get(mob.getUUID());
        return session != null && session.playing() && session.level == level && session.actors.freezes(mob);
    }
    public static void internalTeleport(ServerPlayer player, Runnable operation) {
        var instance = SERVERS.get(player.server);
        if (instance == null) {
            operation.run();
            return;
        }
        boolean added = instance.internalTeleports.add(player.getUUID());
        try {
            operation.run();
        } finally {
            if (added) instance.internalTeleports.remove(player.getUUID());
        }
    }

    public static void externalTeleport(ServerPlayer player) {
        onServer(player.server, instance -> {
            if (!instance.internalTeleports.contains(player.getUUID())) instance.depart(player, EndReason.PARTICIPANT_LOST);
        });
    }

    boolean skip(ServerPlayer player) {
        UUID uuid = player.getUUID();
        var session = reserved.get(uuid);
        if (session == null || !session.playing() || session.updating() || session.viewers.get(uuid) != player
                || !validPlayer(player, session.level)) return false;
        return switch (session.skipMode()) {
            case DISABLED -> false;
            case INDIVIDUAL -> {
                if (session.viewers.size() == 1) finish(session, EndReason.SKIPPED, null);
                else removeViewer(session, uuid, EndReason.SKIPPED, session.actors.ids().contains(uuid));
                yield true;
            }
            case MAJORITY, UNANIMOUS -> {
                if (!session.vote(uuid)) yield false;
                if (session.votePassed()) finish(session, EndReason.SKIPPED, null);
                yield true;
            }
        };
    }

    public static void reply(ServerPlayer player, Response packet) {
        onServer(player.server, instance -> {
            var session = instance.reserved.get(player.getUUID());
            if (session == null || !session.id.equals(packet.session()) || session.participants.get(player.getUUID()) != player
                    || !validPlayer(player, session.level)) return;
            switch (packet.reply()) {
                case READY -> session.ready(player.getUUID());
                case UNAVAILABLE -> instance.depart(player, EndReason.VIEW_LOST);
                case SKIP -> instance.skip(player);
            }
        });
    }

    private void tick(int now) {
        for (CinematicSession session : List.copyOf(sessions.values())) {
            for (ServerPlayer viewer : List.copyOf(session.viewers.values())) {
                if (!validPlayer(viewer, session.level)) depart(viewer, EndReason.PARTICIPANT_LOST);
            }
            if (!sessions.containsKey(session.id)) continue;
            UUID invalidNpc = session.actors.invalidNpc();
            if (invalidNpc != null) {
                finish(session, EndReason.PARTICIPANT_LOST, invalidNpc);
                continue;
            }
            var invalidActor = session.actors.ids().stream().filter(id -> !validPlayer(session.participants.get(id), session.level)).findFirst();
            if (invalidActor.isPresent()) {
                finish(session, EndReason.PARTICIPANT_LOST, invalidActor.orElseThrow());
                continue;
            }
            try {
                EndReason reason = session.advance(now);
                if (!finishPending(session) && reason != null) finish(session, reason, null);
            } catch (RuntimeException exception) {
                SCCore.LOGGER.error("过场 {} 执行失败", session.request.sceneId(), exception);
                if (!finishPending(session)) finish(session, EndReason.STOPPED, null);
            }
        }
    }

    private void depart(ServerPlayer player, EndReason reason) {
        UUID uuid = player.getUUID();
        var session = reserved.get(uuid);
        if (session == null) return;
        if (session.updating() || !session.playing() || session.actors.ids().contains(uuid) || session.viewers.size() == 1) {
            finish(session, reason, reason == EndReason.PARTICIPANT_LOST ? uuid : null);
        } else {
            removeViewer(session, uuid, reason, false);
            if (session.votePassed()) finish(session, EndReason.SKIPPED, null);
        }
    }

    private void removeViewer(CinematicSession session, UUID uuid, EndReason reason, boolean keepActor) {
        if (!keepActor) reserved.remove(uuid, session);
        session.removeViewer(uuid, reason, keepActor);
    }

    private boolean finishPending(CinematicSession session) {
        var pending = session.pendingEnd();
        if (pending == null) return false;
        finish(session, pending.reason(), pending.invalid());
        return true;
    }

    private void finish(CinematicSession session, EndReason reason, @Nullable UUID invalid) {
        if (session.updating()) {
            session.deferEnd(reason, invalid);
            return;
        }
        if (!sessions.remove(session.id, session)) return;
        closing.add(session.id);
        reserved.values().removeIf(value -> value == session);
        session.actors.npcIds().forEach(id -> npcReservations.remove(id, session));
        try {
            session.close(reason, invalid);
        } catch (RuntimeException exception) {
            SCCore.LOGGER.warn("清理过场 {} 时发生错误", session.id, exception);
        } finally {
            closing.remove(session.id);
        }
    }

    static boolean validPlayer(@Nullable ServerPlayer player, ServerLevel level) {
        return player != null && player.serverLevel() == level && player.isAlive() && !player.isRemoved() && !player.hasDisconnected()
                && !player.isChangingDimension() && !player.isPassenger() && !player.isSleeping() && player.getCamera() == player
                && level.getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private void requireThread() {
        if (!server.isSameThread()) throw new IllegalStateException("过场 API 仅允许在服务端游戏线程调用");
    }

    private static Rejected reject(Failure failure, Object detail) {
        return new Rejected(failure, detail.toString());
    }

    private static void onServer(MinecraftServer server, Consumer<CinematicServer> action) {
        if (!server.isSameThread()) return;
        var instance = SERVERS.get(server);
        if (instance != null) action.accept(instance);
    }

    public static void start(MinecraftServer server, CinematicRegistrationEvent registry) {
        var catalog = new CinematicCatalog(registry.definitions());
        catalog.publish(server.getResourceManager());
        SERVERS.put(server, new CinematicServer(server, catalog, registry.handlers(), registry.npcActions()));
    }

    public static void reload(MinecraftServer server) {
        onServer(server, instance -> instance.catalog.publish(server.getResourceManager()));
    }

    public static void tick(MinecraftServer server) {
        onServer(server, instance -> {
            instance.editor.tick(server.getTickCount());
            instance.tick(server.getTickCount());
        });
    }

    public static void stop(MinecraftServer server) {
        var instance = SERVERS.remove(server);
        if (instance != null) {
            instance.editor.close();
            new ArrayList<>(instance.sessions.values()).forEach(session -> instance.finish(session, EndReason.STOPPED, null));
        }
    }

    public static void participantLost(ServerPlayer player) {
        onServer(player.server, instance -> {
            instance.editor.leave(player);
            if (!instance.internalTeleports.contains(player.getUUID())) instance.depart(player, EndReason.PARTICIPANT_LOST);
        });
    }

    public static void removeNpc(Mob mob, ServerLevel level) {
        onServer(level.getServer(), instance -> {
            var session = instance.npcReservations.get(mob.getUUID());
            if (session != null && session.level == level) instance.finish(session, EndReason.PARTICIPANT_LOST, mob.getUUID());
        });
    }

    public static void track(ServerPlayer observer, ServerPlayer actor) {
        onServer(observer.server, instance -> observer.server.execute(() -> {
            var session = instance.reserved.get(actor.getUUID());
            if (session != null && session.playing() && observer.serverLevel() == session.level) {
                session.syncTracking(observer, actor.getUUID());
            }
        }));
    }

    private enum Unavailable implements CinematicApi {
        INSTANCE;

        @Override
        public PlayResult play(PlayRequest request) {
            return reject(Failure.UNAVAILABLE, request.sceneId());
        }

        @Override
        public boolean stop(UUID sessionId) {
            return false;
        }

        @Override
        public Optional<Status> status(UUID sessionId) {
            return Optional.empty();
        }
    }
}
