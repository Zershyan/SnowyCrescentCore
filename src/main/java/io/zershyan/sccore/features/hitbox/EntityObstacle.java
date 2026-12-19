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

    EntityObstacle(BodyShape movingBody, AABB obstacle) {
        this(movingBody, obstacle, null);
    }

    EntityObstacle(Player stationary) {
        this(PlayerBody.shape(stationary), PlayerContacts.searchBox(stationary), stationary.position());
    }

    private EntityObstacle(BodyShape body, AABB obstacle, @Nullable Vec3 fixedOrigin) {
        super(FULL, new double[]{obstacle.minX, obstacle.maxX}, new double[]{obstacle.minY, obstacle.maxY},
                new double[]{obstacle.minZ, obstacle.maxZ});
        this.body = body;
        this.obstacle = obstacle;
        this.fixedOrigin = fixedOrigin;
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
            if (time == 0) return 0;
        }
        return distance * time;
    }
}
