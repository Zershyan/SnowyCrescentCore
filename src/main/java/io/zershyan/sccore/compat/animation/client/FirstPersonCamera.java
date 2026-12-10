package io.zershyan.sccore.compat.animation.client;

import net.minecraft.client.Camera;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class FirstPersonCamera {
    private @Nullable LocalPlayer player;
    private @Nullable HeadPoseSampler sampler;
    private HeadCameraTransform displayed = HeadCameraTransform.IDENTITY;
    private @Nullable HeadCameraTransform.Angles previousAngles;

    public @Nullable View update(Camera camera, LocalPlayer player, float partialTick, float frameTicks) {
        if (this.player != player) {
            reset();
            this.player = player;
        }

        HeadPoseSampler sampler = this.sampler;
        if (sampler == null) this.sampler = sampler = new HeadPoseSampler();

        HeadPoseSampler.Sample sample = sampler.sample(camera, player, partialTick, !displayed.isNeutral());
        if (sample == null) {
            displayed = HeadCameraTransform.IDENTITY;
            previousAngles = null;
            return null;
        }

        displayed = displayed.stepToward(sample.target(), frameTicks);
        if (displayed.isNeutral()) {
            if (sample.target().isNeutral()) displayed = HeadCameraTransform.IDENTITY;
            previousAngles = null;
            return null;
        }

        HeadPoseSampler.FrameContext context = sample.context();
        Vector3f worldOffset = new Vector3f(displayed.bodyOffset()).rotate(context.bodyYaw());
        Vec3 position = camera.getPosition().add(worldOffset.x, worldOffset.y, worldOffset.z);

        Vector3fc refHead = context.headReferenceRad();
        Vector3fc weight = displayed.headMouseWeight();
        Vector3fc headOffset = displayed.headRotationOffset();
        Quaternionf headLocal = HeadCameraTransform.headLocalToCamera(
                weight.x() * refHead.x() + headOffset.x(),
                weight.y() * refHead.y() + headOffset.y(),
                weight.z() * refHead.z() + headOffset.z()
        );
        Quaternionf rotation = new Quaternionf(context.bodyReference())
                .mul(displayed.bodyRotation())
                .mul(headLocal)
                .mul(context.viewCorrection())
                .normalize();

        HeadCameraTransform.Angles reference = previousAngles;
        if (reference == null) reference = new HeadCameraTransform.Angles(camera.getYRot(), camera.getXRot(), camera.getRoll());
        HeadCameraTransform.Angles angles = HeadCameraTransform.Angles.from(rotation, reference);
        previousAngles = angles;
        return new View(position, angles.yaw(), angles.pitch(), angles.roll());
    }

    public void reset() {
        player = null;
        sampler = null;
        displayed = HeadCameraTransform.IDENTITY;
        previousAngles = null;
    }

    public record View(Vec3 position, float yaw, float pitch, float roll) {}
}
