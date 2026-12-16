package io.zershyan.sccore.api.animation.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Optional;

/** 不可变的骨骼局部到世界变换。局部轴为左、下、后，长度用方块。 */
public final class BoneTransform {
    private final Vec3 position;
    private final Matrix4f basis;

    private BoneTransform(Vec3 origin, Matrix4fc relative) {
        position = origin.add(relative.m30(), relative.m31(), relative.m32());
        basis = new Matrix4f(relative).setTranslation(0, 0, 0).determineProperties();
    }

    public static Optional<BoneTransform> of(Vec3 origin, Matrix4fc relative) {
        if (!Double.isFinite(origin.lengthSqr()) || !relative.isFinite() || !relative.isAffine()) return Optional.empty();
        float determinant = relative.determinant3x3();
        if (!Float.isFinite(1f / determinant) || !Float.isFinite(determinant)) return Optional.empty();
        return Optional.of(new BoneTransform(origin, relative));
    }

    public Vec3 position() {
        return position;
    }

    public Vec3 point(Vec3 local) {
        return position.add(direction(local));
    }

    /** 保留缩放，不含平移。 */
    public Vec3 direction(Vec3 local) {
        return new Vec3(basis.m00() * local.x + basis.m10() * local.y + basis.m20() * local.z,
                basis.m01() * local.x + basis.m11() * local.y + basis.m21() * local.z,
                basis.m02() * local.x + basis.m12() * local.y + basis.m22() * local.z);
    }

    public Matrix4d matrix() {
        return new Matrix4d(basis).setTranslation(position.x, position.y, position.z);
    }

    public Matrix4f relativeTo(Vec3 origin) {
        return new Matrix4f(basis).setTranslation((float) (position.x - origin.x), (float) (position.y - origin.y),
                (float) (position.z - origin.z));
    }

    public Optional<BoneTransform> transform(Matrix4fc local) {
        return of(position, basis.mul(local, new Matrix4f()));
    }

    /** 原点传相机位置，或已平移到的实体世界位置；栈上不要重复应用模型旋转。 */
    public void apply(PoseStack stack, Vec3 origin) {
        stack.mulPose(relativeTo(origin));
    }

    public void render(PoseStack stack, Vec3 origin, Runnable draw) {
        stack.pushPose();
        try {
            apply(stack, origin);
            draw.run();
        } finally {
            stack.popPose();
        }
    }
}
