package io.zershyan.sccore.features.hitbox;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import org.jetbrains.annotations.Nullable;

/** 仅包装实体障碍，让原版按同一轴顺序处理方块和实体。 */
final class EntityObstacle extends ArrayVoxelShape {
    private static final BitSetDiscreteVoxelShape FULL = BitSetDiscreteVoxelShape.withFilledBounds(1, 1, 1, 0, 0, 0, 1, 1, 1);
    private final BodyShape body;
    private final AABB obstacle;
    private final @Nullable Vec3 fixedOrigin;
    private final @Nullable Sweep sweep;

    // 原版先求平移，再试探上阶；只有水平位移更远的候选才会取代前一次裁决。
    static final class Sweep {
        private double horizontal = -1;
        private double x = Double.NaN, y = Double.NaN, z = Double.NaN;
        boolean stopped;

        void clip(Direction.Axis axis, double limit) {
            switch (axis) {
                case X -> x = limit;
                case Y -> y = limit;
                case Z -> z = limit;
            }
        }

        void select(Vec3 allowed) {
            double distance = allowed.horizontalDistanceSqr();
            if (distance > horizontal) {
                horizontal = distance;
                stopped = matches(allowed.x, x) || matches(allowed.y, y) || matches(allowed.z, z);
            }
            x = y = z = Double.NaN;
        }

        private static boolean matches(double allowed, double limit) {
            // Shapes.collide 遍历到下一个障碍前会将极小的剩余位移归零。
            return allowed == limit || (allowed == 0 && Math.abs(limit) < 1e-7);
        }
    }

    void select(Vec3 allowed) {
        if (sweep != null) sweep.select(allowed);
    }

    EntityObstacle(BodyShape movingBody, AABB obstacle, @Nullable Sweep sweep) {
        this(movingBody, obstacle, null, sweep);
    }

    EntityObstacle(Player stationary) {
        this(PlayerBody.shape(stationary), PlayerContacts.searchBox(stationary), stationary.position(), null);
    }

    private EntityObstacle(BodyShape body, AABB obstacle, @Nullable Vec3 fixedOrigin, @Nullable Sweep sweep) {
        super(FULL, new double[]{obstacle.minX, obstacle.maxX}, new double[]{obstacle.minY, obstacle.maxY},
                new double[]{obstacle.minZ, obstacle.maxZ});
        this.body = body;
        this.obstacle = obstacle;
        this.fixedOrigin = fixedOrigin;
        this.sweep = sweep;
    }

    @Override
    public double collide(Direction.Axis axis, AABB moving, double distance) {
        var origin = fixedOrigin == null ? moving.getBottomCenter() : fixedOrigin;
        var target = fixedOrigin == null ? obstacle : moving;
        var local = target.move(-origin.x, -origin.y, -origin.z);
        var delta = Vec3.ZERO.with(axis, fixedOrigin == null ? distance : -distance);
        double time = 1;
        for (var box : body.boxes()) {
            if (!box.bounds().expandTowards(delta).intersects(local)) continue;
            time = Math.min(time, box.travel(local, delta));
            if (time == 0) break;
        }
        double limit = distance * time;
        if (sweep != null && limit != distance) sweep.clip(axis, limit);
        return limit;
    }
}
