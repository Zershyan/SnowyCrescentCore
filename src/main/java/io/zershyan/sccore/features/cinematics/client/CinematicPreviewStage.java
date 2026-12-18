package io.zershyan.sccore.features.cinematics.client;

import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.features.cinematics.CinematicPresentation.TargetRef;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Target;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

record CinematicPreviewStage(CinematicAnchor anchor, Map<String, TargetRef> bindings, Map<String, Target> markers) {
    CinematicPreviewStage {
        bindings = Map.copyOf(bindings);
        markers = Map.copyOf(markers);
    }

    CinematicPreviewStage forRoles(Set<String> roles) {
        var entities = new HashMap<>(bindings);
        entities.keySet().retainAll(roles);
        var points = new HashMap<>(markers);
        points.keySet().retainAll(roles);
        return new CinematicPreviewStage(anchor, entities, points);
    }

    boolean valid(ClientLevel level) {
        return bindings.values().stream().allMatch(reference -> entity(level, reference) != null);
    }

    @Nullable Entity entity(ClientLevel level, String role) {
        return entity(level, bindings.get(role));
    }

    @Nullable Target target(ClientLevel level, String role, float partial) {
        var marker = markers.get(role);
        if (marker != null) return marker;
        var entity = entity(level, role);
        return entity == null ? null : target(entity, partial);
    }

    static @Nullable Entity entity(ClientLevel level, @Nullable TargetRef reference) {
        if (reference == null) return null;
        Entity entity = level.getEntity(reference.id());
        return entity != null && entity.getUUID().equals(reference.uuid()) && entity.isAlive() && !entity.isRemoved() ? entity : null;
    }

    static Target target(Entity entity, float partial) {
        float yaw = entity instanceof LivingEntity living ? Mth.rotLerp(partial, living.yBodyRotO, living.yBodyRot) : entity.getViewYRot(partial);
        float headYaw = entity instanceof LivingEntity living ? Mth.rotLerp(partial, living.yHeadRotO, living.yHeadRot) : yaw;
        return new Target(new CinematicAnchor(entity.getPosition(partial), yaw), entity.getEyePosition(partial), headYaw, Mth.lerp(partial, entity.xRotO, entity.getXRot()));
    }
}
