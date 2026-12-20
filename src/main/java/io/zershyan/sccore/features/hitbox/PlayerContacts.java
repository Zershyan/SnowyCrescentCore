package io.zershyan.sccore.features.hitbox;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public final class PlayerContacts {
    public static boolean replaces(Entity entity) {
        return entity instanceof Player player && PlayerBody.active(player);
    }

    public static boolean touching(Entity first, Entity second) {
        if (first instanceof Player player && PlayerBody.active(player)) {
            if (second instanceof Player other && PlayerBody.active(other)) {
                return PlayerBody.shape(player).touches(PlayerBody.shape(other), other.position().subtract(player.position()));
            }
            return touches(player, second.getBoundingBox());
        }
        return touches(second, first.getBoundingBox());
    }

    public static boolean touches(Entity entity, AABB area) {
        if (entity instanceof Player player && PlayerBody.active(player)) {
            return PlayerBody.shape(player).touches(area.move(-player.getX(), -player.getY(), -player.getZ()));
        }
        return entity.getBoundingBox().intersects(area);
    }

    public static List<VoxelShape> vehicleObstacles(Entity vehicle, AABB area) {
        var search = area.inflate(1e-7);
        var filter = EntitySelector.NO_SPECTATORS.and(vehicle::canCollideWith);
        var result = new ArrayList<VoxelShape>();
        for (var other : vehicle.level().getEntities(vehicle, withPlayerReach(search), filter)) {
            if (other instanceof Player player && PlayerBody.active(player)) {
                if (touches(player, area)) result.add(new EntityObstacle(player));
            } else if (other.getBoundingBox().intersects(search)) {
                result.add(Shapes.create(other.getBoundingBox()));
            }
        }
        return result;
    }

    public static AABB sweepArea(BodyShape body, Vec3 start, Vec3 delta, float step) {
        return body.bounds().move(start).expandTowards(delta).expandTowards(0, step, 0);
    }

    public static List<VoxelShape> obstacles(BodyShape body, List<VoxelShape> entities) {
        if (entities.isEmpty()) return entities;
        var result = new ArrayList<VoxelShape>(entities.size());
        for (var entity : entities) {
            entity.forAllBoxes((x1, y1, z1, x2, y2, z2) -> result.add(new EntityObstacle(body, new AABB(x1, y1, z1, x2, y2, z2))));
        }
        return result;
    }

    public static boolean stoppedByEntity(Player player, AABB before, Vec3 target) {
        var start = before.getBottomCenter();
        var delta = target.subtract(start);
        var body = PlayerBody.shape(player);
        var area = sweepArea(body, start, delta, player.maxUpStep());
        var entities = obstacles(body, player.level().getEntityCollisions(player, area));
        if (entities.isEmpty()) return false;

        // 与原版一致，先 Y 再水平长轴。用实际位移推进，避免把后续滑出或方块限位算成实体截停。
        var moved = player.position().subtract(start);
        if (stoppedOn(Direction.Axis.Y, before, delta, moved, entities)) return true;
        var horizontal = before.move(0, moved.y, 0);
        boolean zFirst = Math.abs(delta.z) > Math.abs(delta.x);
        var first = zFirst ? Direction.Axis.Z : Direction.Axis.X;
        var second = zFirst ? Direction.Axis.X : Direction.Axis.Z;
        return stoppedOn(first, horizontal, delta, moved, entities)
                || stoppedOn(second, horizontal.move(Vec3.ZERO.with(first, moved.get(first))), delta, moved, entities);
    }

    private static boolean stoppedOn(Direction.Axis axis, AABB before, Vec3 delta, Vec3 moved, List<VoxelShape> entities) {
        double requested = delta.get(axis);
        double actual = moved.get(axis);
        if (Math.abs(requested - actual) < 1e-7) return false;
        double limit = Shapes.collide(axis, before, entities, requested);
        return limit != requested && Math.abs(limit - actual) < 1e-7;
    }

    public static List<VoxelShape> overlaps(Player player, Vec3 target, @Nullable AABB before) {
        var body = PlayerBody.shape(player);
        var candidates = player.level().getEntityCollisions(player, body.bounds().move(target));
        if (candidates.isEmpty()) return candidates;
        var start = before == null ? null : before.getBottomCenter();
        return candidates.stream().filter(entity -> {
            for (var box : entity.toAabbs()) {
                if (body.touches(box.move(-target.x, -target.y, -target.z))
                        && (start == null || !body.touches(box.move(-start.x, -start.y, -start.z)))) return true;
            }
            return false;
        }).toList();
    }

    public static AABB searchBox(Player player) {
        return PlayerBody.shape(player).bounds().move(player.position());
    }

    public static AABB withPlayerReach(AABB area) {
        return area.inflate(PlayerBody.REACH);
    }

    public static boolean nearbyPlayer(Entity entity, AABB area) {
        var players = entity.level().players();
        if (players.isEmpty() || players.size() == 1 && players.getFirst() == entity) return false;
        var search = withPlayerReach(area);
        for (var player : players) {
            if (player != entity && search.contains(player.position()) && PlayerBody.active(player)) return true;
        }
        return false;
    }

    public static AABB pushArea(Entity entity, AABB vanilla) {
        var area = entity instanceof Player player && PlayerBody.active(player) ? searchBox(player) : vanilla;
        return nearbyPlayer(entity, area) ? withPlayerReach(area) : area;
    }

    public static @Nullable EntityHitResult nearest(@Nullable EntityHitResult vanilla, Entity source, AABB area, Predicate<Entity> filter,
                                                    Vec3 start, Vec3 end, double distance, float margin, boolean pick) {
        var players = source.level().getEntitiesOfClass(Player.class, withPlayerReach(area),
                player -> player != source && PlayerBody.active(player) && filter.test(player));
        if (players.isEmpty()) return vanilla;
        if (vanilla != null) {
            var point = pick ? vanilla.getLocation() : vanilla.getEntity().getBoundingBox().inflate(margin).clip(start, end).orElse(start);
            distance = Math.min(distance, start.distanceToSqr(point));
        }
        var result = vanilla;
        for (var player : players) {
            if (pick && player.getRootVehicle() == source.getRootVehicle() && !player.canRiderInteract()) continue;
            var shape = PlayerBody.shape(player);
            if (!shape.bounds().move(player.position()).intersects(area)) continue;
            var point = shape.clip(player.position(), start, end);
            if (point == null) continue;
            double squared = start.distanceToSqr(point);
            if (squared < distance || squared == 0 && result == null) {
                result = new EntityHitResult(player, point);
                distance = squared;
            }
        }
        return result;
    }

    static boolean picks(ServerPlayer attacker, Player target, InteractionRay ray) {
        double reach = attacker.entityInteractionRange();
        var start = ray.origin();
        var end = ray.end(reach);
        var hit = ProjectileUtil.getEntityHitResult(attacker, start, end, new AABB(start, end).inflate(1),
                entity -> !entity.isSpectator() && entity.isPickable(), reach * reach);
        return hit != null && hit.getEntity() == target && visible(attacker, start, hit.getLocation())
                && visible(attacker, attacker.getEyePosition(), hit.getLocation());
    }

    static @Nullable Vec3 aimedPoint(ServerPlayer attacker, Player target, Vec3 start) {
        return aimedPoint(attacker, target, new InteractionRay(start, attacker.getLookAngle()));
    }

    private static @Nullable Vec3 aimedPoint(ServerPlayer attacker, Player target, InteractionRay ray) {
        return PlayerBody.shape(target).clip(target.position(), ray.origin(), ray.end(attacker.entityInteractionRange()));
    }

    static boolean canInteractAt(ServerPlayer player, Player target, Vec3 localPoint) {
        // 指定部位的交互包带有相对坐标，给浮点传输和帧间插值留出半个像素。
        return PlayerBody.shape(target).touches(AABB.ofSize(localPoint, 1.0 / 16, 1.0 / 16, 1.0 / 16))
                && visible(player, player.getEyePosition(), target.position().add(localPoint));
    }

    public static boolean canAttack(ServerPlayer attacker, Player target) {
        return canAim(attacker, target, MeleeInput.attackRay(attacker, target, attacker.getEyePosition()));
    }

    static boolean canAim(ServerPlayer attacker, Player target, Vec3 start) {
        return canAim(attacker, target, new InteractionRay(start, attacker.getLookAngle()));
    }

    private static boolean canAim(ServerPlayer attacker, Player target, InteractionRay ray) {
        var eye = attacker.getEyePosition();
        var start = ray.origin();
        var point = aimedPoint(attacker, target, ray);
        // 同包转向和移动时，射线从点击时的眼位出发；移动后也必须仍在范围内且无遮挡。
        return point != null && visible(attacker, start, point) && (start.equals(eye) || visible(attacker, eye, point));
    }

    private static boolean visible(ServerPlayer attacker, Vec3 start, Vec3 point) {
        return point.closerThan(start, attacker.entityInteractionRange()) && unobstructed(attacker, start, point);
    }

    static boolean unobstructed(ServerPlayer attacker, Vec3 start, Vec3 point) {
        var obstruction = attacker.level().clip(new ClipContext(start, point, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, attacker));
        return obstruction.getType() == HitResult.Type.MISS;
    }
}
