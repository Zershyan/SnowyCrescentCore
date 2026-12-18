package io.zershyan.sccore.features.cinematics;

import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition.Effect;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToIntFunction;

public final class CinematicSampler {
    // 眼位在面部前沿，须越过整个头部、帽层及近裁剪面后再显示完整模型。
    private static final double EYE_CLEARANCE_SQUARED = .8 * .8;

    private CinematicSampler() {
    }

    public record Target(CinematicAnchor anchor, Vec3 eyes, float headYaw, float pitch) {
        public Target(CinematicAnchor anchor, Vec3 eyes) { this(anchor, eyes, anchor.yaw(), 0); }
    }

    @FunctionalInterface
    public interface Targets {
        @Nullable Target find(String role);
    }

    /** eyeRole 为空字符串时表示观众本人，null 表示脱离演员的相机。 */
    public record View(int shotStart, Vec3 position, float yaw, float pitch, float roll, float fov, @Nullable String eyeRole) {
        public View(int shotStart, Vec3 position, float yaw, float pitch, float roll, float fov) {
            this(shotStart, position, yaw, pitch, roll, fov, null);
        }

        private Vec3 focusAt(Vec3 point) {
            return position.subtract(offset(yaw, pitch, position.distanceTo(point)));
        }

        private boolean enteringHead(Vec3 camera) {
            if (eyeRole == null) return false;
            // 回到眼位时按头部中心判断，避免仍在画面边缘的侧脸提前消失。
            return position.add(offset(yaw, pitch, .2)).distanceToSqr(camera) < .6 * .6;
        }

        public @Nullable Vec3 focusOn(Vec3 eyes) {
            if (eyeRole != null) return null;
            var focus = focusAt(eyes);
            return focus.distanceToSqr(eyes) < .05 * .05 ? focus : null;
        }
    }

    public record Orbit(Vec3 start, Vec3 end) {
        // 回镜时观众已可移动，两个端点的注视位置不一定相同。
        private Vec3 position(Vec3 from, Vec3 to, float yaw, float pitch, double t) {
            double a = from.distanceTo(start), b = to.distanceTo(end);
            if (a < 1e-5 || b < 1e-5 || t <= 0 || t >= 1) return from.lerp(to, t);
            return start.lerp(end, t).add(offset(yaw, pitch, a * Math.pow(b / a, t)));
        }
    }

    public record CameraFrame(@Nullable View from, View to, double progress, @Nullable Orbit orbit) {
        public CameraFrame(View view) { this(null, view, 1, null); }

        public static CameraFrame returning(View from, View to, double progress, @Nullable Vec3 focus, Vec3 eyes) {
            var orbit = focus == null || to.eyeRole() != null ? null : new Orbit(focus, to.focusAt(eyes));
            return new CameraFrame(from, to, progress, orbit);
        }

        public View sample() {
            return from == null ? to : blend(from, to, progress, orbit, Mth.wrapDegrees(to.yaw() - from.yaw()), Mth.wrapDegrees(to.roll() - from.roll()));
        }
    }

    /** 仅连续播放时使用；定位后从当前时间轴重新采样。 */
    public static final class CameraBlend {
        private @Nullable View outgoing;
        private float yawDelta;
        private float rollDelta;

        public View compose(CameraFrame frame, @Nullable View previous, View target) {
            var from = frame.from();
            if (from == null) return target;
            if (previous == null || previous.shotStart() != target.shotStart()) {
                // 只冻结离开第一人称那一帧的真实头部变换，模型显隐不再改变相机轨迹。
                outgoing = from.eyeRole() != null && previous != null && previous.shotStart() == from.shotStart() ? previous : null;
                yawDelta = rollDelta = 0;
            }
            var source = outgoing == null ? from : outgoing;
            // 目标在运镜中越过正后方时沿用原转向，而不是逐帧改选另一条短弧。
            yawDelta += Mth.wrapDegrees(target.yaw() - source.yaw() - yawDelta);
            rollDelta += Mth.wrapDegrees(target.roll() - source.roll() - rollDelta);
            return blend(source, target, frame.progress(), frame.orbit(), yawDelta, rollDelta);
        }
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
            if (shot.perspective() == Perspective.CAMERA && aim != null && aim.role() != null) roles.add(aim.role());
        }
        return Set.copyOf(roles);
    }

    public static int shotIndex(CameraTrack camera, double tick) {
        return floor(camera.shots(), Shot::start, tick);
    }

    public static @Nullable View view(CameraTrack camera, double tick, CinematicAnchor scene, Targets targets) {
        return view(camera, tick, scene, targets, null);
    }

    public static @Nullable View view(CameraTrack camera, double tick, CinematicAnchor scene, Targets targets, @Nullable Target viewer) {
        var frame = frame(camera, tick, scene, targets, viewer);
        return frame == null ? null : frame.sample();
    }

    public static @Nullable CameraFrame frame(CameraTrack camera, double tick, CinematicAnchor scene, Targets targets, @Nullable Target viewer) {
        int index = shotIndex(camera, tick);
        if (index < 0) return null;
        Shot shot = camera.shots().get(index);
        var result = sample(shot, tick, scene, targets, viewer);
        var transition = shot.transition();
        double elapsed = tick - shot.start();
        if (result == null) return null;
        if (index == 0 || transition.effect() != Effect.MOVE || elapsed >= transition.ticks()) return new CameraFrame(result);
        var previous = camera.shots().get(index - 1);
        var from = sample(previous, previous.end(), scene, targets, viewer);
        if (from == null) return null;
        Vec3 pivot = null;
        if (previous.perspective() == Perspective.CAMERA && shot.perspective() == Perspective.CAMERA) {
            if (shot.aim() != null && shot.aim().equals(previous.aim())) pivot = aimPoint(shot.aim(), scene, targets);
        } else if (Objects.equals(previous.space().role(), shot.space().role())
                && (previous.perspective() == Perspective.THIRD_PERSON_FRONT && shot.perspective() == Perspective.THIRD_PERSON_BACK
                || previous.perspective() == Perspective.THIRD_PERSON_BACK && shot.perspective() == Perspective.THIRD_PERSON_FRONT)) {
            // 同一角色的前后第三人称等距，眼位就是两镜中点。
            pivot = from.position().lerp(result.position(), .5);
        }
        return new CameraFrame(from, result, transition.progress(elapsed), pivot == null ? null : new Orbit(pivot, pivot));
    }

    private static View blend(View from, View to, double t, @Nullable Orbit orbit, float yawDelta, float rollDelta) {
        float yaw = from.yaw() + (float) (yawDelta * t);
        float pitch = (float) Mth.lerp(t, from.pitch(), to.pitch());
        Vec3 position = orbit == null ? from.position().lerp(to.position(), t)
                : orbit.position(from.position(), to.position(), yaw, pitch, t);
        String eye = to.enteringHead(position) ? to.eyeRole()
                : position.distanceToSqr(from.position()) < EYE_CLEARANCE_SQUARED ? from.eyeRole() : null;
        return new View(to.shotStart(), position, yaw, pitch, from.roll() + (float) (rollDelta * t),
                (float) Mth.lerp(t, from.fov(), to.fov()), eye);
    }

    private static Vec3 offset(float yaw, float pitch, double radius) {
        double horizontal = radius * Math.cos(Math.toRadians(pitch));
        return new Vec3(horizontal * Math.sin(Math.toRadians(yaw)), radius * Math.sin(Math.toRadians(pitch)),
                -horizontal * Math.cos(Math.toRadians(yaw)));
    }

    private static @Nullable View sample(Shot shot, double tick, CinematicAnchor scene, Targets targets, @Nullable Target viewer) {
        if (shot.perspective() != Perspective.CAMERA) {
            String role = shot.space().role();
            Target target = role == null ? viewer : targets.find(role);
            if (target == null) return null;
            if (shot.perspective() == Perspective.FIRST_PERSON) {
                return new View(shot.start(), target.eyes(), target.headYaw(), target.pitch(), 0, 70, role == null ? "" : role);
            }
            boolean front = shot.perspective() == Perspective.THIRD_PERSON_FRONT;
            float yaw = Mth.wrapDegrees(target.headYaw() + (front ? 180 : 0));
            float pitch = front ? -target.pitch() : target.pitch();
            Vec3 position = target.eyes().add(offset(yaw, pitch, 4));
            return new View(shot.start(), position, yaw, pitch, 0, 70);
        }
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
        return new Target(new CinematicAnchor(pose.position(), pose.yaw()), pose.position().add(0, eyeHeight, 0), pose.yaw(), pose.pitch());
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
