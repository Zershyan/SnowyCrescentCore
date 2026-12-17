package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.api.cinematics.CinematicApi.Phase;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

final class CinematicSchedule {
    private final Set<UUID> pending;
    private final int preparedAt;
    private Phase phase = Phase.PREPARING;
    private int startTick;

    CinematicSchedule(Set<UUID> participants, int preparedAt) {
        pending = new HashSet<>(participants);
        this.preparedAt = preparedAt;
    }

    boolean ready(UUID participant) {
        return phase == Phase.PREPARING && pending.remove(participant);
    }

    boolean expired(int now) {
        return phase == Phase.PREPARING && now - preparedAt >= CinematicPackets.PREPARE_TIMEOUT;
    }

    boolean schedule(int now, int latencyMillis) {
        if (phase != Phase.PREPARING || !pending.isEmpty() || expired(now)) return false;
        startTick = now + Math.clamp(6 + latencyMillis / 50, 6, 26);
        phase = Phase.SCHEDULED;
        return true;
    }

    boolean start(int now) {
        if (phase != Phase.SCHEDULED || now - startTick < 0) return false;
        phase = Phase.PLAYING;
        return true;
    }

    int startTick() {
        return startTick;
    }

    Phase phase() {
        return phase;
    }

    int elapsed(int now) {
        return phase == Phase.PLAYING ? now - startTick : 0;
    }
}
