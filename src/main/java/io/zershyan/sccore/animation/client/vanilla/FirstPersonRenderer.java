package io.zershyan.sccore.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.animation.AnimationPose;
import io.zershyan.sccore.animation.client.AnimationClient;
import net.minecraft.client.Camera;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/** 独立的玩家模型只准备一次，同帧相机和身体共用姿态，不修改世界、物品栏或手部的模型。 */
final class FirstPersonRenderer extends PlayerRenderer {
    private static final AnimationPose REST = new AnimationPose();
    private static final float RESPONSE_TICKS = 1.5f;
    private final AnimationPose displayed = new AnimationPose();
    private final VanillaAnimation animation = new VanillaAnimation(model, displayed, true);
    private final PoseStack body = new PoseStack();
    private final Matrix4f reference = new Matrix4f();
    private @Nullable LocalPlayer owner;
    private @Nullable HeadCameraTransform previous;
    private Vec3 origin = Vec3.ZERO;

    FirstPersonRenderer(EntityRendererProvider.Context context) {
        // 两种皮肤只有手臂不同；手臂与持物始终由原版第一人称通道绘制。
        super(context, false);
        // 不经过 LivingEntityRenderer.render 时也要清除幼体默认值，否则护甲会绕开部件过滤。
        model.young = false;
        layers.removeIf(layer -> !(layer instanceof HumanoidArmorLayer<?, ?, ?>));
    }

    void reset() {
        owner = null;
        previous = null;
        displayed.approach(REST, 1);
    }

    @Nullable FirstPersonHandler.View prepare(LocalPlayer player, Camera camera, float partial, float frameTicks) {
        if (player != owner) reset();
        owner = player;
        origin = player.getPosition(partial);
        var sample = AnimationClient.sample(player, partial);
        displayed.approach(sample == null ? REST : sample, (float) -Math.expm1(-frameTicks / RESPONSE_TICKS));
        prepareModel(player, partial);
        body.pushPose();
        try {
            model.head.translateAndRotate(body);
            reference.set(body.last().pose());
        } finally {
            body.popPose();
        }
        animation.root(body);
        body.pushPose();
        try {
            animation.head(body);
            var head = body.last().pose();
            var eye = HeadCameraTransform.eye(head);
            var rotation = HeadCameraTransform.rotation(reference, head, camera.rotation());
            if (!eye.isFinite() || !rotation.isFinite() || eye.lengthSquared() > Mth.square(4 * player.getScale())) return null;
            var position = clip(player, camera.getPosition(), origin.add(eye.x, eye.y, eye.z));
            var base = new HeadCameraTransform(camera.getYRot(), camera.getXRot(), camera.getRoll());
            previous = displayed.isEmpty() ? base : HeadCameraTransform.from(rotation, previous == null ? base : previous);
            return new FirstPersonHandler.View(position, previous.yaw(), previous.pitch(), previous.roll());
        } finally {
            body.popPose();
        }
    }

    private void prepareModel(LocalPlayer player, float partial) {
        var vehicle = player.getVehicle();
        model.riding = vehicle != null && vehicle.shouldRiderSit();
        model.crouching = player.isCrouching();
        model.attackTime = getAttackAnim(player, partial);
        model.jacket.visible = player.isModelPartShown(PlayerModelPart.JACKET);
        model.leftPants.visible = player.isModelPartShown(PlayerModelPart.LEFT_PANTS_LEG);
        model.rightPants.visible = player.isModelPartShown(PlayerModelPart.RIGHT_PANTS_LEG);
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
    }

    private static Vec3 clip(LocalPlayer player, Vec3 start, Vec3 end) {
        var hit = player.level().clip(new ClipContext(start, end, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.MISS) return end;
        var offset = hit.getLocation().subtract(start);
        return start.add(offset.normalize().scale(Math.max(0, offset.length() - 0.1)));
    }

    void drawBody(LocalPlayer player, Camera camera, PoseStack stack, MultiBufferSource buffers) {
        if (owner != player) return;
        var offset = origin.subtract(camera.getPosition());
        stack.pushPose();
        try {
            stack.translate(offset.x, offset.y, offset.z);
            stack.mulPose(body.last().pose());
            var vertices = buffers.getBuffer(model.renderType(getTextureLocation(player)));
            int light = getPackedLightCoords(player, camera.getPartialTickTime());
            VanillaPose.capture(player, model, stack, light, animation);
            animation.draw(model, stack, vertices, light, getOverlayCoords(player, 0), -1);
            if (hasStandardArmor(player)) {
                float partial = camera.getPartialTickTime();
                VanillaAnimation.withFrame(animation, () -> {
                    for (var layer : layers) {
                        layer.render(stack, buffers, light, player, 0, 0, partial, getBob(player, partial), 0, 0);
                    }
                });
            }
        } finally {
            stack.popPose();
        }
    }

    // 自定义护甲可能绕开人形部件过滤，不能让它的头盔或手臂挡住第一人称。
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
