package io.zershyan.sccore.features.cinematics;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack.*;
import io.zershyan.sccore.features.cinematics.CinematicSampler.View;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.ToIntFunction;

public final class CinematicVisuals {
    public static final ResourceLocation FXAA = SCCore.id("cinematic_fxaa");

    public record Overlay(float letterbox, float fade) {
    }

    public static int size(CinematicVisualTrack track) {
        return track.overlays().size() + track.subtitles().size() + track.shakes().size() + track.sounds().size()
                + track.particles().size() + track.environment().size();
    }

    public static boolean valid(CinematicVisualTrack track, int duration) {
        return size(track) > 0
                && keys(track.overlays(), OverlayKey::tick, duration)
                && track.overlays().stream().allMatch(key -> between(key.letterbox(), 0, .45) && between(key.fade(), 0, 1))
                && CinematicValidation.validClips(track.subtitles(), duration, Subtitle::start, Subtitle::end,
                        cue -> !cue.text().isBlank() && cue.text().length() <= 256)
                && CinematicValidation.validClips(track.shakes(), duration, Shake::start, Shake::end,
                        cue -> between(cue.degrees(), 0, 12) && between(cue.cyclesPerSecond(), .1, 10))
                && cues(track.sounds(), Sound::tick, duration) && track.sounds().stream().allMatch(cue -> cue.sound().toString().length() <= 128
                        && (cue.position() == null || CinematicValidation.validPosition(cue.position()))
                        && between(cue.volume(), 0, 2) && between(cue.pitch(), .5, 2))
                && cues(track.particles(), Particles::tick, duration) && track.particles().stream().allMatch(cue -> cue.particle().toString().length() <= 128
                        && CinematicValidation.validPosition(cue.position()) && cue.velocity().lengthSqr() <= 4
                        && cue.count() > 0 && cue.count() <= 16 && between(cue.spread(), 0, 4))
                && keys(track.environment(), EnvironmentKey::tick, duration) && track.environment().stream().allMatch(CinematicVisuals::validEnvironment);
    }

    private static boolean validEnvironment(EnvironmentKey key) {
        return (key.dayTime() == null || between(key.dayTime(), 0, 23_999)) && (key.rain() == null || between(key.rain(), 0, 1))
                && (key.thunder() == null || between(key.thunder(), 0, 1)) && (key.fogColor() == null || between(key.fogColor(), 0, 0xffffff))
                && (key.fogDistance() == null || between(key.fogDistance(), 1, 512));
    }

    private static boolean between(double number, double minimum, double maximum) {
        return number >= minimum && number <= maximum;
    }

    private static <T> boolean keys(List<T> values, ToIntFunction<T> time, int duration) {
        return values.isEmpty() || CinematicValidation.ordered(values, time, 0, duration);
    }

    private static <T> boolean cues(List<T> values, ToIntFunction<T> time, int duration) {
        if (values.size() > CinematicValidation.MAX_KEYS) return false;
        int previous = -1;
        int count = 0;
        for (T value : values) {
            int tick = time.applyAsInt(value);
            count = tick == previous ? count + 1 : 1;
            if (tick < 0 || tick >= duration || tick < previous || count > 4) return false;
            previous = tick;
        }
        return true;
    }

    public static @Nullable Overlay overlay(CinematicVisualTrack track, double time) {
        return interpolate(track.overlays(), OverlayKey::tick, time, (pair, fraction) ->
                new Overlay(Mth.lerp(fraction, pair.from().letterbox(), pair.to().letterbox()), Mth.lerp(fraction, pair.from().fade(), pair.to().fade())));
    }

    public static @Nullable Subtitle subtitle(CinematicVisualTrack track, double time) {
        return active(track.subtitles(), Subtitle::start, Subtitle::end, time);
    }

    public static View shake(CinematicVisualTrack track, View view, double time) {
        Shake shake = active(track.shakes(), Shake::start, Shake::end, time);
        if (shake == null) return view;
        double elapsed = time - shake.start();
        double strength = shake.degrees() * StrictMath.sin(Math.PI * elapsed / (shake.end() - shake.start()));
        double phase = elapsed * shake.cyclesPerSecond() * (2 * Math.PI / 20);
        return new View(view.shotStart(), view.position(), view.yaw() + (float) (strength * StrictMath.sin(phase)),
                Math.clamp(view.pitch() + (float) (strength * StrictMath.sin(1.31 * phase)), -90, 90),
                view.roll() + (float) (.6 * strength * StrictMath.sin(1.73 * phase)), view.fov(), view.eyeRole());
    }

    public static @Nullable EnvironmentKey environment(CinematicVisualTrack track, double time) {
        return interpolate(track.environment(), EnvironmentKey::tick, time, (pair, fraction) -> {
            var a = pair.from();
            var b = pair.to();
            return new EnvironmentKey(a.tick(), timeOfDay(a.dayTime(), b.dayTime(), fraction), lerp(a.rain(), b.rain(), fraction),
                    lerp(a.thunder(), b.thunder(), fraction), color(a.fogColor(), b.fogColor(), fraction), lerp(a.fogDistance(), b.fogDistance(), fraction));
        });
    }

    private static @Nullable Integer timeOfDay(@Nullable Integer a, @Nullable Integer b, float f) {
        if (a == null || b == null) return a;
        int difference = Math.floorMod(b - a + 12_000, 24_000) - 12_000;
        return Math.floorMod(a + Math.round(f * difference), 24_000);
    }

    private static @Nullable Float lerp(@Nullable Float a, @Nullable Float b, float f) {
        return a == null || b == null ? a : Mth.lerp(f, a, b);
    }

    private static @Nullable Integer color(@Nullable Integer a, @Nullable Integer b, float f) {
        if (a == null || b == null) return a;
        int color = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            color |= Math.round(Mth.lerp(f, (a >> shift) & 255, (b >> shift) & 255)) << shift;
        }
        return color;
    }

    private static <T> @Nullable T active(List<T> list, ToIntFunction<T> start, ToIntFunction<T> end, double time) {
        int index = floor(list, start, time);
        if (index < 0) return null;
        T value = list.get(index);
        return end.applyAsInt(value) > time ? value : null;
    }

    private static <T, R> @Nullable R interpolate(List<T> list, ToIntFunction<T> tick, double time, BiFunction<Pair<T>, Float, R> sampler) {
        int index = floor(list, tick, time);
        if (index < 0) return null;
        T from = list.get(index);
        T to = list.get(Math.min(index + 1, list.size() - 1));
        float fraction = from == to ? 0 : (float) ((time - tick.applyAsInt(from)) / (tick.applyAsInt(to) - tick.applyAsInt(from)));
        return sampler.apply(new Pair<>(from, to), fraction);
    }

    private static <T> int floor(List<T> list, ToIntFunction<T> tick, double time) {
        int low = 0;
        int high = list.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (tick.applyAsInt(list.get(mid)) <= time) low = mid + 1;
            else high = mid;
        }
        return low - 1;
    }

    private record Pair<T>(T from, T to) {
    }
}
