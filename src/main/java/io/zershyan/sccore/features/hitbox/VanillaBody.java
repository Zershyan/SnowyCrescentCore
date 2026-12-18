package io.zershyan.sccore.features.hitbox;

import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.pose.JointPose;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.UseAnim;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;
import static io.zershyan.sccore.features.animation.JointTransform.*;

public final class VanillaBody {
    public record Part(float x, float y, float z, float pitch, float yaw, float roll) {
        private Matrix4f transform(Matrix4f parent, JointPose pose, Joint joint) {
            if (joint == WAIST) return new Matrix4f(parent).translate(x / 16, y / 16, z / 16).rotateZYX(roll, yaw, pitch);
            return new Matrix4f(parent).translate(pose.resolve(joint, X, 0) / 16, pose.resolve(joint, Y, 0) / 16, pose.resolve(joint, Z, 0) / 16)
                    .translate(x / 16, y / 16, z / 16)
                    .rotateZYX(pose.resolve(joint, ROLL, roll), pose.resolve(joint, YAW, yaw), pose.resolve(joint, PITCH, pitch));
        }
    }

    private static final VanillaBody WIDE = new VanillaBody(false), SLIM = new VanillaBody(true);
    private final OrientedBox head = OrientedBox.cube(0, -0.25, 0, 0.25, 0.25, 0.25);
    private final List<OrientedBox> torso, left, right, leg;
    private final float armCenter;

    private VanillaBody(boolean slim) {
        armCenter = slim ? 0.5f : 1;
        float armWidth = slim ? 3 : 4;
        torso = slices(0, 8, 0, 5.5, 6.5, 12);
        leg = slices(0, 4, 0, 5.5, 6.5, 9.5, 10.5, 12);
        left = slices(armCenter, armWidth, -2, 3.5, 4.5, 7.5, 8.5, 10);
        right = slices(-armCenter, armWidth, -2, 3.5, 4.5, 7.5, 8.5, 10);
    }

    public static VanillaBody model(boolean slim) { return slim ? SLIM : WIDE; }

    private static List<OrientedBox> slices(float x, float width, double... cuts) {
        var result = new ArrayList<OrientedBox>();
        for (int i = 1; i < cuts.length; i++) {
            result.add(OrientedBox.cube(x / 16, (cuts[i] + cuts[i - 1]) / 32, 0, width / 32, (cuts[i] - cuts[i - 1]) / 32, 0.125));
        }
        return List.copyOf(result);
    }

    public BodyShape create(Matrix4f root, JointPose pose, Part skull, Part body, Part leftArm, Part rightArm, Part leftLeg, Part rightLeg) {
        var boxes = new ArrayList<OrientedBox>(24);
        apply(root, pose, ROOT, 0, HIP, 1);
        var upper = new Matrix4f(root);
        apply(upper, pose, WAIST, 0, HIP, 1);
        var waist = body.transform(upper, pose, WAIST);
        boxes.add(torso.get(2).transform(waist));
        hinge(boxes, torso, waist, pose, CHEST, 0, MIDDLE, 1, 0);
        apply(upper, pose, CHEST, 0, MIDDLE, 1);
        boxes.add(head.transform(skull.transform(upper, pose, HEAD)));
        limb(boxes, left, leftArm.transform(upper, pose, LEFT_ARM), pose, LEFT_FOREARM, LEFT_HAND, armCenter, -2);
        limb(boxes, right, rightArm.transform(upper, pose, RIGHT_ARM), pose, RIGHT_FOREARM, RIGHT_HAND, -armCenter, -2);
        limb(boxes, leg, leftLeg.transform(root, pose, LEFT_LEG), pose, LEFT_SHIN, LEFT_FOOT, 0, 0);
        limb(boxes, leg, rightLeg.transform(root, pose, RIGHT_LEG), pose, RIGHT_SHIN, RIGHT_FOOT, 0, 0);
        return new BodyShape(boxes);
    }

    private static void limb(List<OrientedBox> boxes, List<OrientedBox> parts, Matrix4f matrix, JointPose pose,
                             Joint middle, Joint end, float x, float top) {
        boxes.add(parts.getFirst().transform(matrix));
        hinge(boxes, parts, matrix, pose, middle, x, top + MIDDLE, 1, 2);
        hinge(boxes, parts, matrix, pose, end, x, top + END, 3, 4);
    }

    private static void hinge(List<OrientedBox> boxes, List<OrientedBox> parts, Matrix4f matrix, JointPose pose,
                              Joint joint, float x, float y, int seam, int distal) {
        var half = pose.has(joint) ? new Matrix4f(matrix) : matrix;
        apply(half, pose, joint, x, y, 0.5f);
        boxes.add(parts.get(seam).transform(half));
        apply(matrix, pose, joint, x, y, 1);
        boxes.add(parts.get(distal).transform(matrix));
    }

    public static Matrix4f base(Player player) {
        float size = player.getScale();
        var root = new Matrix4f().translation(0, player.isCrouching() ? -size / 8 : 0, 0)
                .scale(size).rotateY((180 - player.yBodyRot) * Mth.DEG_TO_RAD);
        float swim = player.getSwimAmount(1);
        if (player.isFallFlying()) {
            float factor = Math.min(1, Mth.square(player.getFallFlyingTicks() + 1f) / 100);
            root.rotateX((-90 - player.getXRot()) * factor * Mth.DEG_TO_RAD);
        } else if (swim > 0) {
            root.rotateX((-90 - (player.isInWater() ? player.getXRot() : 0)) * swim * Mth.DEG_TO_RAD);
            if (player.isVisuallySwimming()) root.translate(0, -1, 0.3f);
        }
        return root;
    }

    BodyShape sample(Player player, JointPose pose) {
        boolean crouch = player.isCrouching(), sitting = player.isPassenger();
        float walk = sitting ? 0 : Mth.cos(player.walkAnimation.position() * 0.6662f) * Math.min(1, player.walkAnimation.speed());
        float legY = crouch ? 12.2f : 12, legZ = crouch ? 4 : 0;
        float look = player.isVisuallySwimming() || player.isFallFlying() ? -Mth.PI / 4 : player.getXRot() * Mth.DEG_TO_RAD;
        var skull = new Part(0, crouch ? 4.2f : 0, 0, look, Mth.wrapDegrees(player.yHeadRot - player.yBodyRot) * Mth.DEG_TO_RAD, 0);
        var striking = player.swingingArm == InteractionHand.OFF_HAND ? player.getMainArm().getOpposite() : player.getMainArm();
        float swing = player.getAttackAnim(1);
        float twist = swing > 0 ? Mth.sin(Mth.sqrt(swing) * 2 * Mth.PI) * (striking == HumanoidArm.LEFT ? -0.2f : 0.2f) : 0;
        var root = base(player).scale(-0.9375f, -0.9375f, 0.9375f).translate(0, -1.501f, 0);
        return create(root, pose, skull,
                new Part(0, crouch ? 3.2f : 0, 0, crouch ? 0.5f : 0, twist, 0),
                arm(player, skull, HumanoidArm.LEFT, walk, twist, striking == HumanoidArm.LEFT ? swing : 0),
                arm(player, skull, HumanoidArm.RIGHT, -walk, twist, striking == HumanoidArm.RIGHT ? swing : 0),
                new Part(1.9f, legY, legZ, sitting ? -1.4137f : -walk * 1.4f, sitting ? -0.314f : -0.005f, sitting ? -0.0785f : -0.005f),
                new Part(-1.9f, legY, legZ, sitting ? -1.4137f : walk * 1.4f, sitting ? 0.314f : 0.005f, sitting ? 0.0785f : 0.005f));
    }

    private static Part arm(Player player, Part head, HumanoidArm side, float walk, float twist, float swing) {
        boolean left = side == HumanoidArm.LEFT;
        int sign = left ? 1 : -1;
        var hand = player.getMainArm() == side ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        float pitch = walk - (player.isPassenger() ? Mth.PI / 5 : 0), yaw = 0;
        var use = player.isUsingItem() ? player.getUseItem().getUseAnimation() : UseAnim.NONE;
        if (use == UseAnim.BOW) {
            pitch = head.pitch - Mth.PI / 2;
            yaw = head.yaw + sign * (player.getUsedItemHand() == hand ? 0.1f : 0.5f);
        } else if (!player.getItemInHand(hand).isEmpty() && (!player.isUsingItem() || player.getUsedItemHand() == hand)) {
            pitch *= 0.5f;
            if (use == UseAnim.BLOCK) {
                pitch += Math.clamp(head.pitch, -1.3963f, 0.4363f) - 0.9425f;
                yaw = sign * Mth.PI / 6 + Math.clamp(head.yaw, -Mth.PI / 6, Mth.PI / 6);
            } else pitch -= use == UseAnim.SPEAR ? Mth.PI : Mth.PI / 10;
        }
        float roll = -sign * (Mth.cos(player.tickCount * 0.09f) + 1) * 0.05f;
        pitch += (left ? twist : 0) + (player.isCrouching() ? 0.4f : 0) - sign * Mth.sin(player.tickCount * 0.067f) * 0.05f;
        if (swing > 0) {
            float wave = Mth.sin(swing * Mth.PI);
            pitch -= Mth.sin((1 - Mth.square(Mth.square(1 - swing))) * Mth.PI) * 1.2f + wave * (0.7f - head.pitch) * 0.75f;
            yaw += 2 * twist;
            roll -= wave * 0.4f;
        }
        return new Part(sign * 5 * Mth.cos(twist), player.isCrouching() ? 5.2f : 2, -sign * 5 * Mth.sin(twist), pitch, yaw + twist, roll);
    }
}
