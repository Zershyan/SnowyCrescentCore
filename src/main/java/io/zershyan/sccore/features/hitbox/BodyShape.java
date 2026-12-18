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
    private final Vec3 offset;

    public BodyShape(List<OrientedBox> boxes) {
        if (boxes.isEmpty() || boxes.size() > MAX_BOXES) throw new IllegalArgumentException("人体部件数量无效");
        this.boxes = List.copyOf(boxes);
        AABB combined = boxes.getFirst().bounds();
        for (int i = 1; i < boxes.size(); i++) combined = combined.minmax(boxes.get(i).bounds());
        bounds = combined;
        offset = Vec3.ZERO;
    }

    private BodyShape(BodyShape body, Vec3 shift) {
        boxes = body.boxes;
        offset = body.offset.add(shift);
        bounds = body.bounds.move(shift);
    }

    public List<OrientedBox> boxes() { return boxes; }
    public AABB bounds() { return bounds; }
    public Vec3 offset() { return offset; }
    BodyShape move(Vec3 shift) { return shift.lengthSqr() == 0 ? this : new BodyShape(this, shift); }

    double arcPadding(BodyShape next) {
        if (boxes.size() != next.boxes.size()) return 0;
        double padding = 0;
        for (int i = 0; i < boxes.size(); i++) {
            var a = boxes.get(i);
            var b = next.boxes.get(i);
            double cosine = a.turn(b);
            if (cosine > 0.966) continue;
            double chord = a.center().distanceTo(b.center());
            double span = Math.max(a.bounds().getSize(), b.bounds().getSize());
            padding = Math.max(padding, (chord + span) * 0.5 * Math.sqrt((1 - cosine) / 2));
        }
        return padding;
    }

    public @Nullable Vec3 clip(Vec3 origin, Vec3 start, Vec3 end) {
        var local = start.subtract(origin).subtract(offset);
        var delta = end.subtract(start);
        double time = Double.POSITIVE_INFINITY;
        for (var box : boxes) time = Math.min(time, box.clip(local, delta));
        return time > 1 ? null : start.add(delta.scale(time));
    }

    boolean touches(BodyShape other, Vec3 relative) {
        if (!bounds.intersects(other.bounds.move(relative))) return false;
        var difference = relative.add(other.offset).subtract(offset);
        var area = other.bounds.move(-other.offset.x, -other.offset.y, -other.offset.z);
        for (var a : boxes) {
            var local = a.bounds().move(-difference.x, -difference.y, -difference.z);
            if (!local.intersects(area)) continue;
            for (var b : other.boxes) {
                if (local.intersects(b.bounds()) && a.intersects(b, difference)) return true;
            }
        }
        return false;
    }

    boolean touches(AABB block) {
        if (!bounds.intersects(block)) return false;
        var local = block.move(-offset.x, -offset.y, -offset.z);
        for (var box : boxes) {
            if (box.bounds().intersects(local) && box.sweep(Vec3.ZERO, box, Vec3.ZERO, local) != null) return true;
        }
        return false;
    }
}
