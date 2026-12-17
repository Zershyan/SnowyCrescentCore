package io.zershyan.sccore.features.cinematics;

public final class CinematicClock {
    private static final int EXTRAPOLATION_LIMIT = 40;
    private double elapsed;
    private double reference;
    private double rate;
    private double speed;
    private int localTick;
    private int receivedAt;
    private int revision = -1;

    public void synchronize(int serverTick, int startTick, int latencyMillis) {
        synchronize(0, serverTick - startTick, 1, latencyMillis);
    }

    public boolean synchronize(int revision, double position, double speed, int latencyMillis) {
        if (revision < this.revision) return false;
        boolean discontinuity = this.revision != revision;
        this.revision = revision;
        this.speed = speed;
        reference = position + Math.clamp(latencyMillis / 100.0, 0, 6) * speed;
        receivedAt = localTick;
        if (discontinuity || speed == 0) elapsed = reference;
        if (discontinuity || rate == 0 || speed == 0) rate = speed;
        return discontinuity;
    }

    public void advance() {
        localTick++;
        int since = localTick - receivedAt;
        if (!started() || speed == 0 || since > EXTRAPOLATION_LIMIT) return;
        elapsed += rate;
        double target = reference + since * speed;
        double error = target - elapsed;
        if (error > 4) elapsed = target;
        rate = since == EXTRAPOLATION_LIMIT ? 0 : speed + Math.clamp(error * .25, -speed * .5, speed * .5);
    }

    public boolean started() {
        return revision >= 0;
    }

    public double elapsed(float partialTick) {
        return elapsed + rate * partialTick;
    }

    public int revision() {
        return revision;
    }
}
