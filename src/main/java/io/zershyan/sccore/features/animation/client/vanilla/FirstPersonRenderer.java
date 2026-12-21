package io.zershyan.sccore.features.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.features.animation.client.AnimationClient;
import io.zershyan.sccore.compat.SCCCompatFactory;
import io.zershyan.sccore.features.hitbox.client.ClientBody;
import io.zershyan.sccore.handler.client.FirstPersonHandler;
import net.minecraft.client.Camera;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/** 眼位、交互框和身体绘制共用本帧姿态。 */
public final class FirstPersonRenderer extends PlayerRenderer {
    public interface ModelFrame {
        @Nullable Vec3 eye();
        boolean draw(LocalPlayer player, float partial, PoseStack stack, MultiBufferSource buffers, int light);
    }
    private static final AnimationPose REST = new AnimationPose();
    private static final float RESPONSE_TICKS = 1.5f;
    private final AnimationPose displayed = new AnimationPose();
    private final VanillaAnimation animation = new VanillaAnimation(model, displayed, VanillaAnimation.Parts.NO_HEAD);
    private final VanillaAnimation readingMap = new VanillaAnimation(model, displayed, VanillaAnimation.Parts.TORSO_AND_LEGS);
    private final PoseStack body = new PoseStack();
    private final Matrix4f reference = new Matrix4f();
    private @Nullable LocalPlayer owner;
    private @Nullable HeadCameraTransform previous;
    private final HeadCameraTransform.Crouch crouch = new HeadCameraTransform.Crouch();
    private @Nullable ModelFrame custom;
    private float initialYaw = Float.NaN;
    private boolean drawHands;
    private Vec3 origin = Vec3.ZERO;

    public FirstPersonRenderer(EntityRendererProvider.Context context, boolean slim) {
        super(context, slim);
        // 不经过 LivingEntityRenderer.render 时也要清除幼体默认值，否则护甲会绕开部件过滤。
        model.young = false;
        layers.removeIf(layer -> !(layer instanceof HumanoidArmorLayer<?, ?, ?> || layer instanceof PlayerItemInHandLayer<?, ?>));
    }

    public void reset() {
        owner = null;
        previous = null;
        custom = null;
        initialYaw = Float.NaN;
        crouch.reset();
        displayed.approach(REST, 1);
    }

    public float prepareBody(LocalPlayer player, float partial, float frameTicks, boolean sourcePass) {
        if (player != owner) reset();
        owner = player;
        origin = player.getPosition(partial);
        var sample = AnimationClient.sample(player, partial);
        displayed.approach(sample == null ? REST : sample, (float) -Math.expm1(-frameTicks / RESPONSE_TICKS));
        drawHands = !player.isHolding(stack -> stack.getItem() instanceof MapItem);
        custom = SCCCompatFactory.YSM.firstPerson(player, partial, drawHands, displayed, sourcePass);
        float bodyYaw = prepareModel(player, partial);
        if (!sourcePass && custom == null) {
            ClientBody.capture(player, model, new Matrix4f(body.last().pose()), displayed);
        }
        body.pushPose();
        try {
            model.head.translateAndRotate(body);
            reference.set(body.last().pose());
        } finally {
            body.popPose();
        }
        animation.root(body);
        return bodyYaw;
    }

    public @Nullable FirstPersonHandler.View prepare(LocalPlayer player, Camera camera, float partial, float frameTicks, boolean sourcePass) {
        float bodyYaw = prepareBody(player, partial, frameTicks, sourcePass);
        body.pushPose();
        try {
            animation.head(body);
            var head = body.last().pose();
            var eye = custom == null ? null : custom.eye();
            if (eye == null) eye = new Vec3(HeadCameraTransform.eye(head));
            if (!Double.isFinite(eye.lengthSqr()) || eye.lengthSqr() > Mth.square(16 * player.getScale())) return null;
            float start = Float.isNaN(initialYaw) ? bodyYaw : initialYaw;
            float turn = Mth.wrapDegrees(bodyYaw - start) * Mth.DEG_TO_RAD;
            var rotation = HeadCameraTransform.rotation(reference, head, camera.rotation(), turn);
            if (!rotation.isFinite()) return null;
            if (!sourcePass) {
                initialYaw = displayed.isEmpty() ? Float.NaN : start;
                eye = crouch.apply(eye, player.isCrouching(), frameTicks);
            }
            var position = clip(player, camera.getPosition(), origin.add(eye));
            var base = new HeadCameraTransform(camera.getYRot(), camera.getXRot(), camera.getRoll());
            var angles = displayed.isEmpty() ? base : HeadCameraTransform.from(rotation, previous == null ? base : previous);
            if (!sourcePass) previous = angles;
            return new FirstPersonHandler.View(position, angles.yaw(), angles.pitch(), angles.roll());
        } finally {
            body.popPose();
        }
    }

    private float prepareModel(LocalPlayer player, float partial) {
        var vehicle = player.getVehicle();
        model.riding = vehicle != null && vehicle.shouldRiderSit();
        setModelProperties(player);
        model.attackTime = getAttackAnim(player, partial);
        float headYaw = player.getViewYRot(partial);
        float bodyYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        if (model.riding && vehicle instanceof LivingEntity mount) {
            float mountYaw = Mth.rotLerp(partial, mount.yBodyRotO, mount.yBodyRot);
            float difference = Math.clamp(Mth.wrapDegrees(headYaw - mountYaw), -85f, 85f);
            bodyYaw = headYaw - difference + (Math.abs(difference) > 50 ? difference * 0.2f : 0);
        }
        float age = getBob(player, partial);
        var offset = getRenderOffset(player, partial);
        float scale = player.getScale();
        body.setIdentity();
        body.translate(offset.x, offset.y, offset.z);
        body.scale(scale, scale, scale);
        setupRotations(player, body, age, bodyYaw, partial, scale);
        body.scale(-1, -1, 1);
        scale(player, body, partial);
        body.translate(0, -1.501f, 0);
        float walk = model.riding ? 0 : player.walkAnimation.position(partial);
        float speed = model.riding ? 0 : Math.min(player.walkAnimation.speed(partial), 1);
        float sign = isEntityUpsideDown(player) ? -1 : 1;
        model.prepareMobModel(player, walk, speed, partial);
        model.setupAnim(player, walk, speed, age, sign * Mth.wrapDegrees(headYaw - bodyYaw), sign * player.getViewXRot(partial));
        return bodyYaw;
    }

    public static Vec3 clip(LocalPlayer player, Vec3 start, Vec3 end) {
        var hit = player.level().clip(new ClipContext(start, end, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.MISS) return end;
        var offset = hit.getLocation().subtract(start);
        return start.add(offset.normalize().scale(Math.max(0, offset.length() - 0.1)));
    }

    public boolean drawBody(LocalPlayer player, Camera camera, PoseStack stack, MultiBufferSource buffers) {
        if (owner != player) return false;
        var offset = origin.subtract(camera.getPosition());
        stack.pushPose();
        try {
            stack.translate(offset.x, offset.y, offset.z);
            float partial = camera.getPartialTickTime();
            int light = getPackedLightCoords(player, partial);
            if (custom != null) return custom.draw(player, partial, stack, buffers, light);

            stack.mulPose(body.last().pose());
            var vertices = buffers.getBuffer(model.renderType(getTextureLocation(player)));
            var frame = drawHands ? animation : readingMap;
            VanillaPose.capture(player, model, stack, light, frame);
            frame.draw(model, stack, vertices, light, getOverlayCoords(player, 0), -1);
            VanillaAnimation.withFrame(frame, () -> {
                for (var layer : layers) {
                    if (layer instanceof HumanoidArmorLayer<?, ?, ?> && !hasStandardArmor(player)) continue;
                    if (layer instanceof PlayerItemInHandLayer<?, ?> && !drawHands) continue;
                    layer.render(stack, buffers, light, player, 0, 0, partial, getBob(player, partial), 0, 0);
                }
            });
            return drawHands;
        } finally {
            stack.popPose();
        }
    }

    // 自定义护甲可能绕开人形部件过滤，导致头盔遮住镜头。
    private static boolean hasStandardArmor(LocalPlayer player) {
        boolean equipped = false;
        for (var item : player.getArmorSlots()) {
            if (!(item.getItem() instanceof ArmorItem)) continue;
            if (IClientItemExtensions.of(item) != IClientItemExtensions.DEFAULT) return false;
            equipped = true;
        }
        return equipped;
    }
}
