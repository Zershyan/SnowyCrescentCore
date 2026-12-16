package io.zershyan.sccore.compat.yes_steve_model.client;

import com.elfmcys.ysm.geckolib3.geo.GeoRenderData;
import com.elfmcys.ysm.geckolib3.geo.render.built.GeoModel;
import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.api.animation.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.client.PlayerPose;
import net.minecraft.client.player.AbstractClientPlayer;
import org.joml.Matrix4f;
import org.joml.Vector3fc;

import java.util.Map;
import java.util.WeakHashMap;

public final class YsmPose {
    private static final Map<GeoModel, Joint[]> JOINTS = new WeakHashMap<>();

    public static void capture(AbstractClientPlayer player, GeoRenderData data, PoseStack stack, int light) {
        var ctx = data.ctx;
        if (!ctx.level() || ctx.irisShadow() || ctx.inventory() || ctx.paperDoll() || ctx.offScreen() || ctx.firstPersonMod()) return;
        PlayerPoseFrames.capture(player, stack, light, PlayerPose.Backend.YSM, sink -> {
            var state = data.modelState;
            if (!state.isValid()) return;
            var model = state.getModel();
            var bones = model.sortedBones();
            var poses = state.getNativeState().getBonePoses();
            if (poses.getBoneCount() != bones.size()) return;
            var joints = JOINTS.computeIfAbsent(model, YsmPose::joints);
            var matrix = new Matrix4f();
            for (int i = 0; i < bones.size(); i++) {
                var bone = bones.get(i);
                poses.getPose(i, matrix);
                toPivot(stack.last().pose(), matrix, bone.pivot());
                sink.add(bone.name(), joints[i], matrix);
            }
        });
    }

    // 原生矩阵已含父链。与 YSM 定位器一样移到支点，再将局部轴转回原版模型方向。
    static void toPivot(Matrix4f base, Matrix4f bone, Vector3fc pivot) {
        base.mulAffine(bone, bone);
        bone.translate(pivot.x() / 16, pivot.y() / 16, pivot.z() / 16).scale(-1, -1, 1);
    }

    private static Joint[] joints(GeoModel model) {
        var bones = model.sortedBones();
        var result = new Joint[bones.size()];
        boolean hasRoot = false;
        for (int i = 0; i < bones.size(); i++) {
            result[i] = YsmRig.joint(YsmRig.normalized(bones.get(i).name()));
            if (result[i] == Joint.ROOT) hasRoot = true;
        }
        if (!hasRoot) {
            for (int i = 0; i < bones.size(); i++) {
                if (YsmRig.normalized(bones.get(i).name()).equals("root")) result[i] = Joint.ROOT;
            }
        }
        return result;
    }
}
