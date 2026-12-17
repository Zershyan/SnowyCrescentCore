package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.api.cinematics.scene.CinematicScene.SkipMode;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

final class CinematicVotes {
    private final SkipMode mode;
    private final Set<UUID> voters = new HashSet<>();

    CinematicVotes(SkipMode mode) {
        this.mode = mode;
    }

    boolean cast(UUID player, Set<UUID> viewers) {
        return required(viewers.size()) > 0 && viewers.contains(player) && voters.add(player);
    }

    void remove(UUID player) {
        voters.remove(player);
    }

    int count() {
        return voters.size();
    }

    int required(int viewers) {
        if (viewers <= 0) return 0;
        return switch (mode) {
            case MAJORITY -> viewers / 2 + 1;
            case UNANIMOUS -> viewers;
            case DISABLED, INDIVIDUAL -> 0;
        };
    }

    boolean passed(int viewers) {
        int required = required(viewers);
        return required != 0 && voters.size() >= required;
    }
}
