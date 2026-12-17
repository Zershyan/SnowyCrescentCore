package io.zershyan.sccore.features.cinematics;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

final class CinematicVisualCodecs {
    private static final Codec<OverlayKey> OVERLAY = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("tick").forGetter(OverlayKey::tick),
            Codec.FLOAT.optionalFieldOf("letterbox", 0f).forGetter(OverlayKey::letterbox),
            Codec.FLOAT.optionalFieldOf("fade", 0f).forGetter(OverlayKey::fade)
    ).apply(i, OverlayKey::new));
    private static final Codec<Subtitle> SUBTITLE = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("start").forGetter(Subtitle::start),
            Codec.INT.fieldOf("end").forGetter(Subtitle::end),
            Codec.STRING.fieldOf("text").forGetter(Subtitle::text),
            Codec.BOOL.optionalFieldOf("translate", false).forGetter(Subtitle::translate)
    ).apply(i, Subtitle::new));
    private static final Codec<Shake> SHAKE = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("start").forGetter(Shake::start),
            Codec.INT.fieldOf("end").forGetter(Shake::end),
            Codec.FLOAT.fieldOf("degrees").forGetter(Shake::degrees),
            Codec.FLOAT.optionalFieldOf("cycles_per_second", 3f).forGetter(Shake::cyclesPerSecond)
    ).apply(i, Shake::new));
    private static final Codec<Sound> SOUND = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("tick").forGetter(Sound::tick),
            ResourceLocation.CODEC.fieldOf("sound").forGetter(Sound::sound),
            Vec3.CODEC.optionalFieldOf("position").forGetter(sound -> Optional.ofNullable(sound.position())),
            Codec.FLOAT.optionalFieldOf("volume", 1f).forGetter(Sound::volume),
            Codec.FLOAT.optionalFieldOf("pitch", 1f).forGetter(Sound::pitch)
    ).apply(i, (tick, sound, position, volume, pitch) -> new Sound(tick, sound, position.orElse(null), volume, pitch)));
    private static final Codec<Particles> PARTICLES = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("tick").forGetter(Particles::tick),
            ResourceLocation.CODEC.fieldOf("particle").forGetter(Particles::particle),
            Vec3.CODEC.fieldOf("position").forGetter(Particles::position),
            Vec3.CODEC.optionalFieldOf("velocity", Vec3.ZERO).forGetter(Particles::velocity),
            Codec.INT.optionalFieldOf("count", 1).forGetter(Particles::count),
            Codec.FLOAT.optionalFieldOf("spread", 0f).forGetter(Particles::spread)
    ).apply(i, Particles::new));
    private static final Codec<EnvironmentKey> ENVIRONMENT = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.fieldOf("tick").forGetter(EnvironmentKey::tick),
            Codec.INT.optionalFieldOf("day_time").forGetter(key -> Optional.ofNullable(key.dayTime())),
            Codec.FLOAT.optionalFieldOf("rain").forGetter(key -> Optional.ofNullable(key.rain())),
            Codec.FLOAT.optionalFieldOf("thunder").forGetter(key -> Optional.ofNullable(key.thunder())),
            Codec.INT.optionalFieldOf("fog_color").forGetter(key -> Optional.ofNullable(key.fogColor())),
            Codec.FLOAT.optionalFieldOf("fog_distance").forGetter(key -> Optional.ofNullable(key.fogDistance()))
    ).apply(i, (tick, day, rain, thunder, color, distance) ->
            new EnvironmentKey(tick, day.orElse(null), rain.orElse(null), thunder.orElse(null), color.orElse(null), distance.orElse(null))));

    static final MapCodec<CinematicVisualTrack> TRACK = RecordCodecBuilder.mapCodec(i -> i.group(
            list(OVERLAY, "overlays").forGetter(CinematicVisualTrack::overlays),
            list(SUBTITLE, "subtitles").forGetter(CinematicVisualTrack::subtitles),
            list(SHAKE, "shakes").forGetter(CinematicVisualTrack::shakes),
            list(SOUND, "sounds").forGetter(CinematicVisualTrack::sounds),
            list(PARTICLES, "particles").forGetter(CinematicVisualTrack::particles),
            list(ENVIRONMENT, "environment").forGetter(CinematicVisualTrack::environment)
    ).apply(i, CinematicVisualTrack::new));

    private static <T> MapCodec<List<T>> list(Codec<T> codec, String key) {
        return codec.listOf(0, CinematicValidation.MAX_KEYS).optionalFieldOf(key, List.of());
    }
}
