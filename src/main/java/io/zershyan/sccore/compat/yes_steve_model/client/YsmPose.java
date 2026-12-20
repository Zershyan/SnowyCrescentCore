package io.zershyan.sccore.compat.yes_steve_model.client;

import com.elfmcys.ysm.geckolib3.geo.GeoRenderData;
import com.elfmcys.ysm.geckolib3.geo.render.built.GeoBone;
import com.elfmcys.ysm.geckolib3.geo.render.built.GeoModel;
import com.elfmcys.ysm.geckolib3.model.AnimatedGeoBone;
import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.compat.yes_steve_model.YsmBones;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.client.PlayerPose;
import io.zershyan.sccore.api.animation.client.PlayerPoseApi;
import io.zershyan.sccore.features.animation.JointTransform;
import net.minecraft.client.player.AbstractClientPlayer;
import org.joml.Matrix4f;
import org.joml.Vector3fc;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

public final class YsmPose {
    private static final Map<GeoModel, Layout> LAYOUTS = new WeakHashMap<>();

    record Layout(Joint[] joints, BitSet head, BitSet arms, int eye, float eyeHeight) {
        boolean visible(int index, boolean drawHands) {
            return !head.get(index) && (drawHands || !arms.get(index));
        }

        boolean withoutArms(List<AnimatedGeoBone> bones, BooleanSupplier extract) {
            var changed = new BitSet();
            try {
                for (int i = arms.nextSetBit(0); i >= 0; i = arms.nextSetBit(i + 1)) {
                    var bone = bones.get(i);
                    if (bone.areCubesHidden()) continue;
                    changed.set(i);
                    bone.setHidden(true, bone.areChildrenHidden());
                }
                return extract.getAsBoolean();
            } finally {
                for (int i = changed.nextSetBit(0); i >= 0; i = changed.nextSetBit(i + 1)) {
                    var bone = bones.get(i);
                    bone.setHidden(false, bone.areChildrenHidden());
                }
            }
        }
    }

    public static void capture(AbstractClientPlayer player, GeoRenderData data, PoseStack stack, int light) {
        var ctx = data.ctx;
        var firstPerson = YsmFirstPerson.onDrawn(data);
        if (ctx.irisShadow() || ctx.inventory() || ctx.paperDoll() || ctx.offScreen()) return;
        if (firstPerson == null && (!ctx.level() || ctx.firstPersonMod())) return;
        PlayerPoseApi.capture(player, stack, light, PlayerPose.Backend.YSM, sink -> {
            var state = data.modelState;
            if (!state.isValid()) return;
            var model = state.getModel();
            var bones = model.sortedBones();
            var poses = state.getNativeState().getBonePoses();
            if (poses.getBoneCount() != bones.size()) return;
            var layout = layout(model);
            var matrix = new Matrix4f();
            for (int i = 0; i < bones.size(); i++) {
                if (firstPerson != null && !layout.visible(i, firstPerson.drawsHands())) continue;
                var bone = bones.get(i);
                poses.getPose(i, matrix);
                toPivot(stack.last().pose(), matrix, bone.pivot());
                sink.add(bone.name(), layout.joints[i], matrix);
            }
        });
    }

    // 原生矩阵已含父链。与 YSM 定位器一样移到支点，再将局部轴转回原版模型方向。
    static void toPivot(Matrix4f base, Matrix4f bone, Vector3fc pivot) {
        base.mulAffine(bone, bone);
        bone.translate(pivot.x() / 16, pivot.y() / 16, pivot.z() / 16).scale(-1, -1, 1);
    }

    static Layout layout(GeoModel model) {
        return LAYOUTS.computeIfAbsent(model, key -> layout(key.sortedBones()));
    }

    static Layout layout(List<GeoBone> bones) {
        var joints = new Joint[bones.size()];
        var head = new BitSet();
        var arms = new BitSet();
        var indices = new HashMap<String, Integer>();
        boolean hasRoot = false;
        int locator = -1, skull = -1, allHead = -1;
        for (int i = 0; i < bones.size(); i++) {
            var bone = bones.get(i);
            var name = YsmBones.normalized(bone.name());
            joints[i] = YsmBones.joint(name);
            if (name.equals("viewlocator")) locator = i;
            if (joints[i] == Joint.HEAD) skull = i;
            if (name.equals("allhead")) allHead = i;
            if (joints[i] == Joint.ROOT) hasRoot = true;
            // YSM 的绘制顺序中父骨先于子骨，头发、帽子和袖子继承父级过滤。
            var parent = indices.get(bone.parent());
            if (joints[i] == Joint.HEAD || name.equals("allhead") || parent != null && head.get(parent)) head.set(i);
            if (joints[i] == Joint.LEFT_ARM || joints[i] == Joint.RIGHT_ARM || parent != null && arms.get(parent)) arms.set(i);
            indices.put(bone.name(), i);
        }
        if (!hasRoot) {
            for (int i = 0; i < bones.size(); i++) {
                if (YsmBones.normalized(bones.get(i).name()).equals("root")) joints[i] = Joint.ROOT;
            }
        }
        int pivot = skull >= 0 ? skull : allHead;
        if (pivot < 0) return new Layout(joints, head, arms, locator, 0);
        // 定位器只提供头骨内的眼高，不能用它的前移或独立动画把相机拉离头骨。
        float height = JointTransform.EYE;
        if (locator >= 0 && head.get(locator)) {
            float local = bones.get(locator).pivot().y() - bones.get(pivot).pivot().y();
            if (local > 0 && Float.isFinite(local)) height = local;
        }
        return new Layout(joints, head, arms, pivot, height);
    }
}
