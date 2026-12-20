package io.zershyan.sccore.features.hitbox;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

public final class PlayerContacts {
    public static boolean replaces(Entity entity) {
        return entity instanceof Player player && PlayerBody.active(player);
    }

    public static boolean touching(Entity first, Entity second) {
        if (first instanceof Player player && PlayerBody.active(player)) {
            var body = PlayerBody.shape(player);
            if (second instanceof Player other && PlayerBody.active(other)) {
                return body.touches(PlayerBody.shape(other), other.position().subtract(player.position()));
            }
            return body.touches(second.getBoundingBox().move(-player.getX(), -player.getY(), -player.getZ()));
        }
        return !(second instanceof Player other) || !PlayerBody.active(other) || touching(other, first);
    }

    public static AABB searchBox(Player player) {
        return PlayerBody.shape(player).bounds().move(player.position());
    }

    public static AABB pushArea(Player player) {
        var area = searchBox(player);
        return player.level().players().size() > 1 ? area.inflate(PlayerBody.REACH) : area;
    }

    public static @Nullable EntityHitResult nearest(@Nullable EntityHitResult vanilla, Entity source, AABB area, Predicate<Entity> filter,
                                                    Vec3 start, Vec3 end, double distance, float margin, boolean pick) {
        var players = source.level().getEntitiesOfClass(Player.class, area.inflate(PlayerBody.REACH),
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

    public static boolean canAttack(ServerPlayer attacker, Player target) {
        var eye = attacker.getEyePosition();
        var ray = MeleeInput.attackRay(attacker, target, eye);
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
