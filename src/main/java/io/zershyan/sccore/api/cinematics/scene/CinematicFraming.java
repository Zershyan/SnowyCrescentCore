package io.zershyan.sccore.api.cinematics.scene;

import net.minecraft.util.StringRepresentable;

import java.util.Locale;
import java.util.Objects;

/** 入场按时间轴采样；正常结束后的回镜、退黑边和 HUD 恢复共用同一进度，不延长服务端动作。 */
public record CinematicFraming(Aspect aspect, Hud hud, int enterTicks, CinematicTransition exit) {
    public static final CinematicFraming DEFAULT = new CinematicFraming(Aspect.SCOPE, Hud.FADE, 16, CinematicTransition.RETURN);

    public CinematicFraming {
        Objects.requireNonNull(aspect);
        Objects.requireNonNull(hud);
        Objects.requireNonNull(exit);
    }

    public enum Aspect implements StringRepresentable {
        SCOPE("2.39:1", 2.39), CINEMA("2.35:1", 2.35), ULTRA("21:9", 21d / 9),
        FLAT("1.85:1", 1.85), WIDE("16:9", 16d / 9), NATIVE("native", 0);

        private final String id;
        private final double ratio;

        Aspect(String id, double ratio) {
            this.id = id;
            this.ratio = ratio;
        }

        @Override public String getSerializedName() { return id; }

        public double barHeight(int width, int height) {
            return ratio == 0 ? 0 : Math.max(0, (height - width / ratio) * .5);
        }
    }

    public enum Hud implements StringRepresentable {
        FADE, HIDE, KEEP, WIPE_UP, WIPE_DOWN;

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    public boolean valid() {
        return enterTicks >= 0 && enterTicks <= 1200 && !exit.effect().composite() && exit.valid(1200);
    }

    public double entrance(double time) {
        double t = enterTicks == 0 ? 1 : Math.clamp(time / enterTicks, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
