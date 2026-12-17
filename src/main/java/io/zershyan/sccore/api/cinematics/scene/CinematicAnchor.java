package io.zershyan.sccore.api.cinematics.scene;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/** 过场的世界原点与水平朝向，局部 +Z 沿朝向正前方。 */
public record CinematicAnchor(Vec3 origin, float yaw) {
    public static final CinematicAnchor WORLD = new CinematicAnchor(Vec3.ZERO, 0);

    public CinematicAnchor {
        Objects.requireNonNull(origin);
    }

    public Vec3 toWorld(Vec3 local) {
        return local.yRot(-yaw * Mth.DEG_TO_RAD).add(origin);
    }

    public Vec3 toLocal(Vec3 world) {
        return world.subtract(origin).yRot(yaw * Mth.DEG_TO_RAD);
    }
}
