package io.zershyan.sccore.features.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.features.animation.AnimationPose;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import org.joml.Vector3f;

import static io.zershyan.sccore.features.animation.AnimationChecks.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;

public final class VanillaChecks {
    public static void run() {
        FirstPersonChecks.run();
        VanillaPoseChecks.run();
        for (boolean slim : new boolean[]{true, false}) {
            var model = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot();
            check(SegmentedMesh.of(model.getChild("body"), true).vertices().size() == 72, "躯干面片数");
            for (String side : new String[]{"right", "left"}) {
                var mesh = SegmentedMesh.of(model.getChild(side + "_arm"), false);
                near(mesh.center(), (slim ? 0.5 : 1) * (side.equals("left") ? 1 : -1));
                check(mesh.vertices().size() == 120, "手臂面片数");
                check(SegmentedMesh.of(model.getChild(side + "_sleeve"), false).vertices().size() == 120, "袖套未切分");
                for (int ring : new int[]{1, 3}) {
                    var seam = mesh.vertices().stream().filter(v -> v.ring() == ring).toList();
                    check(seam.size() == 16 && seam.stream().distinct().count() == 8, "相邻面环的顶点及 UV 不连续");
                    for (var vertex : seam) near(vertex.v() * 64, (side.equals("left") ? 52 : 20) + (ring == 1 ? 6 : 10));
                }
            }
        }
        var armor = LayerDefinition.create(HumanoidModel.createMesh(new CubeDeformation(1), 0), 64, 32).bakeRoot();
        check(SegmentedMesh.of(armor.getChild("left_leg"), false).vertices().size() == 120, "镜像护腿未切分");
        var pose = new AnimationPose();
        pose.blend(AnimationClip.builder(10).key(RIGHT_FOREARM, PITCH, 0, -90).key(RIGHT_HAND, ROLL, 0, 45).build(), 0, 1);
        var matrices = VanillaRig.segments(new PoseStack(), pose, VanillaRig.Limb.ARM_R, -1, -2);
        var wrist = matrices[4].pose().transformPosition(-1f / 16, 8f / 16, 0, new Vector3f());
        near(wrist.y, 4f / 16);
        near(wrist.z, -4f / 16);
        near(matrices[1].transformNormal(0, 1, 0, new Vector3f()).z, -Math.sqrt(0.5));
        var torso = new AnimationPose();
        torso.blend(AnimationClip.builder(10).key(WAIST, PITCH, 0, 90).key(CHEST, PITCH, 0, -90).build(), 0, 1);
        var stack = new PoseStack();
        VanillaRig.upperBody(stack, torso, true);
        var neck = stack.last().pose().transformPosition(0, 0, 0, new Vector3f());
        near(neck.y, 6f / 16);
        near(neck.z, -6f / 16);
        var leg = new AnimationPose();
        leg.blend(AnimationClip.builder(10).key(LEFT_SHIN, PITCH, 0, 90).key(LEFT_FOOT, PITCH, 0, -90).build(), 0, 1);
        var foot = VanillaRig.segments(new PoseStack(), leg, VanillaRig.Limb.LEG_L, 0, 0)[4];
        var toe = foot.pose().transformPosition(0, 12f / 16, 0, new Vector3f());
        near(toe.y, 8f / 16);
        near(toe.z, 4f / 16);
    }
}
