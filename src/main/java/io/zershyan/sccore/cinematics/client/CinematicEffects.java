package io.zershyan.sccore.cinematics.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.CinematicVisualTrack;
import io.zershyan.sccore.api.cinematics.CinematicVisualTrack.Particles;
import io.zershyan.sccore.api.cinematics.CinematicVisualTrack.Sound;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class CinematicEffects {
    private static final int MAX_ACTIVE_PARTICLES = 256;
    private static final int MAX_ACTIVE_SOUNDS = 32;
    private final UUID session;
    private final ClientLevel level;
    private final CinematicAnchor anchor;
    private final CinematicVisualTrack track;
    private final RandomSource random;
    private final List<Particle> particles = new ArrayList<>();
    private final List<SoundInstance> sounds = new ArrayList<>();
    private int soundIndex;
    private int particleIndex;

    CinematicEffects(UUID session, ClientLevel level, CinematicAnchor anchor, CinematicVisualTrack track) {
        this.session = session;
        this.level = level;
        this.anchor = anchor;
        this.track = track;
        random = RandomSource.create(session.getLeastSignificantBits());
    }

    static void doRegister(IEventBus gameBus) {
        gameBus.addListener((PlaySoundSourceEvent event) -> notePlaying(event.getSound()));
        gameBus.addListener((PlayStreamingSourceEvent event) -> notePlaying(event.getSound()));
    }

    private static void notePlaying(SoundInstance sound) {
        if (sound instanceof CueSound cue) SCCore.LOGGER.debug("过场 {} 的音源已开始播放 {}", cue.session, cue.getLocation());
    }
    void advance(double time) {
        while (soundIndex < track.sounds().size() && track.sounds().get(soundIndex).tick() <= time) play(track.sounds().get(soundIndex++));
        while (particleIndex < track.particles().size() && track.particles().get(particleIndex).tick() <= time) spawn(track.particles().get(particleIndex++));
    }

    void seek(double time) {
        stop();
        soundIndex = 0;
        particleIndex = 0;
        while (soundIndex < track.sounds().size() && track.sounds().get(soundIndex).tick() <= time) soundIndex++;
        while (particleIndex < track.particles().size() && track.particles().get(particleIndex).tick() <= time) particleIndex++;
    }

    void stop() {
        var soundManager = Minecraft.getInstance().getSoundManager();
        sounds.forEach(soundManager::stop);
        sounds.clear();
        particles.forEach(Particle::remove);
        particles.clear();
    }

    private void play(Sound cue) {
        var mc = Minecraft.getInstance();
        var manager = mc.getSoundManager();
        while (sounds.size() >= MAX_ACTIVE_SOUNDS) manager.stop(sounds.removeFirst());
        Vec3 offset = cue.position();
        Vec3 pos = offset == null ? Vec3.ZERO : anchor.toWorld(offset);
        if (offset != null && !CinematicController.loaded(level, pos)) return;
        var instance = new CueSound(session, cue, random, pos);
        manager.play(instance);
        sounds.add(instance);
        SCCore.LOGGER.debug("过场 {} 已提交本地音效 {}", session, cue.sound());
    }

    private void spawn(Particles cue) {
        var type = BuiltInRegistries.PARTICLE_TYPE.getOptional(cue.particle()).orElse(null);
        if (!(type instanceof SimpleParticleType simple)) return;
        var engine = Minecraft.getInstance().particleEngine;
        Vec3 origin = anchor.toWorld(cue.position());
        Vec3 velocity = anchor.toWorld(cue.velocity()).subtract(anchor.origin());
        particles.removeIf(particle -> !particle.isAlive());
        int spawned = 0;
        for (int i = 0; i < cue.count() && particles.size() < MAX_ACTIVE_PARTICLES; i++) {
            Vec3 pos = origin.add(spread(cue.spread()), spread(cue.spread()), spread(cue.spread()));
            if (!CinematicController.loaded(level, pos)) continue;
            Particle particle = engine.createParticle(simple, pos.x, pos.y, pos.z, velocity.x, velocity.y, velocity.z);
            if (particle != null) {
                particles.add(particle);
                spawned++;
            }
        }
        if (spawned > 0) SCCore.LOGGER.debug("过场 {} 已创建 {} 个本地粒子 {}", session, spawned, cue.particle());
    }

    private static final class CueSound extends SimpleSoundInstance {
        final UUID session;

        CueSound(UUID session, Sound cue, RandomSource random, Vec3 position) {
            super(cue.sound(), SoundSource.AMBIENT, cue.volume(), cue.pitch(), random, false, 0,
                    cue.position() == null ? Attenuation.NONE : Attenuation.LINEAR, position.x, position.y, position.z, cue.position() == null);
            this.session = session;
        }
    }
    private double spread(float extent) {
        return (random.nextDouble() * 2 - 1) * extent;
    }
}
