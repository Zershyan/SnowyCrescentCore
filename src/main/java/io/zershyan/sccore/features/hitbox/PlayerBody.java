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
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/** 附着于单个玩家的短期快照。客户端按帧更新，服务端仅在实际查询时更新。 */
public final class PlayerBody {
    public record Sample(Object model, BodyShape shape) {}
    public static final JointPose REST = new AnimationPose();
    static final double REACH = 4;
    private static Function<Player, Sample> client = player -> vanilla(player, REST, false);
    final MeleeInput melee = new MeleeInput();
    @Nullable InteractionRay.Pending aim;
    @Nullable EntityObstacle.Sweep sweep;
    private @Nullable Level level;
    private @Nullable BodyShape current;
    private @Nullable AnimationLayers layers;
    private @Nullable AnimationLayers localLayers;
    private long tick = -1;
    private @Nullable Boolean slim;
    private boolean rendered;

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

    public static BodyShape shape(Player player) {
        var body = player.getData(SCCAttachments.BODY);
        var synced = player.getExistingDataOrNull(SCCAttachments.SYNCED);
        long tick = player.level().getGameTime();
        if (body.current != null && body.level == player.level() && body.layers == synced
                && (!player.level().isClientSide || body.localLayers == player.getExistingDataOrNull(SCCAttachments.LOCAL))
                && (body.tick == tick || body.rendered && body.tick == tick - 1)) return body.current;
        return body.update(player, body.sample(player, synced), false);
    }

    public static void onTeleport(Player player) {
        var body = player.removeData(SCCAttachments.BODY);
        if (body != null && player instanceof ServerPlayer server) body.melee.cancelUse(server);
    }

    public static void invalidateShape(ServerPlayer player) {
        var body = player.getExistingDataOrNull(SCCAttachments.BODY);
        if (body != null) body.current = null;
    }

    public static void render(Player player, Sample sample) {
        player.getData(SCCAttachments.BODY).update(player, sample, true);
    }

    private BodyShape update(Player player, Sample sample, boolean drawing) {
        level = player.level();
        tick = level.getGameTime();
        layers = player.getExistingDataOrNull(SCCAttachments.SYNCED);
        localLayers = level.isClientSide ? player.getExistingDataOrNull(SCCAttachments.LOCAL) : null;
        rendered = drawing;
        current = withinBounds(sample.shape.bounds()) ? sample.shape : vanilla(player, REST, sample.model == VanillaBody.model(true)).shape;
        return current;
    }

    private static boolean withinBounds(AABB box) {
        return box.minX >= -REACH && box.minY >= -REACH && box.minZ >= -REACH
                && box.maxX <= REACH && box.maxY <= REACH && box.maxZ <= REACH;
    }
}
