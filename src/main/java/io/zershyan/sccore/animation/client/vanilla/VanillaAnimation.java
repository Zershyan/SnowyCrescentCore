package io.zershyan.sccore.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.zershyan.sccore.animation.client.AnimationClient;
import io.zershyan.sccore.animation.client.vanilla.VanillaRig.Limb;
import io.zershyan.sccore.api.animation.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.JointPose;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import org.jetbrains.annotations.Nullable;

import static io.zershyan.sccore.api.animation.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.AnimationClip.Joint.*;

public final class VanillaAnimation {
    private static final ThreadLocal<VanillaAnimation> CURRENT = new ThreadLocal<>();
    private final PlayerModel<?> player;
    private final JointPose pose;
    private final boolean firstPerson;

    VanillaAnimation(PlayerModel<?> player, JointPose pose, boolean firstPerson) {
        this.player = player;
        this.pose = pose;
        this.firstPerson = firstPerson;
    }

    public static @Nullable VanillaAnimation current() {
        return CURRENT.get();
    }

    public static void render(@Nullable AbstractClientPlayer actor, @Nullable PlayerModel<?> model, float partial, Runnable draw) {
        var sampled = actor != null && model != null ? AnimationClient.sample(actor, partial) : null;
        withFrame(sampled == null || model == null ? null : new VanillaAnimation(model, sampled, false), draw);
    }

    static void withFrame(@Nullable VanillaAnimation frame, Runnable draw) {
        var previous = CURRENT.get();
        if (previous == null && frame == null) {
            draw.run();
            return;
        }
        try {
            if (frame != null) CURRENT.set(frame);
            else CURRENT.remove();
            draw.run();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    public void root(PoseStack stack) {
        VanillaRig.rotate(stack, pose, ROOT, 0, VanillaRig.HIP, 1);
    }

    void head(PoseStack stack) {
        VanillaRig.upperBody(stack, pose, true);
        transform(player.head, HEAD, stack, () -> player.head.translateAndRotate(stack));
    }

    public boolean draw(HumanoidModel<?> model, PoseStack stack, VertexConsumer out, int light, int overlay, int color) {
        if (model != player && !(model instanceof HumanoidArmorModel<?>)) return false;
        var pass = new Pass(stack, out, light, overlay, color);
        if (!firstPerson) {
            pass.head(model.head);
            pass.head(model.hat);
        }
        pass.part(model.body, Limb.BODY);
        if (!firstPerson) {
            pass.part(model.leftArm, Limb.ARM_L);
            pass.part(model.rightArm, Limb.ARM_R);
        }
        pass.part(model.leftLeg, Limb.LEG_L);
        pass.part(model.rightLeg, Limb.LEG_R);
        if (model == player) {
            pass.part(player.jacket, Limb.BODY);
            if (!firstPerson) {
                pass.part(player.leftSleeve, Limb.ARM_L);
                pass.part(player.rightSleeve, Limb.ARM_R);
            }
            pass.part(player.leftPants, Limb.LEG_L);
            pass.part(player.rightPants, Limb.LEG_R);
        }
        return true;
    }

    public boolean hand(PlayerModel<?> model, HumanoidArm side, PoseStack stack, boolean slim) {
        if (player != model) return false;
        boolean left = side == HumanoidArm.LEFT;
        var arm = left ? player.leftArm : player.rightArm;
        var limb = left ? Limb.ARM_L : Limb.ARM_R;
        VanillaRig.upperBody(stack, pose, true);
        if (slim) stack.translate((left ? -0.5f : 0.5f) / 16, 0, 0);
        transform(arm, limb.base, stack, () -> arm.translateAndRotate(stack));
        var mesh = SegmentedMesh.of(arm, false);
        if (!mesh.vertices().isEmpty()) {
            VanillaRig.rotate(stack, pose, limb.middle, mesh.center(), mesh.top() + VanillaRig.MIDDLE, 1);
            VanillaRig.rotate(stack, pose, limb.end, mesh.center(), mesh.top() + VanillaRig.END, 1);
        }
        return true;
    }

    private void transform(ModelPart part, Joint joint, PoseStack stack, Runnable draw) {
        if (!pose.has(joint)) {
            draw.run();
            return;
        }
        float pitch = part.xRot, yaw = part.yRot, roll = part.zRot;
        try {
            stack.translate(pose.resolve(joint, X, 0) / 16, pose.resolve(joint, Y, 0) / 16, pose.resolve(joint, Z, 0) / 16);
            part.setRotation(pose.resolve(joint, PITCH, pitch), pose.resolve(joint, YAW, yaw), pose.resolve(joint, ROLL, roll));
            draw.run();
        } finally {
            part.setRotation(pitch, yaw, roll);
        }
    }

    private final class Pass {
        private final PoseStack stack;
        private final VertexConsumer out;
        private final int light, overlay, color;

        private Pass(PoseStack stack, VertexConsumer out, int light, int overlay, int color) {
            this.stack = stack;
            this.out = out;
            this.light = light;
            this.overlay = overlay;
            this.color = color;
        }

        void head(ModelPart part) {
            if (!part.visible) return;
            stack.pushPose();
            try {
                VanillaRig.upperBody(stack, pose, true);
                transform(part, HEAD, stack, () -> part.render(stack, out, light, overlay, color));
            } finally {
                stack.popPose();
            }
        }

        void part(ModelPart part, Limb limb) {
            if (!part.visible) return;
            stack.pushPose();
            try {
                if (limb == Limb.BODY) {
                    VanillaRig.upperBody(stack, pose, false);
                    segment(part, limb);
                } else {
                    if (limb == Limb.ARM_L || limb == Limb.ARM_R) VanillaRig.upperBody(stack, pose, true);
                    transform(part, limb.base, stack, () -> segment(part, limb));
                }
            } finally {
                stack.popPose();
            }
        }

        private void segment(ModelPart part, Limb limb) {
            if (!part.skipDraw && (pose.has(limb.middle) || pose.has(limb.end))) {
                var mesh = SegmentedMesh.of(part, limb == Limb.BODY);
                if (!mesh.vertices().isEmpty()) {
                    part.translateAndRotate(stack);
                    mesh.draw(limb, pose, stack, out, light, overlay, color);
                    return;
                }
            }
            part.render(stack, out, light, overlay, color);
        }
    }
}
