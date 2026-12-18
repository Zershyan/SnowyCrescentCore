package io.zershyan.sccore.features.cinematics;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.zershyan.sccore.api.cinematics.scene.CinematicFraming;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.CameraTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.VirtualTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.entity.Entity;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

public record CinematicPresentation(int duration, CinematicFraming framing, boolean hideHand, CameraTrack camera,
                                    Map<String, TargetRef> targets, List<VirtualTrack> virtualActors, CinematicVisualTrack visuals) {
    public record TargetRef(UUID uuid, int id) {
        private static final Codec<TargetRef> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("uuid").forGetter(TargetRef::uuid),
                Codec.INT.fieldOf("id").forGetter(TargetRef::id)
        ).apply(instance, TargetRef::new));
    }

    public static final Codec<CinematicPresentation> CODEC = RecordCodecBuilder.<CinematicPresentation>create(instance -> instance.group(
            Codec.intRange(1, CinematicValidation.MAX_DURATION).fieldOf("duration").forGetter(CinematicPresentation::duration),
            CinematicCodecs.FRAMING.forGetter(CinematicPresentation::framing),
            Codec.BOOL.fieldOf("hide_hand").forGetter(CinematicPresentation::hideHand),
            CinematicCodecs.CAMERA.codec().fieldOf("camera").forGetter(CinematicPresentation::camera),
            Codec.unboundedMap(Codec.STRING, TargetRef.CODEC).fieldOf("targets").forGetter(CinematicPresentation::targets),
            CinematicCodecs.VIRTUAL.codec().listOf(0, CinematicValidation.MAX_ROLES)
                    .optionalFieldOf("virtual_actors", List.of()).forGetter(CinematicPresentation::virtualActors),
            CinematicVisualCodecs.TRACK.codec().optionalFieldOf("visuals", CinematicVisualTrack.EMPTY).forGetter(CinematicPresentation::visuals)
    ).apply(instance, CinematicPresentation::new)).validate(CinematicPresentation::validate);

    public CinematicPresentation {
        targets = Map.copyOf(targets);
        virtualActors = List.copyOf(virtualActors);
    }

    public int barHeight(int width, int height, double time, double remaining) {
        if (visuals.overlays().isEmpty()) {
            return (int) Math.round(framing.aspect().barHeight(width, height) * framing.entrance(time) * remaining);
        }
        var overlay = CinematicVisuals.overlay(visuals, time);
        return overlay == null ? 0 : (int) Math.round(overlay.letterbox() * height * remaining);
    }

    private DataResult<CinematicPresentation> validate() {
        if (!framing.valid()) return DataResult.error(() -> "无效的过场画幅或回镜");
        var cameraRoles = CinematicSampler.cameraRoles(camera);
        if (!cameraRoles.containsAll(targets.keySet()) || targets.size() + virtualActors.size() > CinematicValidation.MAX_ROLES)
            return DataResult.error(() -> "镜头角色绑定不匹配");
        var knownRoles = new HashSet<>(targets.keySet());
        int size = camera.shots().stream().mapToInt(shot -> shot.keys().size()).sum() + CinematicVisuals.size(visuals);
        for (VirtualTrack actor : virtualActors) {
            if (!knownRoles.add(actor.role()) || !CinematicValidation.validVirtual(actor, duration)) return DataResult.error(() -> "无效的虚拟演员");
            size += actor.keys().size() + actor.clips().size();
        }
        if (!knownRoles.containsAll(cameraRoles) || size > CinematicValidation.MAX_TIMELINE_ITEMS
                || !visuals.equals(CinematicVisualTrack.EMPTY) && !CinematicVisuals.valid(visuals, duration)) {
            return DataResult.error(() -> "无效的镜头或观众表现轨道");
        }
        return CinematicValidation.validateCamera(camera, duration).map(ignored -> this);
    }

    public static CinematicPresentation of(CinematicScene scene, Map<String, Entity> bindings) {
        var camera = CinematicSampler.camera(scene);
        var targets = CinematicSampler.cameraRoles(camera).stream().filter(bindings::containsKey).collect(Collectors.toUnmodifiableMap(role -> role, role -> {
            Entity entity = bindings.get(role);
            return new TargetRef(entity.getUUID(), entity.getId());
        }));
        return withTargetRefs(scene, targets);
    }

    public static CinematicPresentation withTargetRefs(CinematicScene scene, Map<String, TargetRef> bindings) {
        var camera = CinematicSampler.camera(scene);
        var targets = CinematicSampler.cameraRoles(camera).stream().filter(bindings::containsKey)
                .collect(Collectors.toUnmodifiableMap(role -> role, bindings::get));
        var virtual = scene.tracks().stream().filter(VirtualTrack.class::isInstance).map(VirtualTrack.class::cast).toList();
        var visuals = scene.tracks().stream().filter(CinematicVisualTrack.class::isInstance).map(CinematicVisualTrack.class::cast)
                .findFirst().orElse(CinematicVisualTrack.EMPTY);
        return new CinematicPresentation(scene.durationTicks(), scene.options().framing(), scene.options().hideHand(), camera, targets, virtual, visuals);
    }
}
