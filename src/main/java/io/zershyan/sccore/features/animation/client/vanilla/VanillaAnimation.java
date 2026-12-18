package io.zershyan.sccore.features.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.zershyan.sccore.features.animation.client.AnimationClient;
import io.zershyan.sccore.api.animation.client.PlayerPoseApi.BoneSink;
import io.zershyan.sccore.features.animation.client.vanilla.VanillaRig.Limb;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.pose.JointPose;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import org.jetbrains.annotations.Nullable;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

public final class VanillaAnimation {
    enum Parts { FULL, NO_HEAD, TORSO_AND_LEGS }

    private static final ThreadLocal<VanillaAnimation> CURRENT = new ThreadLocal<>();
    private final PlayerModel<?> player;
    private final JointPose pose;
    private final Parts parts;

    VanillaAnimation(PlayerModel<?> player, JointPose pose, Parts parts) {
        this.player = player;
        this.pose = pose;
        this.parts = parts;
    }

    public static @Nullable VanillaAnimation current() {
        return CURRENT.get();
    }

    public static void render(@Nullable AbstractClientPlayer actor, @Nullable PlayerModel<?> model, float partial, Runnable draw) {
        var sampled = actor != null && model != null ? AnimationClient.sample(actor, partial) : null;
        withFrame(sampled == null || model == null ? null : new VanillaAnimation(model, sampled, Parts.FULL), draw);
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

    public JointPose pose() { return pose; }

    public void root(PoseStack stack) {
        VanillaRig.rotate(stack, pose, ROOT, 0, VanillaRig.HIP, 1);
    }

    void head(PoseStack stack) {
        VanillaRig.upperBody(stack, pose, true);
        transform(player.head, HEAD, stack, () -> player.head.translateAndRotate(stack));
    }

    public boolean draw(HumanoidModel<?> model, PoseStack stack, VertexConsumer out, int light, int overlay, int color) {
        if (model != player && !(model instanceof HumanoidArmorModel<?>)) return false;
        visit(model, stack, (name, part, limb) -> {
            if (limb != null && !part.skipDraw && (pose.has(limb.middle) || pose.has(limb.end))) {
                var mesh = SegmentedMesh.of(part, limb == Limb.BODY);
                if (!mesh.vertices().isEmpty()) {
                    part.translateAndRotate(stack);
                    mesh.draw(limb, pose, stack, out, light, overlay, color);
                    return;
                }
            }
            part.render(stack, out, light, overlay, color);
        });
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

    @FunctionalInterface
    interface PartVisitor {
        void visit(String name, ModelPart part, @Nullable Limb limb);
    }

    void collect(PoseStack stack, BoneSink sink) {
        var snapshot = new VanillaPose(player, pose, stack, sink);
        snapshot.pivot(ROOT, 0, VanillaRig.HIP);
        visit(player, stack, snapshot);
    }

    private void visit(HumanoidModel<?> model, PoseStack stack, PartVisitor visitor) {
        if (parts == Parts.FULL) {
            part(stack, visitor, "head", model.head, null);
            part(stack, visitor, "hat", model.hat, null);
        }
        part(stack, visitor, "body", model.body, Limb.BODY);
        if (parts != Parts.TORSO_AND_LEGS) {
            part(stack, visitor, "left_arm", model.leftArm, Limb.ARM_L);
            part(stack, visitor, "right_arm", model.rightArm, Limb.ARM_R);
        }
        part(stack, visitor, "left_leg", model.leftLeg, Limb.LEG_L);
        part(stack, visitor, "right_leg", model.rightLeg, Limb.LEG_R);
        if (model != player) return;
        part(stack, visitor, "jacket", player.jacket, Limb.BODY);
        if (parts != Parts.TORSO_AND_LEGS) {
            part(stack, visitor, "left_sleeve", player.leftSleeve, Limb.ARM_L);
            part(stack, visitor, "right_sleeve", player.rightSleeve, Limb.ARM_R);
        }
        part(stack, visitor, "left_pants", player.leftPants, Limb.LEG_L);
        part(stack, visitor, "right_pants", player.rightPants, Limb.LEG_R);
    }

    private void part(PoseStack stack, PartVisitor visitor, String name, ModelPart part, @Nullable Limb limb) {
        if (!part.visible) return;
        stack.pushPose();
        try {
            if (limb == Limb.BODY) {
                VanillaRig.upperBody(stack, pose, false);
                visitor.visit(name, part, limb);
            } else {
                if (limb == null || limb == Limb.ARM_L || limb == Limb.ARM_R) VanillaRig.upperBody(stack, pose, true);
                transform(part, limb == null ? HEAD : limb.base, stack, () -> visitor.visit(name, part, limb));
            }
        } finally {
            stack.popPose();
        }
    }
}
