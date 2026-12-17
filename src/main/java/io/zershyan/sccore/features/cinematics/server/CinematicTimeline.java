package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.api.cinematics.scene.CinematicScene.TimelineEvent;

import java.util.BitSet;
import java.util.List;
import java.util.function.Consumer;

final class CinematicTimeline {
    private final int duration;
    private final List<TimelineEvent> events;
    private final BitSet fired;
    private double position;
    private double rate = 1;
    private boolean paused;
    private int revision;
    private int seekEpoch;
    private int previousServerTick;
    private int nextEvent;

    CinematicTimeline(int duration, List<TimelineEvent> events) {
        this.duration = duration;
        this.events = List.copyOf(events);
        fired = new BitSet(events.size());
    }

    void start(int serverTick) {
        previousServerTick = serverTick;
    }

    void advance(int serverTick) {
        int delta = serverTick - previousServerTick;
        previousServerTick = serverTick;
        if (!paused) position = Math.min(duration, position + delta * rate);
    }

    void fire(Consumer<TimelineEvent> consumer) {
        while (nextEvent < events.size() && events.get(nextEvent).tick() <= position) {
            int index = nextEvent++;
            if (fired.get(index)) continue;
            fired.set(index);
            consumer.accept(events.get(index));
        }
    }

    void seek(double target, int serverTick) {
        position = target;
        seekEpoch++;
        previousServerTick = serverTick;
        revision++;
        int low = 0;
        int high = events.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (events.get(mid).tick() <= target) low = mid + 1;
            else high = mid;
        }
        nextEvent = low;
    }

    void pause(boolean value) {
        if (paused == value) return;
        paused = value;
        revision++;
    }

    void rate(double value) {
        if (rate == value) return;
        rate = value;
        revision++;
    }

    double position() { return position; }
    double rate() { return rate; }
    boolean paused() { return paused; }
    int revision() { return revision; }
    int seekEpoch() { return seekEpoch; }
}
