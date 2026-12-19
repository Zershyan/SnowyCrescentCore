package io.zershyan.sccore.features.hitbox;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 部件始终使用相对玩家脚点的坐标，避免远离世界原点时丢失浮点精度。 */
public final class BodyShape {
    public static final int MAX_BOXES = 256;
    private final List<OrientedBox> boxes;
    private final AABB bounds;

    public BodyShape(List<OrientedBox> boxes) {
        if (boxes.isEmpty() || boxes.size() > MAX_BOXES) throw new IllegalArgumentException("人体部件数量无效");
        this.boxes = List.copyOf(boxes);
        AABB combined = boxes.getFirst().bounds();
        for (int i = 1; i < boxes.size(); i++) combined = combined.minmax(boxes.get(i).bounds());
        bounds = combined;
    }

    public List<OrientedBox> boxes() { return boxes; }
    public AABB bounds() { return bounds; }

    public @Nullable Vec3 clip(Vec3 origin, Vec3 start, Vec3 end) {
        var local = start.subtract(origin);
        var delta = end.subtract(start);
        double time = Double.POSITIVE_INFINITY;
        for (var box : boxes) time = Math.min(time, box.clip(local, delta));
        return time > 1 ? null : start.add(delta.scale(time));
    }

    boolean touches(BodyShape other, Vec3 relative) {
        if (!bounds.intersects(other.bounds.move(relative))) return false;
        for (var a : boxes) {
            var local = a.bounds().move(-relative.x, -relative.y, -relative.z);
            if (!local.intersects(other.bounds)) continue;
            for (var b : other.boxes) {
                if (local.intersects(b.bounds()) && a.intersects(b, relative)) return true;
            }
        }
        return false;
    }

    boolean touches(AABB target) {
        if (!bounds.intersects(target)) return false;
        for (var box : boxes) {
            if (box.bounds().intersects(target) && box.intersects(target)) return true;
        }
        return false;
    }
}
