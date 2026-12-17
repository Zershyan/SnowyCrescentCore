package io.zershyan.sccore.handler.client;

import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.features.animation.client.AnimationClient;
import io.zershyan.sccore.api.cinematics.events.CinematicAnimationEvent;
import io.zershyan.sccore.api.cinematics.events.CinematicAnimationEvent.Cue;
import io.zershyan.sccore.api.cinematics.events.CinematicVirtualAnimationEvent;
import io.zershyan.sccore.features.cinematics.CinematicClock;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

public final class CinematicMotionHandler {
    private record Active(ClientLevel level, Cue cue, CinematicClock clock, long received) {}

    private static final Map<UUID, Active> ACTORS = new HashMap<>();
    private static final Map<AbstractClientPlayer, CinematicVirtualAnimationEvent> PUPPETS = new IdentityHashMap<>();
    private static long tick;

    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener(CinematicMotionHandler::receive);
        gameBus.addListener(CinematicMotionHandler::virtual);
        gameBus.addListener(CinematicMotionHandler::advance);
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> clear());
        gameBus.addListener((ClientPlayerNetworkEvent.Clone event) -> clear());
    }

    private static void clear() {
        ACTORS.clear();
        PUPPETS.clear();
    }

    private static void receive(CinematicAnimationEvent event) {
        var cue = event.cue();
        var level = Minecraft.getInstance().level;
        if (level == null || !(cue.position() >= 0 && cue.position() <= cue.duration())
                || cue.duration() > CinematicValidation.MAX_DURATION || cue.revision() < 0
                || (cue.rate() != 0 && !CinematicPackets.validRate(cue.rate()))) return;
        var old = ACTORS.get(cue.actor());
        boolean same = old != null && old.level == level && old.cue.session().equals(cue.session());
        if (same && old.cue.revision() > cue.revision() && cue.duration() != 0) return;
        if (cue.duration() == 0) {
            if (same && old.cue.animation().equals(cue.animation())) ACTORS.remove(cue.actor());
        } else if (old != null || ACTORS.size() < 128) {
            boolean continuing = same && old.cue.entityId() == cue.entityId() && old.cue.animation().equals(cue.animation());
            var clock = continuing ? old.clock : new CinematicClock();
            clock.synchronize(cue.revision(), cue.position(), cue.rate(), cue.latencyMillis());
            ACTORS.put(cue.actor(), new Active(level, cue, clock, tick));
        }
    }

    private static void virtual(CinematicVirtualAnimationEvent event) {
        PUPPETS.put(event.actor(), event);
        event.onClose(() -> PUPPETS.remove(event.actor(), event));
    }

    private static void advance(ClientTickEvent.Pre event) {
        tick++;
        var level = Minecraft.getInstance().level;
        ACTORS.values().removeIf(active -> active.level != level || tick - active.received >= CinematicPackets.SILENCE_TIMEOUT);
        ACTORS.values().forEach(active -> active.clock.advance());
        PUPPETS.keySet().removeIf(player -> player.level() != level);
    }

    public static boolean hasMotion(AbstractClientPlayer player) {
        return PUPPETS.containsKey(player) || ACTORS.containsKey(player.getUUID());
    }

    public static void blend(AbstractClientPlayer player, float partial, AnimationPose pose) {
        var puppet = PUPPETS.get(player);
        if (puppet != null) {
            var clip = AnimationClient.clip(puppet.clip().animation());
            if (clip != null) pose.blend(clip, puppet.time().applyAsDouble(partial), 1);
            return;
        }
        var active = ACTORS.get(player.getUUID());
        if (active == null || active.level != player.level() || active.cue.entityId() != player.getId()) return;
        Cue cue = active.cue;
        var clip = AnimationClient.clip(cue.animation());
        double time = active.clock.elapsed(partial);
        if (clip != null && time <= cue.duration()) pose.blend(clip, time, 1);
    }
}
