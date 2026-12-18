package io.zershyan.sccore.features.hitbox.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.compat.SCCCompatFactory;
import io.zershyan.sccore.features.animation.client.AnimationClient;
import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.VanillaBody;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

public final class ClientBody {
    public static PlayerBody.Sample sample(Player player) {
        if (!(player instanceof AbstractClientPlayer actor)) return PlayerBody.vanilla(player, PlayerBody.REST, false);
        var animation = AnimationClient.sample(actor, 0);
        var pose = animation == null ? PlayerBody.REST : animation;
        var ysm = SCCCompatFactory.YSM.clientBody(actor, pose);
        return ysm == null ? PlayerBody.vanilla(player, pose, slim(actor)) : ysm;
    }

    public static void prepare(AbstractClientPlayer player, PlayerModel<?> model, PoseStack stack, JointPose pose, float partial) {
        if (!PlayerPoseFrames.drawing(player, stack) || !PlayerBody.active(player)) return;
        var position = player.getPosition(partial);
        if (reuse(player, VanillaBody.model(slim(player)), position, stack)) return;
        var base = local(stack, position);
        var shift = fit(player, model, base, pose, position);
        translate(stack, shift);
    }

    public static boolean reuse(AbstractClientPlayer player, Object model, Vec3 position, PoseStack stack) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        boolean distant = !player.isLocalPlayer() && camera.distanceToSqr(position) > 32 * 32;
        var offset = PlayerBody.cachedOffset(player, model, distant);
        if (offset == null) return false;
        translate(stack, offset);
        return true;
    }

    public static Vec3 fit(AbstractClientPlayer player, PlayerModel<?> model, Matrix4f root, JointPose pose, Vec3 position) {
        var rig = VanillaBody.model(slim(player));
        var shape = rig.create(root, pose, part(model.head), part(model.body), part(model.leftArm), part(model.rightArm),
                part(model.leftLeg), part(model.rightLeg));
        return PlayerBody.render(player, new PlayerBody.Sample(rig, shape), position);
    }

    private static boolean slim(AbstractClientPlayer player) { return player.getSkin().model() == PlayerSkin.Model.SLIM; }

    private static VanillaBody.Part part(ModelPart part) {
        return new VanillaBody.Part(part.x, part.y, part.z, part.xRot, part.yRot, part.zRot);
    }

    public static Matrix4f local(PoseStack stack, Vec3 position) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var delta = camera.subtract(position);
        return new Matrix4f(stack.last().pose()).translateLocal((float) delta.x, (float) delta.y, (float) delta.z);
    }

    public static void translate(PoseStack stack, Vec3 shift) {
        if (shift.lengthSqr() != 0) stack.last().pose().translateLocal((float) shift.x, (float) shift.y, (float) shift.z);
    }
}
