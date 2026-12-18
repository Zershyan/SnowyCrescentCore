package io.zershyan.sccore.api.cinematics.scene;

import net.minecraft.util.StringRepresentable;

import java.util.Locale;
import java.util.Objects;

/** 入镜从分镜起点计时。MOVE 插值相机，画面转场则合成前镜最后一帧和实时新镜。 */
public record CinematicTransition(Effect effect, int ticks, Curve curve, double x1, double y1, double x2, double y2) {
    public static final CinematicTransition CUT = new CinematicTransition(Effect.CUT, 0, Curve.SMOOTHSTEP);
    public static final CinematicTransition RETURN = new CinematicTransition(Effect.MOVE, 16, Curve.SMOOTHSTEP);

    public CinematicTransition {
        Objects.requireNonNull(effect);
        Objects.requireNonNull(curve);
    }

    public CinematicTransition(Effect effect, int ticks, Curve curve) {
        this(effect, ticks, curve, .42, 0, .58, 1);
    }

    public enum Effect implements StringRepresentable {
        CUT, MOVE, DISSOLVE, FADE_BLACK, FADE_WHITE,
        PUSH_LEFT, PUSH_RIGHT, PUSH_UP, PUSH_DOWN, WIPE_LEFT, WIPE_RIGHT, WIPE_UP, WIPE_DOWN;

        public boolean composite() { return this != CUT && this != MOVE; }

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public enum Curve implements StringRepresentable {
        SMOOTHSTEP, LINEAR, EASE_IN, EASE_OUT, SMOOTHERSTEP, BEZIER;

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public boolean valid(int limit) {
        return (effect == Effect.CUT ? ticks == 0 : ticks > 0 && ticks <= limit)
                && unit(x1) && unit(y1) && unit(x2) && unit(y2);
    }

    private static boolean unit(double value) { return value >= 0 && value <= 1; }

    public double progress(double elapsed) {
        if (ticks <= 0 || elapsed >= ticks) return 1;
        if (elapsed <= 0) return 0;
        double t = elapsed / ticks;
        return switch (curve) {
            case LINEAR -> t;
            case EASE_IN -> t * t;
            case EASE_OUT -> t * (2 - t);
            case SMOOTHSTEP -> t * t * (3 - 2 * t);
            case SMOOTHERSTEP -> t * t * t * (t * (6 * t - 15) + 10);
            case BEZIER -> bezier(t);
        };
    }

    private double bezier(double time) {
        // 时间是曲线的横坐标，不是三次多项式的参数。
        double lo = 0, hi = 1;
        for (int i = 0; i < 24; i++) {
            double mid = (lo + hi) * .5;
            if (cubic(mid, x1, x2) < time) lo = mid;
            else hi = mid;
        }
        return cubic((lo + hi) * .5, y1, y2);
    }

    private static double cubic(double t, double a, double b) {
        double s = 1 - t;
        return t * (3 * s * (s * a + t * b) + t * t);
    }
}
