package io.zershyan.sccore.compat.animation;

import dev.kosmx.playerAnim.api.layered.AnimationStack;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationRegistry;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.CinematicAnimationEvent;
import io.zershyan.sccore.api.cinematics.CinematicAnimationEvent.Cue;
import io.zershyan.sccore.api.cinematics.CinematicVirtualAnimationEvent;
import io.zershyan.sccore.compat.animation.core.ClientAnimationRegistry;
import io.zershyan.sccore.util.mixin.playeranimator.IMixinKeyframeAnimationPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.DoubleUnaryOperator;

public final class CinematicAnimationClient {
    private static final int LAYER_PRIORITY = 1_000;
    private static final int LOAD_GRACE = 20;
    private static final int SYNC_TIMEOUT = 90;
    private static final int MAX_CUES = 128;
    private static final Map<UUID, ActiveCue> CUES = new HashMap<>();
    private static int tick;

    private CinematicAnimationClient() {
    }

    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener(CinematicAnimationClient::receive);
        gameBus.addListener(CinematicAnimationClient::virtual);
        gameBus.addListener(CinematicAnimationClient::advance);
        gameBus.addListener(CinematicAnimationClient::disconnect);
        gameBus.addListener(CinematicAnimationClient::respawn);
    }

    private static void receive(CinematicAnimationEvent event) {
        Cue motion = event.cue();
        if (!(motion.position() >= 0 && motion.position() <= motion.duration()) || motion.duration() > 12_000) return;
        ActiveCue previous = CUES.get(motion.actor());
        if (motion.duration() == 0) {
            if (previous != null && previous.matches(motion)) {
                CUES.remove(motion.actor());
                previous.remove();
            }
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || previous == null && CUES.size() >= MAX_CUES) return;
        if (previous != null) {
            if (previous.level == level && previous.matches(motion) && previous.motion.entityId() == motion.entityId()) {
                if (motion.revision() >= previous.motion.revision()) previous.sync(motion);
                return;
            }
            previous.remove();
        }
        var cue = new ActiveCue(level, motion);
        CUES.put(motion.actor(), cue);
        cue.apply();
    }

    private static void virtual(CinematicVirtualAnimationEvent event) {
        var clip = event.clip();
        KeyframeAnimation data = animation(clip.animation());
        if (data == null) return;
        var stack = PlayerAnimationAccess.getPlayerAnimLayer(event.actor());
        var layer = new SampledLayer(data, event.time(), clip.end() - clip.start());
        stack.addAnimLayer(LAYER_PRIORITY, layer);
        event.onClose(() -> {
            layer.stop();
            stack.removeLayer(layer);
        });
    }
    private static void advance(ClientTickEvent.Post event) {
        tick++;
        ClientLevel level = Minecraft.getInstance().level;
        CUES.values().removeIf(cue -> {
            if (cue.level != level || tick - cue.received >= SYNC_TIMEOUT
                    || cue.layer == null && tick - cue.created >= LOAD_GRACE || cue.detached()) {
                cue.remove();
                return true;
            }
            if (cue.layer == null) cue.apply();
            return false;
        });
    }

    private static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        tick = 0;
    }

    private static void respawn(ClientPlayerNetworkEvent.Clone event) {
        clear();
    }

    private static void clear() {
        CUES.values().forEach(ActiveCue::remove);
        CUES.clear();
    }

    private static @Nullable KeyframeAnimation animation(ResourceLocation id) {
        var registered = ClientAnimationRegistry.getKeyframeAnimation(id);
        if (registered != null) return registered;
        return PlayerAnimationRegistry.getAnimation(id) instanceof KeyframeAnimation raw ? raw : null;
    }

    private static final class ActiveCue {
        final ClientLevel level;
        final int created = tick;
        Cue motion;
        int received;
        @Nullable AbstractClientPlayer actor;
        @Nullable SampledLayer layer;
        @Nullable AnimationStack stack;

        ActiveCue(ClientLevel level, Cue motion) {
            this.level = level;
            this.motion = motion;
            received = tick;
        }

        void sync(Cue update) {
            motion = update;
            received = tick;
        }

        boolean matches(Cue cue) {
            return motion.session().equals(cue.session()) && motion.animation().equals(cue.animation());
        }

        double time(double partial) {
            return motion.position() + (tick - received + partial + Math.clamp(motion.latencyMillis() / 100.0, 0, 6)) * motion.rate();
        }

        void apply() {
            if (!(level.getEntity(motion.entityId()) instanceof AbstractClientPlayer player) || !player.getUUID().equals(motion.actor())) return;
            KeyframeAnimation data = animation(motion.animation());
            if (data == null) return;
            var animation = new SampledLayer(data, this::time, motion.duration());
            try {
                var animationStack = PlayerAnimationAccess.getPlayerAnimLayer(player);
                animationStack.addAnimLayer(LAYER_PRIORITY, animation);
                actor = player;
                layer = animation;
                stack = animationStack;
                SCCore.LOGGER.debug("过场 {} 为演员 {} 应用了动作 {}", motion.session(), motion.actor(), motion.animation());
            } catch (IllegalArgumentException exception) {
                SCCore.LOGGER.debug("无法为 {} 安装过场骨骼层", motion.actor(), exception);
            }
        }

        boolean detached() {
            AbstractClientPlayer player = actor;
            return player != null && (player.isRemoved() || !player.isAlive() || level.getEntity(motion.entityId()) != player);
        }

        void remove() {
            SampledLayer animation = layer;
            AnimationStack originalStack = stack;
            if (animation != null) {
                animation.stop();
                if (originalStack != null) originalStack.removeLayer(animation);
            }
            actor = null;
            layer = null;
            stack = null;
        }
    }

    private static final class SampledLayer extends KeyframeAnimationPlayer {
        private final KeyframeAnimation animation;
        private final DoubleUnaryOperator time;
        private final int duration;

        SampledLayer(KeyframeAnimation animation, DoubleUnaryOperator time, int duration) {
            super(animation, 0);
            this.animation = animation;
            this.time = time;
            this.duration = duration;
        }

        @Override
        public void tick() {
            setupAnim(0);
        }

        @Override
        public boolean isActive() {
            double position = time.applyAsDouble(0);
            return super.isActive() && position < duration && (isInfinite() || position < getStopTick());
        }

        @Override
        public void setupAnim(float partialTick) {
            var state = IMixinKeyframeAnimationPlayer.of(this);
            if (state == null) return;
            double position = Math.clamp(time.applyAsDouble(partialTick), 0, duration);
            int whole = (int) position;
            boolean looped = animation.isInfinite && whole > animation.endTick;
            int length = animation.endTick - animation.returnToTick + 1;
            state.sccore$setCurrentTick(looped && length > 0 ? animation.returnToTick + (whole - animation.returnToTick) % length : whole);
            state.sccore$setLoopStarted(looped);
            super.setupAnim((float) (position - whole));
        }
    }
}
