package io.zershyan.sccore.features.animation.client.vanilla;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.zershyan.sccore.features.animation.client.vanilla.VanillaRig.Limb;
import io.zershyan.sccore.api.animation.pose.JointPose;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

record SegmentedMesh(float center, float top, List<Vertex> vertices) {
    private static final Map<ModelPart, SegmentedMesh> CACHE = new WeakHashMap<>();
    private static final SegmentedMesh UNSUPPORTED = new SegmentedMesh(0, 0, List.of());
    private static final int[] RINGS = {0, 0, 1, 2, 2, 3, 4, 4};

    record Vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz, int ring) {}

    static SegmentedMesh of(ModelPart part, boolean torso) {
        return CACHE.computeIfAbsent(part, key -> bake(key, torso));
    }

    private static SegmentedMesh bake(ModelPart part, boolean torso) {
        var cubes = new ArrayList<ModelPart.Cube>(1);
        part.visit(new PoseStack(), (pose, path, index, cube) -> cubes.add(cube));
        if (cubes.size() != 1) return UNSUPPORTED;
        var cube = cubes.getFirst();
        if (cube.maxY - cube.minY != 12) return UNSUPPORTED;
        var source = new FaceReader();
        cube.compile(new PoseStack().last(), source, 0, 0, -1);
        if (source.vertices.size() != 24) return UNSUPPORTED;
        var result = new ArrayList<Vertex>(torso ? 72 : 120);
        for (int index = 0; index < 24; index += 4) {
            split(source.vertices.subList(index, index + 4), result, cube.minY, torso);
        }
        return new SegmentedMesh((cube.minX + cube.maxX) / 2, cube.minY, List.copyOf(result));
    }

    private static void split(List<Vertex> face, List<Vertex> out, float top, boolean torso) {
        var upper = face.getFirst();
        var lower = upper;
        for (var v : face) {
            if (v.y < upper.y) upper = v;
            if (v.y > lower.y) lower = v;
        }
        if (upper.y == lower.y) {
            int slot = upper.y <= top ? 0 : torso ? 2 : 4;
            for (var v : face) out.add(new Vertex(v.x, v.y, v.z, v.u, v.v, v.nx, v.ny, v.nz, slot));
            return;
        }
        float mid = top + VanillaRig.MIDDLE, end = top + VanillaRig.END;
        float[] cuts = torso ? new float[]{upper.y, mid - 1, mid, mid + 1, lower.y}
                : new float[]{upper.y, mid - 1, mid, mid + 1, end - 1, end, end + 1, lower.y};
        for (int i = 0; i < cuts.length - 1; i++) {
            for (var v : face) {
                int side = v.y == upper.y ? i : i + 1;
                float y = cuts[side];
                float texV = Mth.lerp((y - upper.y) / (lower.y - upper.y), upper.v, lower.v);
                out.add(new Vertex(v.x, y, v.z, v.u, texV, v.nx, v.ny, v.nz, RINGS[side]));
            }
        }
    }

    void draw(Limb limb, JointPose pose, PoseStack stack, VertexConsumer out, int light, int overlay, int color) {
        var frames = VanillaRig.segments(stack, pose, limb, center, top);
        var position = new Vector3f();
        var normal = new Vector3f();
        for (var v : vertices) {
            var matrix = frames[v.ring];
            matrix.pose().transformPosition(v.x / 16, v.y / 16, v.z / 16, position);
            matrix.transformNormal(v.nx, v.ny, v.nz, normal);
            out.addVertex(position.x, position.y, position.z, color, v.u, v.v, overlay, light, normal.x, normal.y, normal.z);
        }
    }

    /** 仅在烘焙时读取原模型实际面片，保留皮肤、护甲、镜像和膨胀边界。 */
    private static final class FaceReader implements VertexConsumer {
        final List<Vertex> vertices = new ArrayList<>(24);
        float x, y, z, u, v;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            this.x = x * 16;
            this.y = y * 16;
            this.z = z * 16;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            this.u = u;
            this.v = v;
            return this;
        }

        @Override
        public VertexConsumer setNormal(float nx, float ny, float nz) {
            vertices.add(new Vertex(x, y, z, u, v, nx, ny, nz, 0));
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
    }
}
