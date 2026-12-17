package io.zershyan.sccore.features.cinematics;

import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.ToIntFunction;

public final class CinematicSampler {
    private CinematicSampler() {
    }

    public record Target(CinematicAnchor anchor, Vec3 eyes) {
    }

    @FunctionalInterface
    public interface Targets {
        @Nullable Target find(String role);
    }

    public record View(int shotStart, Vec3 position, float yaw, float pitch, float roll, float fov) {
    }

    public record Pose(Vec3 position, float yaw, float pitch) {
    }

    public static CameraTrack camera(CinematicScene scene) {
        return scene.tracks().stream().filter(CameraTrack.class::isInstance).map(CameraTrack.class::cast).findFirst().orElseThrow();
    }

    public static Set<String> roles(CinematicScene scene) {
        Set<String> roles = new HashSet<>();
        for (Track track : scene.tracks()) {
            switch (track) {
                case CameraTrack camera -> roles.addAll(cameraRoles(camera));
                case PoseTrack pose -> roles.add(pose.role());
                case AnimationTrack animation -> roles.add(animation.role());
                case NpcTrack npc -> roles.add(npc.role());
                case VirtualTrack actor -> roles.add(actor.role());
                case EventTrack ignored -> { }
                case CinematicVisualTrack ignored -> { }
            }
        }
        return Set.copyOf(roles);
    }

    public static Set<String> bindingRoles(CinematicScene scene) {
        Set<String> roles = new HashSet<>(roles(scene));
        for (Track track : scene.tracks()) if (track instanceof VirtualTrack virtual) roles.remove(virtual.role());
        return Set.copyOf(roles);
    }
    public static Set<String> cameraRoles(CameraTrack camera) {
        Set<String> roles = new HashSet<>();
        for (Shot shot : camera.shots()) {
            String role = shot.space().role();
            if (role != null) roles.add(role);
            Aim aim = shot.aim();
            if (aim != null && aim.role() != null) roles.add(aim.role());
        }
        return Set.copyOf(roles);
    }

    public static @Nullable View view(CameraTrack camera, double tick, CinematicAnchor scene, Targets targets) {
        int shotIndex = floor(camera.shots(), Shot::start, tick);
        if (shotIndex < 0) return null;
        Shot shot = camera.shots().get(shotIndex);
        CinematicAnchor origin = switch (shot.space().kind()) {
            case WORLD -> CinematicAnchor.WORLD;
            case SCENE -> scene;
            case ACTOR -> actorAnchor(shot.space().role(), targets);
        };
        if (origin == null) return null;

        CameraKey key = cameraKey(shot, tick);
        Vec3 position = origin.toWorld(key.position());
        float yaw = key.yaw() + origin.yaw();
        float pitch = key.pitch();
        Vec3 aim = aimPoint(shot.aim(), scene, targets);
        if (aim != null) {
            Vec3 direction = aim.subtract(position);
            double horizontal = direction.horizontalDistance();
            if (direction.lengthSqr() > 1.0e-10) {
                if (horizontal > 1.0e-6) yaw = (float) (Math.toDegrees(Math.atan2(direction.z, direction.x)) - 90);
                pitch = (float) -Math.toDegrees(Math.atan2(direction.y, horizontal));
            }
        }
        return new View(shot.start(), position, Mth.wrapDegrees(yaw), pitch, key.roll(), key.fov());
    }

    static CameraKey cameraKey(Shot shot, double tick) {
        var keys = shot.keys();
        int index = floor(keys, CameraKey::tick, tick);
        var from = keys.get(index);
        var to = keys.get(Math.min(index + 1, keys.size() - 1));
        double t = from == to ? 0 : ease(shot.easing(), (tick - from.tick()) / (to.tick() - from.tick()));
        return new CameraKey((int) tick, position(shot, index, from, to, t), angle(from.yaw(), to.yaw(), t),
                (float) Mth.lerp(t, from.pitch(), to.pitch()), angle(from.roll(), to.roll(), t), (float) Mth.lerp(t, from.fov(), to.fov()));
    }

    public static @Nullable Pose pose(PoseTrack track, double tick, CinematicAnchor scene) {
        return pose(track.keys(), track.space(), tick, scene);
    }

    public static @Nullable Pose pose(List<PoseKey> keys, Space space, double tick, CinematicAnchor scene) {
        int index = floor(keys, PoseKey::tick, tick);
        if (index < 0) return null;
        PoseKey from = keys.get(index);
        PoseKey to = keys.get(Math.min(index + 1, keys.size() - 1));
        double fraction = from == to ? 0 : (tick - from.tick()) / (to.tick() - from.tick());
        CinematicAnchor origin = space.kind() == SpaceKind.SCENE ? scene : CinematicAnchor.WORLD;
        return new Pose(origin.toWorld(from.position().lerp(to.position(), fraction)),
                Mth.wrapDegrees(angle(from.yaw(), to.yaw(), fraction) + origin.yaw()), (float) Mth.lerp(fraction, from.pitch(), to.pitch()));
    }

    public static @Nullable Clip clip(AnimationTrack track, double tick) {
        return clip(track.clips(), tick);
    }

    public static @Nullable Clip clip(List<Clip> clips, double tick) {
        int index = floor(clips, Clip::start, tick);
        if (index < 0) return null;
        Clip clip = clips.get(index);
        return tick < clip.end() ? clip : null;
    }

    public record NpcPose(Pose pose, float headYaw, NpcStance stance) {
    }

    public static @Nullable NpcPose npc(NpcTrack track, double time, CinematicAnchor scene) {
        var keys = track.keys();
        int index = floor(keys, NpcKey::tick, time);
        if (index < 0) return null;
        var from = keys.get(index);
        var to = keys.get(Math.min(index + 1, keys.size() - 1));
        double fraction = from == to ? 0 : (time - from.tick()) / (to.tick() - from.tick());
        CinematicAnchor origin = track.space().kind() == SpaceKind.SCENE ? scene : CinematicAnchor.WORLD;
        var pose = new Pose(origin.toWorld(from.position().lerp(to.position(), fraction)),
                Mth.wrapDegrees(angle(from.yaw(), to.yaw(), fraction) + origin.yaw()), (float) Mth.lerp(fraction, from.pitch(), to.pitch()));
        return new NpcPose(pose, Mth.wrapDegrees(angle(from.headYaw(), to.headYaw(), fraction) + origin.yaw()), from.stance());
    }

    public static @Nullable NpcAction npcAction(NpcTrack track, double time) {
        int index = floor(track.actions(), NpcAction::start, time);
        if (index < 0) return null;
        var action = track.actions().get(index);
        return time < action.end() ? action : null;
    }

    public static @Nullable Target virtualTarget(VirtualTrack track, double time, CinematicAnchor scene) {
        Pose pose = pose(track.keys(), track.space(), time, scene);
        if (pose == null) return null;
        double eyeHeight = (track.model() == VirtualModel.PLAYER ? EntityType.PLAYER : EntityType.VILLAGER).getDimensions().eyeHeight();
        return new Target(new CinematicAnchor(pose.position(), pose.yaw()), pose.position().add(0, eyeHeight, 0));
    }
    private static @Nullable CinematicAnchor actorAnchor(@Nullable String role, Targets targets) {
        Target target = role == null ? null : targets.find(role);
        return target == null ? null : target.anchor();
    }

    private static @Nullable Vec3 aimPoint(@Nullable Aim aim, CinematicAnchor anchor, Targets targets) {
        if (aim == null) return null;
        Vec3 point = aim.point();
        if (point != null) return aim.relativeToScene() ? anchor.toWorld(point) : point;
        String role = aim.role();
        Target target = role == null ? null : targets.find(role);
        return target == null ? null : target.eyes();
    }

    private static double ease(Easing easing, double t) {
        return switch (easing) {
            case LINEAR -> t;
            case SMOOTHSTEP -> t * t * (3 - 2 * t);
            case EASE_IN -> t * t;
            case EASE_OUT -> t * (2 - t);
        };
    }

    private static Vec3 position(Shot shot, int index, CameraKey from, CameraKey to, double t) {
        Vec3 a = from.position();
        Vec3 b = to.position();
        if (from == to || a.equals(b)) return a;
        if (shot.interpolation() == Interpolation.LINEAR) return a.lerp(b, t);
        List<CameraKey> keys = shot.keys();
        Vec3 previous = index > 0 ? keys.get(index - 1).position() : a;
        Vec3 next = index + 2 < keys.size() ? keys.get(index + 2).position() : b;
        if (previous.equals(a)) previous = a.add(a.subtract(b));
        if (next.equals(b)) next = b.add(b.subtract(a));
        return catmullRom(previous, a, b, next, t);
    }

    private static Vec3 catmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, double t) {
        double u1 = interval(p0, p1);
        double u2 = u1 + interval(p1, p2);
        double u3 = u2 + interval(p2, p3);
        double u = Mth.lerp(t, u1, u2);
        Vec3 a0 = p0.lerp(p1, u / u1);
        Vec3 a1 = p1.lerp(p2, (u - u1) / (u2 - u1));
        Vec3 a2 = p2.lerp(p3, (u - u2) / (u3 - u2));
        Vec3 b0 = a0.lerp(a1, u / u2);
        Vec3 b1 = a1.lerp(a2, (u - u1) / (u3 - u1));
        return b0.lerp(b1, (u - u1) / (u2 - u1));
    }

    private static double interval(Vec3 a, Vec3 b) {
        return Math.sqrt(Math.max(1.0e-8, a.distanceTo(b)));
    }

    private static float angle(float a, float b, double t) {
        return a + (float) (Mth.wrapDegrees(b - a) * t);
    }

    private static <T> int floor(List<T> items, ToIntFunction<T> time, double tick) {
        int lo = 0;
        int hi = items.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (time.applyAsInt(items.get(mid)) <= tick) lo = mid + 1;
            else hi = mid;
        }
        return lo - 1;
    }
}
