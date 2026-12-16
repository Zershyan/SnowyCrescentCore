package io.zershyan.sccore.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.animation.AnimationPose;
import io.zershyan.sccore.api.animation.AnimationClip;
import io.zershyan.sccore.api.animation.AnimationClip.Joint;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import org.joml.Matrix4f;

import java.util.EnumMap;
import java.util.HashMap;

import static io.zershyan.sccore.animation.AnimationChecks.*;
import static io.zershyan.sccore.api.animation.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.AnimationClip.Joint.*;

final class VanillaPoseChecks {
    static void run() {
        for (boolean slim : new boolean[]{false, true}) verify(slim);
    }

    private static void verify(boolean slim) {
        var definition = PlayerModel.createMesh(CubeDeformation.NONE, slim);
        var parent = definition.getRoot().getChild("head").addOrReplaceChild("band", CubeListBuilder.create(),
                PartPose.offsetAndRotation(0, -8, 0, 0, 0.4f, 0));
        parent.addOrReplaceChild("ear", CubeListBuilder.create(), PartPose.offset(3, -1, 0));
        var root = LayerDefinition.create(definition, 64, 64).bakeRoot();
        var model = new PlayerModel<>(root, slim);
        model.head.xScale = 0.75f;
        model.head.yScale = 1.25f;
        model.head.yRot = 0.2f;
        model.head.xRot = -0.7f;
        var stack = new PoseStack();
        stack.translate(2, -0.5f, 1);
        stack.scale(-0.9375f, -0.9375f, 0.9375f);
        var pose = new AnimationPose();
        var frame = new VanillaAnimation(model, pose, false);
        var named = new HashMap<String, Matrix4f>();
        frame.collect(stack, (name, joint, matrix) -> {
            if (name != null) named.put(name, new Matrix4f(matrix));
        });
        var expected = new Matrix4f(stack.last().pose()).rotateY(0.2f).rotateX(-0.7f).scale(0.75f, 1.25f, 1)
                .translate(0, -0.5f, 0).rotateY(0.4f).translate(3 / 16f, -1 / 16f, 0);
        check(named.get("ear").equals(expected, 1e-5f), "空挂点未继承原版父级旋转和缩放");
        pose.blend(AnimationClip.builder(4).key(ROOT, ROLL, 0, 30).key(WAIST, YAW, 0, 25).key(CHEST, PITCH, 0, 15)
                .key(HEAD, PITCH, 0, 5).key(RIGHT_FOREARM, PITCH, 0, -90).key(RIGHT_HAND, ROLL, 0, 25).build(), 0, 1);
        frame.root(stack);
        var base = new Matrix4f(stack.last().pose());
        var joints = new EnumMap<Joint, Matrix4f>(Joint.class);
        frame.collect(stack, (name, joint, matrix) -> {
            if (joint != null) check(joints.put(joint, new Matrix4f(matrix)) == null, "外层重复写入关节");
        });
        check(joints.size() == Joint.values().length && stack.clear() && stack.last().pose().equals(base), "关节不全或污染主栈");
        near(model.head.xRot, -0.7);
        stack.pushPose();
        frame.head(stack);
        check(joints.get(HEAD).equals(stack.last().pose(), 1e-6f), "挂点与头部绘制不一致");
        stack.popPose();
        stack.pushPose();
        VanillaRig.upperBody(stack, pose, true);
        model.rightArm.translateAndRotate(stack);
        float center = slim ? -0.5f : -1;
        var segments = VanillaRig.segments(stack, pose, VanillaRig.Limb.ARM_R, center, -2);
        var wrist = new Matrix4f(segments[4].pose()).translate(center / 16, 0.5f, 0);
        check(joints.get(RIGHT_HAND).equals(wrist, 1e-6f), "手腕与实际分段不一致");
        stack.popPose();
        model.head.getChild("band").visible = false;
        frame.collect(stack, (name, joint, matrix) -> check(!"ear".equals(name), "隐藏父级仍提供挂点"));
        model.head.getChild("band").visible = true;
        model.head.skipDraw = true;
        frame.collect(stack, (name, joint, matrix) -> check(joint != HEAD, "跳过绘制时仍提供头部"));
        model.head.skipDraw = false;
        joints.clear();
        new VanillaAnimation(model, pose, true).collect(stack, (name, joint, matrix) -> {
            if (joint != null) joints.put(joint, new Matrix4f(matrix));
            check(!"ear".equals(name) && !"hat".equals(name), "第一人称泄漏头部子件");
        });
        check(!joints.containsKey(HEAD) && !joints.containsKey(RIGHT_HAND) && joints.containsKey(LEFT_FOOT), "第一人称过滤异常");
    }
}
