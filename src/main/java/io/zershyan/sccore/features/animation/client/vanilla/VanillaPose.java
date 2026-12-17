package io.zershyan.sccore.features.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.api.animation.client.PlayerPoseApi.BoneSink;
import io.zershyan.sccore.features.animation.client.vanilla.VanillaRig.Limb;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.api.animation.client.PlayerPose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

public final class VanillaPose implements VanillaAnimation.PartVisitor {
    private static final JointPose REST = new AnimationPose();
    private final PlayerModel<?> model;
    private final JointPose pose;
    private final PoseStack stack;
    private final BoneSink sink;
    private final Matrix4f pivot = new Matrix4f();

    VanillaPose(PlayerModel<?> model, JointPose pose, PoseStack stack, BoneSink sink) {
        this.model = model;
        this.pose = pose;
        this.stack = stack;
        this.sink = sink;
    }

    public static void capture(AbstractClientPlayer player, PlayerModel<?> model, PoseStack stack, int light,
                               @Nullable VanillaAnimation animation) {
        PlayerPoseFrames.capture(player, stack, light, PlayerPose.Backend.VANILLA, sink -> {
            var frame = animation == null ? new VanillaAnimation(model, REST, VanillaAnimation.Parts.FULL) : animation;
            frame.collect(stack, sink);
        });
    }

    void pivot(Joint joint, float x, float y) {
        sink.add(null, joint, stack.last().pose().translate(x / 16, y / 16, 0, pivot));
    }

    @Override
    public void visit(String name, ModelPart part, @Nullable Limb limb) {
        part.translateAndRotate(stack);
        children(part);
        if (part.skipDraw) return;
        boolean primary = part == model.body || part == model.leftArm || part == model.rightArm
                || part == model.leftLeg || part == model.rightLeg;
        Joint joint = part == model.head ? HEAD : null;
        if (primary && limb != null && limb != Limb.BODY) joint = limb.base;
        sink.add(name, joint, stack.last().pose());
        if (!primary || limb == null) return;
        if (limb == Limb.BODY) pivot(WAIST, 0, VanillaRig.HIP);
        var mesh = SegmentedMesh.of(part, limb == Limb.BODY);
        if (mesh.vertices().isEmpty()) return;
        hinge(limb.middle, mesh.center(), mesh.top() + VanillaRig.MIDDLE);
        if (limb != Limb.BODY) hinge(limb.end, mesh.center(), mesh.top() + VanillaRig.END);
    }

    private void hinge(Joint joint, float x, float y) {
        VanillaRig.rotate(stack, pose, joint, x, y, 1);
        pivot(joint, x, y);
    }

    private void children(ModelPart parent) {
        for (var entry : parent.children.entrySet()) {
            var child = entry.getValue();
            if (!child.visible) continue;
            stack.pushPose();
            try {
                child.translateAndRotate(stack);
                sink.add(entry.getKey(), null, stack.last().pose());
                children(child);
            } finally {
                stack.popPose();
            }
        }
    }
}
