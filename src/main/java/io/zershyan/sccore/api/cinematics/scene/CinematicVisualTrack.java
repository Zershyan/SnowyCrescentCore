package io.zershyan.sccore.api.cinematics.scene;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/** 所有表现均只在当前观众客户端采样或触发。 */
public record CinematicVisualTrack(List<OverlayKey> overlays, List<Subtitle> subtitles, List<Shake> shakes,
                                   List<Sound> sounds, List<Particles> particles, List<EnvironmentKey> environment)
        implements CinematicScene.Track {
    public static final CinematicVisualTrack EMPTY = new CinematicVisualTrack(List.of(), List.of(), List.of(), List.of(), List.of(), List.of());

    public CinematicVisualTrack {
        overlays = List.copyOf(overlays);
        subtitles = List.copyOf(subtitles);
        shakes = List.copyOf(shakes);
        sounds = List.copyOf(sounds);
        particles = List.copyOf(particles);
        environment = List.copyOf(environment);
    }

    public record OverlayKey(int tick, float letterbox, float fade) {
    }

    public record Subtitle(int start, int end, String text, boolean translate) {
        public Subtitle {
            Objects.requireNonNull(text);
        }
    }

    public record Shake(int start, int end, float degrees, float cyclesPerSecond) {
    }

    public record Sound(int tick, ResourceLocation sound, @Nullable Vec3 position, float volume, float pitch) {
        public Sound {
            Objects.requireNonNull(sound);
        }
    }

    public record Particles(int tick, ResourceLocation particle, Vec3 position, Vec3 velocity, int count, float spread) {
        public Particles {
            Objects.requireNonNull(particle);
            Objects.requireNonNull(position);
            Objects.requireNonNull(velocity);
        }
    }

    public record EnvironmentKey(int tick, @Nullable Integer dayTime, @Nullable Float rain,
                                 @Nullable Float thunder, @Nullable Integer fogColor, @Nullable Float fogDistance) {
    }
}
