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
        double error = reference + since * speed - elapsed;
        // 周期性对时只缓调速度，显式定位仍由新修订立即切换。
        double correction = Math.clamp(error * .12, -speed * .25, speed * .25);
        rate = since == EXTRAPOLATION_LIMIT ? 0 : rate + (speed + correction - rate) * .25;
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
