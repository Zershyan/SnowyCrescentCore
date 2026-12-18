package io.zershyan.sccore.handler.common;

import io.zershyan.sccore.features.animation.AnimationLibrary;
import io.zershyan.sccore.features.animation.AnimationTimeline;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.api.animation.Playback;
import io.zershyan.sccore.api.animation.events.RegisterAnimationMovementsEvent;
import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.registry.attachment.AnimationLayers;
import io.zershyan.sccore.registry.attachment.MovementFrame;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;

import static io.zershyan.sccore.registry.SCCAttachments.MOVEMENT;
import static io.zershyan.sccore.registry.SCCAttachments.SYNCED;

public final class AnimationMovementHandler {
    private static final double MAX_STEP = 4;
    private static final Map<ResourceManager, Map<ResourceLocation, AnimationClip>> PREPARED = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<MinecraftServer, AnimationMovementHandler> SERVERS = new IdentityHashMap<>();
    private final Map<ServerPlayer, Control> active = new IdentityHashMap<>();
    private final Map<ResourceLocation, AnimationClip> registered;
    private Map<ResourceLocation, AnimationClip> clips;

    private record Facing(float yaw, float pitch) {}

    private static final class Control {
        private final AnimationTimeline timeline;
        private Map<Playback, Facing> origins;
        private long tick;

        Control(AnimationTimeline timeline, Map<Playback, Facing> origins, long tick) {
            this.timeline = timeline;
            this.origins = origins;
            this.tick = tick;
        }

        Facing facing() {
            return origins.get(timeline.playback());
        }
    }

    private AnimationMovementHandler(Map<ResourceLocation, AnimationClip> registered) {
        this.registered = registered;
        clips = registered;
    }

    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener((ServerAboutToStartEvent event) -> {
            var server = event.getServer();
            var handler = new AnimationMovementHandler(gameBus.post(new RegisterAnimationMovementsEvent()).entries());
            SERVERS.put(server, handler);
            handler.reload(server);
        });
        gameBus.addListener((OnDatapackSyncEvent event) -> {
            if (event.getPlayer() != null) return;
            var server = event.getPlayerList().getServer();
            var handler = SERVERS.get(server);
            if (handler != null) handler.reload(server);
        });
        gameBus.addListener((ServerStoppingEvent event) -> SERVERS.remove(event.getServer()));
        gameBus.addListener((EntityLeaveLevelEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) interrupt(player);
        });
        gameBus.addListener(EventPriority.LOWEST, (LivingDeathEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) interrupt(player);
        });
        gameBus.addListener(AnimationMovementHandler::tick);
    }

    public static PreparableReloadListener reloadListener() {
        return new AnimationLibrary(PREPARED::put);
    }

    private static void tick(PlayerTickEvent.Post event) {
        var player = event.getEntity();
        if (player instanceof ServerPlayer server && player.hasData(MOVEMENT)) advance(server);
        var layers = player.getExistingDataOrNull(SCCAttachments.writable(player));
        if (layers == null) return;
        var active = layers.active(player.level().getGameTime());
        if (active != layers) SCCAttachments.replace(player, active);
    }

    private void reload(MinecraftServer server) {
        var resources = PREPARED.remove(server.getResourceManager());
        if (resources == null) return;
        clips = AnimationLibrary.merge(registered, resources);
        for (var player : server.getPlayerList().getPlayers()) {
            var layers = player.getExistingDataOrNull(SYNCED);
            if (layers != null) changed(player, layers);
        }
    }

    public static Map<ResourceLocation, AnimationClip> clips(ServerPlayer player) {
        var handler = SERVERS.get(player.server);
        return handler == null ? Map.of() : handler.clips;
    }

    public static void changed(ServerPlayer player, AnimationLayers layers) {
        var handler = SERVERS.get(player.server);
        if (handler == null) return;
        long now = player.level().getGameTime();
        var next = layers.select(AnimationLayers.EMPTY, now, handler.clips, clip -> !clip.movement().isEmpty());
        var previous = handler.active.get(player);
        if (next == null) {
            if (previous != null) handler.release(player, canMove(player));
        } else if (!canMove(player)) {
            handler.cancel(player, false);
        } else {
            // 保留被高优先级层临时盖住的起始朝向，恢复时不重复叠加已经转过的角度。
            var origins = new IdentityHashMap<Playback, Facing>();
            var facing = new Facing(player.getYRot(), player.getXRot());
            for (var playback : layers.entries().values()) {
                origins.put(playback, previous == null ? facing : previous.origins.getOrDefault(playback, facing));
            }
            boolean continuing = previous != null && previous.timeline.playback() == next.playback();
            if (continuing && previous.timeline.clip() == next.clip()) {
                // 其他层变化不打断正在执行的移动，也不能丢掉新增层的起始朝向。
                previous.origins = origins;
                return;
            }
            var control = new Control(next, origins, continuing ? previous.tick : now);
            handler.active.put(player, control);
            sync(player, control);
        }
    }

    private static boolean canMove(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isPassenger() && !player.isSleeping()
                && !player.isSpectator() && !player.isChangingDimension() && player.getCamera() == player
                && !player.hasDisconnected() && !CinematicServer.locked(player);
    }

    /** 在图层过期前推进，确保 lifetime 恰好等于动画时长时也走完最后一步。 */
    public static void advance(ServerPlayer player) {
        var handler = SERVERS.get(player.server);
        if (handler == null) return;
        var control = handler.active.get(player);
        if (control == null) return;
        if (!canMove(player)) {
            handler.cancel(player, false);
            return;
        }
        long now = player.level().getGameTime();
        if (now <= control.tick) return;
        var delta = control.timeline.displacement(control.tick, now, control.facing().yaw);
        if (!canReach(player, delta)) {
            handler.cancel(player, true);
            return;
        }
        // 移动和落地均可触发回调，先消费本步，避免重入时再次积分。
        control.tick = now;
        var from = player.position();
        if (delta.lengthSqr() > 0) player.move(MoverType.SELF, delta);
        if (handler.active.get(player) != control) return;
        var moved = player.position().subtract(from);
        if (moved.lengthSqr() > 0) {
            if (player.isAddedToLevel()) player.serverLevel().getChunkSource().move(player);
            player.connection.resetPosition();
        }
        checkFall(player, moved);
        if (handler.active.get(player) != control) return;
        if (!canMove(player)) {
            handler.cancel(player, false);
            return;
        }
        player.setKnownMovement(moved);
        sync(player, control);
    }

    private static void checkFall(ServerPlayer player, Vec3 moved) {
        var box = player.getBoundingBox();
        var feet = new AABB(box.minX, box.minY - 1e-6, box.minZ, box.maxX, box.minY, box.maxZ);
        boolean grounded = moved.y <= 0 && (player.level().findSupportingBlock(player, feet).isPresent() || PlayerBody.supported(player));
        player.setOnGroundWithMovement(grounded, moved);
        // 原版着地分支只结算已有坠距。先累计轨道最后一段的实际下降，再触发一次落地。
        if (grounded && moved.y < 0) player.doCheckFallDamage(0, moved.y, 0, false);
        player.doCheckFallDamage(moved.x, grounded ? 0 : moved.y, moved.z, grounded);
        if (moved.y > 0) player.resetFallDistance();
    }

    private static boolean canReach(ServerPlayer player, Vec3 delta) {
        if (delta.lengthSqr() > Mth.square(MAX_STEP + 1e-6)) return false;
        var level = player.serverLevel();
        var box = player.getBoundingBox().expandTowards(delta);
        if (box.minY < level.getMinBuildHeight() || box.maxY > level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(player.position().add(delta))) return false;
        for (int x = Mth.floor(box.minX) >> 4; x <= Mth.floor(box.maxX) >> 4; x++) {
            for (int z = Mth.floor(box.minZ) >> 4; z <= Mth.floor(box.maxZ) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    private static void sync(ServerPlayer player, Control control) {
        var facing = control.facing();
        float yaw = control.timeline.yaw(control.tick, facing.yaw);
        var frame = new MovementFrame(player.position(), yaw, facing.pitch, player.onGround());
        frame.apply(player);
        if (!frame.equals(player.getExistingDataOrNull(MOVEMENT))) player.setData(MOVEMENT, frame);
    }

    public static void interrupt(ServerPlayer player) {
        var handler = SERVERS.get(player.server);
        if (handler != null && handler.active.containsKey(player)) handler.cancel(player, false);
    }

    private void cancel(ServerPlayer player, boolean correctPosition) {
        var layers = player.getExistingDataOrNull(SYNCED);
        if (layers != null) {
            var retained = new HashMap<>(layers.entries());
            retained.values().removeIf(playback -> {
                var clip = clips.get(playback.animation());
                return clip != null && !clip.movement().isEmpty();
            });
            if (retained.isEmpty()) player.removeData(SYNCED);
            else player.setData(SYNCED, new AnimationLayers(retained));
        }
        release(player, correctPosition);
    }

    private void release(ServerPlayer player, boolean correctPosition) {
        if (active.remove(player) == null) return;
        player.removeData(MOVEMENT);
        player.setKnownMovement(Vec3.ZERO);
        if (correctPosition) {
            CinematicServer.internalTeleport(player, () -> player.connection.teleport(
                    player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
        }
    }
}
