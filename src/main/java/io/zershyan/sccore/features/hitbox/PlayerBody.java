package io.zershyan.sccore.features.hitbox;

import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.compat.SCCCompatFactory;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.registry.attachment.AnimationLayers;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** 附着于单个玩家的短期快照。客户端按帧更新，服务端仅在实际查询时更新。 */
public final class PlayerBody {
    public record Sample(Object model, BodyShape shape) {}
    public static final JointPose REST = new AnimationPose();
    static final double REACH = 4;
    private static final int MAX_OBSTACLES = 128;
    private static Function<Player, Sample> client = player -> vanilla(player, REST, false);
    final MeleeInput melee = new MeleeInput();
    @Nullable InteractionRay.Pending aim;
    private @Nullable Level level;
    private @Nullable Sample safe;
    private @Nullable AnimationLayers layers;
    private @Nullable AnimationLayers localLayers;
    private Vec3 origin = Vec3.ZERO;
    private long tick = -1;
    private @Nullable Boolean slim;
    private boolean rendered, poseRejected;

    public static void installClient(Function<Player, Sample> sampler) { client = sampler; }

    public static boolean active(Player player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.noPhysics
                && !player.isSleeping() && player.getScale() > 0 && player.getScale() <= 2;
    }

    public static Sample vanilla(Player player, JointPose pose, boolean slim) {
        var model = VanillaBody.model(slim);
        return new Sample(model, model.sample(player, pose));
    }

    private Sample sample(Player player, @Nullable AnimationLayers layers) {
        if (player.level().isClientSide) return client.apply(player);
        JointPose pose = REST;
        if (player instanceof ServerPlayer server) {
            if (layers != null && !layers.entries().isEmpty()) {
                var animation = new AnimationPose();
                animation.sampleLayers(AnimationMovementHandler.clips(server), layers, AnimationLayers.EMPTY, player.level().getGameTime(), 0);
                animation.look(player, 1);
                pose = animation;
            }
            var ysm = SCCCompatFactory.YSM.body(server, pose);
            if (ysm != null) return ysm;
        }
        if (slim == null) {
            var session = player instanceof ServerPlayer server ? server.server.getSessionService() : null;
            var skin = session == null ? null : session.getTextures(player.getGameProfile()).skin();
            slim = skin == null ? Math.floorMod(player.getUUID().hashCode(), 18) < 9 : "slim".equals(skin.getMetadata("model"));
        }
        return vanilla(player, pose, slim);
    }

    private boolean matches(Player player, @Nullable AnimationLayers synced) {
        return level == player.level() && layers == synced
                && (!player.level().isClientSide || localLayers == player.getExistingDataOrNull(SCCAttachments.LOCAL))
                && origin.distanceToSqr(player.position()) < 4;
    }

    public static BodyShape shape(Player player) {
        var body = player.getData(SCCAttachments.BODY);
        var synced = player.getExistingDataOrNull(SCCAttachments.SYNCED);
        if (body.safe != null && body.matches(player, synced)
                && (body.tick == player.level().getGameTime() || body.rendered && body.tick == player.level().getGameTime() - 1)) {
            return body.safe.shape;
        }
        return body.update(player, body.sample(player, synced), player.position(), false);
    }

    public static @Nullable Vec3 cachedOffset(Player player, Object model, boolean distant) {
        var state = player.getExistingDataOrNull(SCCAttachments.BODY);
        if (state == null || !state.rendered || state.poseRejected || state.tick != player.level().getGameTime()
                || !state.matches(player, player.getExistingDataOrNull(SCCAttachments.SYNCED))) return null;
        var frame = state.safe;
        if (frame == null || frame.model != model || !distant && frame.shape.boxes().size() <= 64) return null;
        return frame.shape.offset();
    }

    public static Vec3 render(Player player, Sample sample, Vec3 position) {
        var body = player.getData(SCCAttachments.BODY);
        var result = body.update(player, sample, position, true);
        if (!body.poseRejected) return result.offset();
        return result.bounds().getCenter().subtract(sample.shape.bounds().getCenter());
    }

    private BodyShape update(Player player, Sample next, Vec3 position, boolean drawing) {
        var previous = safe;
        if (level != player.level() || previous == null || previous.model != next.model || tick < player.level().getGameTime() - 2
                || origin.distanceToSqr(position) > 16) previous = null;
        var before = previous == null ? null : previous.shape.move(origin.subtract(position));
        level = player.level();
        origin = position;
        tick = player.level().getGameTime();
        layers = player.getExistingDataOrNull(SCCAttachments.SYNCED);
        localLayers = player.level().isClientSide ? player.getExistingDataOrNull(SCCAttachments.LOCAL) : null;
        rendered = drawing;
        boolean local = drawing && player.isLocalPlayer();
        var fitted = fit(player, position, before, next.shape, local);
        poseRejected = fitted == null;
        if (fitted != null) {
            safe = new Sample(next.model, fitted);
        } else if (previous != null) {
            // before 是扫掠起点；回退必须保留相对脚点的姿态，否则身体会留在原地。
            safe = previous;
        } else {
            var rest = vanilla(player, REST, next.model == VanillaBody.model(true));
            var fallback = fit(player, position, null, rest.shape, local);
            safe = fallback == null ? rest : new Sample(rest.model, fallback);
        }
        return safe.shape;
    }

    private static @Nullable BodyShape fit(Player player, Vec3 position, @Nullable BodyShape before, BodyShape wanted, boolean local) {
        if (!withinBounds(wanted.bounds())) return null;
        var area = wanted.bounds();
        if (before == null) {
            var core = player.getBoundingBox().move(-player.getX(), -player.getY(), -player.getZ());
            if (!area.intersects(core)) before = wanted.move(core.getCenter().subtract(area.getCenter()));
        }
        if (before != null) area = area.minmax(before.bounds()).inflate(before.arcPadding(wanted));
        var search = area.inflate(0.35);
        for (int pass = 0; pass < 2; pass++) {
            var walls = obstacles(player, position, search, false);
            if (walls == null) return null;
            var solver = new ContactSolver(walls, local ? 4096 : 1024);
            var result = solver.fit(before, wanted, local ? 4 : 2, REACH);
            if (result == null || !withinBounds(result.bounds())) return null;
            var box = result.bounds();
            if (box.minX >= search.minX && box.minY >= search.minY && box.minZ >= search.minZ
                    && box.maxX <= search.maxX && box.maxY <= search.maxY && box.maxZ <= search.maxZ) return result;
            // 推出超出候选区时，连同新经过的方块重新扫掠，不能只检查终点。
            search = search.minmax(box.inflate(0.35));
        }
        return null;
    }

    private static boolean withinBounds(AABB box) {
        return box.minX >= -REACH && box.minY >= -REACH && box.minZ >= -REACH
                && box.maxX <= REACH && box.maxY <= REACH && box.maxZ <= REACH;
    }

    private static @Nullable List<AABB> obstacles(Player player, Vec3 position, AABB area, boolean entities) {
        if (area.getXsize() * area.getYsize() * area.getZsize() > 512 || area.getSize() > 12) return null;
        var world = area.move(position);
        var result = new ArrayList<AABB>();
        for (var shape : player.level().getBlockCollisions(player, world)) {
            shape.forAllBoxes((x1, y1, z1, x2, y2, z2) -> {
                if (result.size() <= MAX_OBSTACLES) result.add(new AABB(x1 - position.x, y1 - position.y, z1 - position.z,
                        x2 - position.x, y2 - position.y, z2 - position.z));
            });
            if (result.size() > MAX_OBSTACLES) return null;
        }
        if (entities) {
            for (var shape : player.level().getEntityCollisions(player, world)) {
                for (var box : shape.toAabbs()) {
                    if (result.size() >= MAX_OBSTACLES) return null;
                    result.add(box.move(-position.x, -position.y, -position.z));
                }
            }
        }
        return result;
    }

    public static Vec3 collide(Player player, Vec3 vanilla) {
        if (player.isPassenger()) return vanilla;
        var shape = shape(player);
        var core = player.getBoundingBox().move(-player.getX(), -player.getY(), -player.getZ());
        var walls = obstacles(player, player.position(), shape.bounds().minmax(core).expandTowards(vanilla), true);
        if (walls == null) return Vec3.ZERO;
        var solver = new ContactSolver(walls, 2048);
        if (walls.stream().anyMatch(core::intersects)) {
            var center = core.getCenter();
            var box = OrientedBox.cube(center.x, center.y, center.z, core.getXsize() / 2, core.getYsize() / 2, core.getZsize() / 2);
            var anchor = new BodyShape(List.of(box));
            var recovery = recover(player, anchor, solver);
            if (recovery != null) return recovery;
            vanilla = solver.slide(anchor, vanilla);
        }
        return solver.slide(shape, vanilla);
    }

    private static @Nullable Vec3 recover(Player player, BodyShape anchor, ContactSolver solver) {
        var clear = solver.fit(null, anchor, 0, 0.75);
        if (clear == null || clear.offset().lengthSqr() < 1e-12) return null;
        return canOccupy(player, player.getBoundingBox().move(clear.offset())) ? clear.offset() : null;
    }

    public static boolean canOccupy(Player player, AABB destination) {
        return player.level().getWorldBorder().isWithinBounds(destination) && player.level().noCollision(player, destination);
    }

    public static boolean supported(Player player) {
        if (!active(player)) return false;
        var shape = shape(player);
        var probe = new Vec3(0, -0.002, 0);
        var walls = obstacles(player, player.position(), shape.bounds().expandTowards(probe), false);
        return walls != null && new ContactSolver(walls, 1024).slide(shape, probe).y > probe.y;
    }
}
