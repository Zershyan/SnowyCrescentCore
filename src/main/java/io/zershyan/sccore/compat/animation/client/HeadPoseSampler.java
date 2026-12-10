package io.zershyan.sccore.compat.animation.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.firstPerson.FirstPersonMode;
import dev.kosmx.playerAnim.core.util.MathHelper;
import dev.kosmx.playerAnim.core.util.Vec3f;
import dev.kosmx.playerAnim.impl.Helper;
import dev.kosmx.playerAnim.impl.IAnimatedPlayer;
import dev.kosmx.playerAnim.impl.animation.AnimationApplier;
import dev.kosmx.playerAnim.impl.animation.IBendHelper;
import io.zershyan.sccore.util.mixin.playeranimator.client.IMixinPlayerRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

final class HeadPoseSampler {
    private static final double ROOT_PIVOT_Y = 0.7;
    private static final float MODEL_ORIGIN_Y = -1.501f;
    private static final float DET_EPSILON = 1.0e-6f;
    private static final float PROBE_RAD = 0.25f;
    private static final Vec3f UNIT_SCALE = new Vec3f(1f, 1f, 1f);
    private static final Vec3f PROBE_ROT = new Vec3f(PROBE_RAD, PROBE_RAD, PROBE_RAD);

    private final PoseStack poses = new PoseStack();
    private final HumanoidModel<LocalPlayer> model = new HumanoidModel<>(
            LayerDefinition.create(HumanoidModel.createMesh(CubeDeformation.NONE, 0f), 64, 32).bakeRoot()
    );

    @Nullable Sample sample(Camera camera, LocalPlayer player, float partialTick, boolean hasDisplayedTransform) {
        if (!(player instanceof IAnimatedPlayer animatedPlayer)) return null;
        AnimationApplier animation = animatedPlayer.playerAnimator_getAnimation();
        boolean active = animation.isActive();
        if (!active && !hasDisplayedTransform) return null;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)
                || !(renderer instanceof IMixinPlayerRenderer modelTransforms)) return null;

        boolean previousPass = FirstPersonMode.isFirstPersonPass();
        if (previousPass) FirstPersonMode.setFirstPersonPass(false);
        try {
            return sample(camera, player, renderer, modelTransforms, animation, active, partialTick);
        } finally {
            if (previousPass) FirstPersonMode.setFirstPersonPass(true);
        }
    }

    private @Nullable Sample sample(Camera camera, LocalPlayer player, PlayerRenderer renderer,
                                    IMixinPlayerRenderer modelTransforms, AnimationApplier animation,
                                    boolean active, float partialTick) {
        Entity vehicle = player.getVehicle();
        boolean riding = player.isPassenger() && vehicle != null && vehicle.shouldRiderSit();
        float headYaw = player.getViewYRot(partialTick);
        float bodyYaw = bodyYaw(player, vehicle, riding, headYaw, partialTick);
        float relativeYaw = Mth.wrapDegrees(headYaw - bodyYaw);
        float headPitch = player.getViewXRot(partialTick);
        boolean upsideDown = LivingEntityRenderer.isEntityUpsideDown(player);
        float age = player.tickCount + partialTick;

        poses.setIdentity();
        Vec3 renderOffset = renderer.getRenderOffset(player, partialTick);
        poses.translate(renderOffset.x, renderOffset.y, renderOffset.z);
        float scale = player.getScale();
        poses.scale(scale, scale, scale);
        modelTransforms.sccore$setupRotations(player, poses, age, bodyYaw, partialTick, scale);
        Matrix4f animatedRoot = new Matrix4f(poses.last().pose());

        Matrix4f vanillaRoot;
        if (active) {
            Matrix4f rootAnim = rootAnimation(animation);
            if (!rootAnim.isFinite() || Math.abs(rootAnim.determinant3x3()) < DET_EPSILON) return null;
            // Player Animator 在 setupRotations 末尾追加根部动画，右乘其逆即可还原同帧原版姿态。
            vanillaRoot = new Matrix4f(animatedRoot).mul(rootAnim.invertAffine());
        } else {
            vanillaRoot = new Matrix4f(animatedRoot);
        }

        poses.setIdentity();
        poses.scale(-1f, -1f, 1f);
        modelTransforms.sccore$scale(player, poses, partialTick);
        poses.translate(0f, MODEL_ORIGIN_Y, 0f);
        Matrix4f modelSpace = poses.last().pose();

        Matrix4f referenceBody = new Matrix4f(vanillaRoot).mul(modelSpace);
        Quaternionf qBodyRef = HeadCameraTransform.headRotation(referenceBody);
        if (qBodyRef == null) return null;

        ModelPart head = prepareHead(player, riding, age, upsideDown ? -relativeYaw : relativeYaw,
                upsideDown ? -headPitch : headPitch, partialTick);
        Vec3f refPos = new Vec3f(head.x, head.y, head.z);
        Vec3f refRot = new Vec3f(
                MathHelper.clampToRadian(head.xRot),
                MathHelper.clampToRadian(head.yRot),
                MathHelper.clampToRadian(head.zRot)
        );

        Quaternionf qRefHeadLocal = HeadCameraTransform.headLocalToCamera(refRot.getX(), refRot.getY(), refRot.getZ());
        Quaternionf qRefWorld = new Quaternionf(qBodyRef).mul(qRefHeadLocal).normalize();
        Quaternionf viewCorrection = new Quaternionf(qRefWorld).conjugate().mul(camera.rotation()).normalize();
        Quaternionf bodyYawQuat = new Quaternionf().rotationY((float) Math.toRadians(180f - bodyYaw));
        FrameContext context = new FrameContext(
                bodyYawQuat,
                qBodyRef,
                new Vector3f(refRot.getX(), refRot.getY(), refRot.getZ()),
                viewCorrection
        );

        if (!active) {
            return new Sample(context, HeadCameraTransform.IDENTITY);
        }

        Matrix4f animatedBody = new Matrix4f(animatedRoot).mul(modelSpace);
        if (Helper.isBendEnabled()) {
            poses.setIdentity();
            IBendHelper.rotateMatrixStack(poses, animation.getBend("body"));
            animatedBody.mul(poses.last().pose());
        }

        Quaternionf qBodyAnim = HeadCameraTransform.headRotation(animatedBody);
        if (qBodyAnim == null) return new Sample(context, HeadCameraTransform.IDENTITY);
        Quaternionf bodyRotation = new Quaternionf(qBodyRef).conjugate().mul(qBodyAnim).normalize();

        Vec3f animPos = animation.get3DTransform("head", TransformType.POSITION, refPos);
        Vec3f animScale = animation.get3DTransform("head", TransformType.SCALE, UNIT_SCALE);
        Vec3f zeroRot = animation.get3DTransform("head", TransformType.ROTATION, Vec3f.ZERO);
        Vec3f probeRot = animation.get3DTransform("head", TransformType.ROTATION, PROBE_ROT);
        Vec3f actualRot = animation.get3DTransform("head", TransformType.ROTATION, refRot);

        float kx = HeadCameraTransform.clampUnit(HeadCameraTransform.wrapRadians(probeRot.getX() - zeroRot.getX()) / PROBE_RAD);
        float ky = HeadCameraTransform.clampUnit(HeadCameraTransform.wrapRadians(probeRot.getY() - zeroRot.getY()) / PROBE_RAD);
        float kz = HeadCameraTransform.clampUnit(HeadCameraTransform.wrapRadians(probeRot.getZ() - zeroRot.getZ()) / PROBE_RAD);

        float bx = HeadCameraTransform.wrapRadians(actualRot.getX() - kx * refRot.getX());
        float by = HeadCameraTransform.wrapRadians(actualRot.getY() - ky * refRot.getY());
        float bz = HeadCameraTransform.wrapRadians(actualRot.getZ() - kz * refRot.getZ());

        // 在未受鼠标转头影响的颈部局部空间定位眼位，避免锁头动画或挥手动画中晃动鼠标导致相机位置漂移。
        Matrix4f referenceNeck = new Matrix4f(referenceBody).translate(refPos.getX() / 16f, refPos.getY() / 16f, refPos.getZ() / 16f);
        if (!referenceNeck.isFinite() || Math.abs(referenceNeck.determinant3x3()) < DET_EPSILON) {
            return new Sample(context, HeadCameraTransform.IDENTITY);
        }
        Vector3f eye = relativeEye(camera, player, partialTick);
        Vector3f localEye = referenceNeck.invertAffine(new Matrix4f()).transformPosition(eye, new Vector3f());

        Matrix4f animatedHeadCenter = new Matrix4f(animatedBody)
                .translate(animPos.getX() / 16f, animPos.getY() / 16f, animPos.getZ() / 16f)
                .rotateZYX(zeroRot.getZ(), zeroRot.getY(), zeroRot.getX())
                .scale(animScale.getX(), animScale.getY(), animScale.getZ());
        Vector3f worldOffset = animatedHeadCenter.transformPosition(localEye, new Vector3f()).sub(eye);
        Vector3f bodyOffset = new Vector3f(worldOffset).rotate(new Quaternionf(bodyYawQuat).conjugate());

        Vector3f headRotationOffset = new Vector3f(bx, by, bz);
        Vector3f headMouseWeight = new Vector3f(kx, ky, kz);
        if (!HeadCameraTransform.isFinite(bodyOffset) || !HeadCameraTransform.isFinite(bodyRotation)
                || !HeadCameraTransform.isFinite(headRotationOffset) || !HeadCameraTransform.isFinite(headMouseWeight)) {
            return new Sample(context, HeadCameraTransform.IDENTITY);
        }

        return new Sample(context, new HeadCameraTransform(bodyOffset, bodyRotation, headRotationOffset, headMouseWeight));
    }

    private static Matrix4f rootAnimation(AnimationApplier animation) {
        Vec3f scale = animation.get3DTransform("body", TransformType.SCALE, UNIT_SCALE);
        Vec3f offset = animation.get3DTransform("body", TransformType.POSITION, Vec3f.ZERO);
        Vec3f rotation = animation.get3DTransform("body", TransformType.ROTATION, Vec3f.ZERO);
        return new Matrix4f().scaling(scale.getX(), scale.getY(), scale.getZ())
                .translate(offset.getX(), (float) (offset.getY() + ROOT_PIVOT_Y), offset.getZ())
                .rotateZYX(rotation.getZ(), rotation.getY(), rotation.getX())
                .translate(0f, (float) -ROOT_PIVOT_Y, 0f);
    }

    private ModelPart prepareHead(LocalPlayer player, boolean riding, float age, float yaw, float pitch, float partialTick) {
        model.head.setPos(0f, 0f, 0f);
        model.head.zRot = 0f;
        model.head.xScale = ModelPart.DEFAULT_SCALE;
        model.head.yScale = ModelPart.DEFAULT_SCALE;
        model.head.zScale = ModelPart.DEFAULT_SCALE;
        model.attackTime = player.getAttackAnim(partialTick);
        model.riding = riding;
        model.young = player.isBaby();
        model.crouching = player.isCrouching();
        float walkSpeed = riding ? 0f : Math.min(player.walkAnimation.speed(partialTick), 1f);
        float walkPosition = riding ? 0f : player.walkAnimation.position(partialTick);
        if (model.young) walkPosition *= 3f;
        model.prepareMobModel(player, walkPosition, walkSpeed, partialTick);
        model.setupAnim(player, walkPosition, walkSpeed, age, yaw, pitch);
        return model.head;
    }

    private static float bodyYaw(LocalPlayer player, Entity vehicle, boolean riding, float headYaw, float partialTick) {
        if (riding && vehicle instanceof LivingEntity mount) {
            float mountYaw = Mth.rotLerp(partialTick, mount.yBodyRotO, mount.yBodyRot);
            float difference = Math.clamp(Mth.wrapDegrees(headYaw - mountYaw), -85f, 85f);
            return headYaw - difference + (difference * difference > 2500f ? difference * 0.2f : 0f);
        }
        return Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
    }

    private static Vector3f relativeEye(Camera camera, LocalPlayer player, double partialTick) {
        Vec3 eye = camera.getPosition();
        // 与 Camera#setup 保持一致使用 xo/yo/zo，避免传送 absMoveTo 时因 xOld 未同步产生瞬移残差。
        return new Vector3f(
                (float) (eye.x - Mth.lerp(partialTick, player.xo, player.getX())),
                (float) (eye.y - Mth.lerp(partialTick, player.yo, player.getY())),
                (float) (eye.z - Mth.lerp(partialTick, player.zo, player.getZ()))
        );
    }

    record FrameContext(
            Quaternionfc bodyYaw,
            Quaternionfc bodyReference,
            Vector3fc headReferenceRad,
            Quaternionfc viewCorrection
    ) {}

    record Sample(FrameContext context, HeadCameraTransform target) {}
}
