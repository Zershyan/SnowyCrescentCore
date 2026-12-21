package io.zershyan.sccore.compat.yes_steve_model;

import com.elfmcys.ysm.proto.mixel.asset.model.data.BoneProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.CubeLegacyProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.CubesProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.GeoModelProto;
import com.elfmcys.ysm.proto.mixel.asset.model.data.SkinnedMeshProto;
import io.zershyan.sccore.api.animation.clip.AnimationClip.Joint;
import io.zershyan.sccore.api.animation.pose.JointPose;
import io.zershyan.sccore.features.hitbox.BodyShape;
import io.zershyan.sccore.features.hitbox.OrientedBox;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.VanillaBody;
import it.unimi.dsi.fastutil.floats.FloatList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.compat.yes_steve_model.YsmBones.*;

public final class YsmGeometry {
    public static final int MAX_BONES = 24;
    public record Bone(String name, Joint joint, OrientedBox box) {}
    private record Node(String name, @Nullable Joint joint, Vec3 pivot, Vec3 rotation, String parent) {}
    private record Source(Node node, int index, List<CubeLegacyProto> cubes) {}
    private final List<Bone> parts;
    private final Map<String, Node> nodes;
    private final Matrix4f[] rest;
    private final int signature;

    private YsmGeometry(List<Bone> parts, Map<String, Node> nodes) {
        this.parts = List.copyOf(parts);
        this.nodes = Map.copyOf(nodes);
        int hash = 1;
        for (var part : parts) {
            hash = 31 * hash + part.name.hashCode();
            hash = 31 * hash + part.box.bounds().hashCode();
        }
        signature = hash;
        rest = resolve(new Matrix4f(), PlayerBody.REST);
    }

    public List<Bone> parts() { return parts; }
    public int signature() { return signature; }

    public static byte[] bytes(ByteBuffer buffer) throws IOException {
        if (buffer.remaining() > 16 * 1024 * 1024) throw new IOException("模型数据过大");
        var bytes = new byte[buffer.remaining()];
        buffer.duplicate().get(bytes);
        return bytes;
    }

    public static YsmGeometry read(GeoModelProto model) throws IOException {
        if (model.bones().size() > 4096) throw new IOException("骨骼过多");
        var cubes = CubesProto.parseFrom(bytes(model.cubes())).cubesLegacy();
        var nodes = new HashMap<String, Node>();
        var sources = new EnumMap<Joint, Source>(Joint.class);
        int offset = 0;
        boolean hasAll = model.bones().stream().anyMatch(b -> normalized(b.name()).equals("allbody"));
        for (int i = 0; i < model.bones().size(); i++) {
            BoneProto bone = model.bones().get(i);
            String name = normalized(bone.name());
            Joint joint = !hasAll && name.equals("root") ? Joint.ROOT : joint(name);
            var node = new Node(bone.name(), joint, point(bone.pivot(), 0).scale(1.0 / 16), point(bone.rotate(), 0), bone.parent().orElse(""));
            if (nodes.put(node.name, node) != null) throw new IOException("骨骼重名");
            int size = bone.cubeCount().orElse(0);
            if (size < 0 || size > cubes.size() - offset) throw new IOException("骨骼几何越界");
            var key = bodyJoint(name);
            if (key != null) {
                var previous = sources.get(key);
                if (previous == null || previous.node.joint == null && joint != null) {
                    sources.put(key, new Source(node, i, cubes.subList(offset, offset + size)));
                }
            }
            offset += size;
        }
        var pivots = new EnumMap<Joint, Vec3>(Joint.class);
        sources.forEach((key, source) -> pivots.put(key, source.node.pivot));
        var anatomy = YsmAnatomy.fit(pivots);
        var mesh = anatomy.isEmpty() ? meshBounds(model) : null;
        var parts = new ArrayList<Bone>();
        boolean head = false, torso = false;
        for (var entry : sources.entrySet()) {
            var joint = entry.getKey();
            var source = entry.getValue();
            var box = anatomy.get(joint);
            if (mesh != null) {
                box = core(source.cubes, mesh[source.index], source.node.pivot);
            } else if (joint == Joint.HEAD && box != null) {
                var skull = core(source.cubes, null, source.node.pivot);
                if (skull != null && isSkull(skull.bounds(), box.bounds())) box = skull;
            }
            if (box == null) continue;
            if (mesh == null && (joint == Joint.LEFT_SHIN || joint == Joint.RIGHT_SHIN)) {
                var foot = joint == Joint.LEFT_SHIN ? Joint.LEFT_FOOT : Joint.RIGHT_FOOT;
                var sole = anatomy.containsKey(foot) ? null : findSole(source.cubes, box.bounds());
                if (sole != null) {
                    var shin = box.bounds().setMinY(sole.bounds().maxY);
                    parts.add(new Bone(source.node.name, joint, fromBounds(shin)));
                    parts.add(new Bone(source.node.name, foot, sole));
                    continue;
                }
            }
            head |= joint == Joint.HEAD;
            torso |= joint == Joint.CHEST || joint == Joint.WAIST;
            parts.add(new Bone(source.node.name, joint, box));
        }
        if (!head || !torso) throw new IOException("没有可识别的头部和躯干");
        for (var bone : parts) {
            var node = nodes.get(bone.name);
            for (int depth = 0; !node.parent.isEmpty(); depth++) {
                node = nodes.get(node.parent);
                if (node == null || depth >= 48) throw new IOException("无效的骨骼父链");
            }
        }
        return new YsmGeometry(parts, nodes);
    }

    // 部分模型的脚骨只是远端定位器，鞋底实际绑在小腿上。只取穿过腿轴的贴地短盒。
    private static @Nullable OrientedBox findSole(List<CubeLegacyProto> cubes, AABB shin) {
        double width = shin.getXsize();
        double tolerance = width / 8;
        var ankle = shin.getBottomCenter().add(0, tolerance, 0);
        double midY = shin.getCenter().y;
        OrientedBox best = null;
        for (var cube : cubes) {
            var part = cube(cube);
            if (part == null) continue;
            var bounds = part.bounds();
            if (!part.contains(ankle) || Math.abs(bounds.minY - shin.minY) > tolerance
                    || bounds.maxY > midY || bounds.getYsize() < tolerance
                    || bounds.getXsize() < width / 2 || bounds.getXsize() > width * 1.5
                    || bounds.getZsize() < width || bounds.getZsize() > width * 2) continue;
            if (best == null || bounds.getXsize() > best.bounds().getXsize()) best = part;
        }
        return best;
    }

    private static boolean isSkull(AABB actual, AABB estimated) {
        double size = estimated.getXsize();
        double min = Math.min(actual.getXsize(), Math.min(actual.getYsize(), actual.getZsize()));
        double max = Math.max(actual.getXsize(), Math.max(actual.getYsize(), actual.getZsize()));
        return min > size * 0.65 && max < size * 1.6 && max < min * 1.4
                && estimated.getCenter().distanceTo(actual.getCenter()) < size * 0.4;
    }

    // 简化骨架仅保留靠近关节的单个核心，重叠的外层不再产生额外碰撞框。
    private static @Nullable OrientedBox core(List<CubeLegacyProto> cubes, @Nullable AABB mesh, Vec3 pivot) {
        OrientedBox best = null;
        for (var cube : cubes) {
            var candidate = cube(cube);
            if (candidate == null) continue;
            if (best == null || closerToCore(candidate, best, pivot)) best = candidate;
        }
        if (best != null || mesh == null || Math.min(mesh.getXsize(), Math.min(mesh.getYsize(), mesh.getZsize())) <= 1e-5) return best;
        return fromBounds(mesh);
    }

    private static OrientedBox fromBounds(AABB bounds) {
        var c = bounds.getCenter();
        return OrientedBox.cube(c.x, c.y, c.z, bounds.getXsize() / 2, bounds.getYsize() / 2, bounds.getZsize() / 2);
    }

    private static boolean closerToCore(OrientedBox candidate, OrientedBox current, Vec3 pivot) {
        if (current.contains(candidate.center()) && candidate.contains(current.center())) {
            return candidate.bounds().getSize() < current.bounds().getSize();
        }
        return candidate.center().distanceToSqr(pivot) < current.center().distanceToSqr(pivot);
    }

    private static Vec3 point(FloatList values, int index) {
        int i = index * 3;
        return new Vec3(values.getFloat(i), values.getFloat(i + 1), values.getFloat(i + 2));
    }

    // 顶点中已包含立方体自身的旋转及膨胀；由相邻两边和法线上的厚度恢复有向盒。
    private static @Nullable OrientedBox cube(CubeLegacyProto cube) {
        var indices = cube.posIndices();
        var points = cube.pos();
        if (indices.size() < 4 || points.size() < 12) return null;
        var base = point(points, indices.getInt(0));
        var x = point(points, indices.getInt(1)).subtract(base);
        var y = point(points, indices.getInt(3)).subtract(base);
        var z = x.cross(y);
        if (z.lengthSqr() < 1e-16) return null;
        z = z.scale(1 / z.length());
        double depth = 0;
        for (int i = 0; i < points.size() / 3; i++) {
            double height = point(points, i).subtract(base).dot(z);
            if (Math.abs(height) > Math.abs(depth)) depth = height;
        }
        if (Math.abs(depth) < 1e-5) return null;
        z = z.scale(depth);
        return new OrientedBox(base.add(x.add(y).add(z).scale(0.5)), x.scale(0.5), y.scale(0.5), z.scale(0.5));
    }

    private static AABB[] meshBounds(GeoModelProto model) throws IOException {
        var bounds = new AABB[model.bones().size()];
        if (!model.mesh().hasRemaining()) return bounds;
        var mesh = SkinnedMeshProto.parseFrom(bytes(model.mesh()));
        for (int i = 0; i < mesh.positions().size() / 3; i++) {
            int strongest = 4 * i;
            for (int j = 1; j < 4; j++) {
                int k = i * 4 + j;
                if (mesh.weights().getFloat(k) > mesh.weights().getFloat(strongest)) strongest = k;
            }
            int bone = mesh.joints().getInt(strongest);
            var vertex = point(mesh.positions(), i);
            var box = new AABB(vertex, vertex);
            bounds[bone] = bounds[bone] == null ? box : bounds[bone].minmax(box);
        }
        return bounds;
    }

    public static Matrix4f base(Player player, float width, float height) {
        return VanillaBody.base(player).translate(0, 0.01f, 0).scale(width, height, width);
    }

    public BodyShape shape(Matrix4f[] transforms) {
        var boxes = new ArrayList<OrientedBox>(parts.size());
        for (int i = 0; i < parts.size(); i++) boxes.add(parts.get(i).box.transform(transforms[i]));
        return new BodyShape(boxes);
    }

    boolean accepts(Matrix4f[] received, Matrix4f[] expected, float scale) {
        if (received.length != parts.size() || expected.length != received.length || !(scale > 0)) return false;
        var vector = new Vector3f();
        var reference = new Vector3f();
        // 先去除模型声明的非均匀倍率和实体缩放，不能把作者设置的缩放当作客户端缩小碰撞体。
        var inverse = new Matrix4f(expected[0]).invertAffine();
        var relative = new Matrix4f();
        for (int i = 0; i < received.length; i++) {
            var matrix = received[i];
            if (!matrix.isFinite()) return false;
            inverse.mulAffine(matrix, relative);
            float volume = relative.determinant3x3();
            if (!(volume >= 0.65f && volume <= 1.6f)) return false;
            relative.getScale(vector);
            if (Math.min(vector.x, Math.min(vector.y, vector.z)) < 0.85f || Math.max(vector.x, Math.max(vector.y, vector.z)) > 1.25f
                    || volume < 0.97f * vector.x * vector.y * vector.z) return false;
            var part = parts.get(i);
            if (i > 0 && part.name.equals(parts.get(i - 1).name) && !matrix.equals(received[i - 1])) return false;
            var pivot = nodes.get(part.name).pivot;
            vector.set(pivot.x, pivot.y, pivot.z);
            expected[i].transformPosition(vector, reference);
            matrix.transformPosition(vector);
            float radius = part.joint == Joint.HEAD || part.joint == Joint.CHEST || part.joint == Joint.WAIST ? 0.45f : 1.4f;
            if (!(reference.distanceSquared(vector) <= radius * radius * scale * scale)) return false;
        }
        return true;
    }

    public Matrix4f[] sample(Matrix4f root, JointPose pose) {
        if (pose != PlayerBody.REST) return resolve(root, pose);
        var matrices = new Matrix4f[rest.length];
        for (int i = 0; i < rest.length; i++) matrices[i] = root.mulAffine(rest[i], new Matrix4f());
        return matrices;
    }

    private Matrix4f[] resolve(Matrix4f root, JointPose pose) {
        var frames = new HashMap<String, Matrix4f>();
        frames.put("", root);
        var matrices = new Matrix4f[parts.size()];
        for (int i = 0; i < parts.size(); i++) matrices[i] = frame(parts.get(i).name, frames, pose);
        return matrices;
    }

    private Matrix4f frame(String name, Map<String, Matrix4f> frames, JointPose pose) {
        var matrix = frames.get(name);
        if (matrix != null) return matrix;
        var bone = nodes.get(name);
        matrix = new Matrix4f(frame(bone.parent, frames, pose));
        var pivot = bone.pivot;
        float x = (float) pivot.x, y = (float) pivot.y, z = (float) pivot.z;
        float rx = (float) bone.rotation.x, ry = (float) bone.rotation.y, rz = (float) bone.rotation.z;
        Joint joint = bone.joint;
        if (joint != null && pose.has(joint)) {
            matrix.translate(-pose.resolve(joint, X, 0) / 16, -pose.resolve(joint, Y, 0) / 16, pose.resolve(joint, Z, 0) / 16);
            rx -= pose.resolve(joint, PITCH, 0);
            ry -= pose.resolve(joint, YAW, 0);
            rz += pose.resolve(joint, ROLL, 0);
        }
        matrix.translate(x, y, z).rotateZYX(rz, ry, rx).translate(-x, -y, -z);
        frames.put(name, matrix);
        return matrix;
    }
}
