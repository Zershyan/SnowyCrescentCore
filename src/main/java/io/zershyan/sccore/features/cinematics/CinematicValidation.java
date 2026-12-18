package io.zershyan.sccore.features.cinematics;

import com.mojang.serialization.DataResult;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

public final class CinematicValidation {
    public static final int MAX_DURATION = 12_000;
    public static final int MAX_SHOTS = 128;
    public static final int MAX_KEYS = 256;
    public static final int MAX_ROLES = 16;
    public static final int MAX_VIEWERS = 64;
    public static final int MAX_TRACKS = 3 + MAX_ROLES * 2;
    public static final int MAX_TIMELINE_ITEMS = 2_048;
    private static final Pattern ROLE = Pattern.compile("[a-z][a-z0-9_]{0,31}");
    private static final double WORLD_LIMIT = 29_999_984;

    private CinematicValidation() {
    }

    public static DataResult<CinematicScene> validate(CinematicScene scene) {
        int duration = scene.durationTicks();
        if (scene.formatVersion() != CinematicScene.FORMAT_VERSION) {
            return invalid("不支持的过场格式版本: " + scene.formatVersion());
        }
        if (duration < 1 || duration > MAX_DURATION) return invalid("duration_ticks 必须在 1 到 " + MAX_DURATION + " 之间");
        if (!scene.options().framing().valid()) return invalid("画幅入场或回镜设置无效");
        if (scene.tracks().size() > MAX_TRACKS) return invalid("轨道过多");
        int cameraTracks = 0;
        boolean eventTrack = false;
        boolean visualTrack = false;
        Set<String> otherActors = new HashSet<>();
        int items = 0;
        Set<String> poseRoles = new HashSet<>();
        Set<String> animationRoles = new HashSet<>();
        for (Track track : scene.tracks()) {
            switch (track) {
                case CameraTrack camera -> {
                    if (++cameraTracks > 1) return invalid("每场只允许一个镜头轨道");
                    DataResult<CameraTrack> valid = validateCamera(camera, duration);
                    if (valid.isError()) return valid.map(ignored -> scene);
                    items += camera.shots().stream().mapToInt(shot -> shot.keys().size()).sum();
                }
                case PoseTrack pose -> {
                    if (!validRole(pose.role()) || !poseRoles.add(pose.role())) return invalid("无效或重复的位姿角色: " + pose.role());
                    if (pose.space().kind() == SpaceKind.ACTOR || !validSpace(pose.space())) return invalid("位姿轨道仅支持世界或场景坐标");
                    if (!ordered(pose.keys(), PoseKey::tick, 0, duration)) return invalid("位姿关键帧时间无效: " + pose.role());
                    for (PoseKey key : pose.keys()) {
                        if (!validPose(key.position(), key.yaw(), key.pitch())) return invalid("位姿关键帧坐标或角度无效: " + pose.role());
                    }
                    items += pose.keys().size();
                }
                case EventTrack events -> {
                    if (eventTrack || events.events().isEmpty() || events.events().size() > MAX_KEYS) return invalid("时间轴事件轨道无效");
                    eventTrack = true;
                    int previous = -1;
                    int density = 0;
                    for (TimelineEvent event : events.events()) {
                        density = event.tick() == previous ? density + 1 : 1;
                        if (event.tick() < 0 || event.tick() < previous || event.tick() > duration || density > 16
                                || event.event().toString().length() > 128) return invalid("时间轴事件顺序、密度或范围无效");
                        previous = event.tick();
                    }
                    items += events.events().size();
                }
                case NpcTrack npc -> {
                    if (!otherActors.add(npc.role()) || !validNpc(npc, duration)) return invalid("NPC 轨道无效: " + npc.role());
                    items += npc.keys().size() + npc.actions().size();
                }
                case VirtualTrack actor -> {
                    if (!otherActors.add(actor.role()) || !validVirtual(actor, duration)) return invalid("虚拟演员轨道无效: " + actor.role());
                    items += actor.keys().size() + actor.clips().size();
                }
                case CinematicVisualTrack visual -> {
                    if (visualTrack || !CinematicVisuals.valid(visual, duration)) return invalid("观众表现轨道无效");
                    visualTrack = true;
                    items += CinematicVisuals.size(visual);
                }
                case AnimationTrack animation -> {
                    if (!validRole(animation.role()) || !animationRoles.add(animation.role())) return invalid("无效或重复的动作角色: " + animation.role());
                    if (animation.clips().isEmpty() || animation.clips().size() > MAX_KEYS) return invalid("动作片段数量无效: " + animation.role());
                    int end = 0;
                    for (Clip clip : animation.clips()) {
                        if (clip.start() < end || clip.end() <= clip.start() || clip.end() > duration
                                || clip.animation().toString().length() > 128) return invalid("动作片段重叠或范围无效: " + animation.role());
                        end = clip.end();
                    }
                    items += animation.clips().size();
                }
            }
        }
        if (otherActors.stream().anyMatch(role -> poseRoles.contains(role) || animationRoles.contains(role))) return invalid("角色不能同时使用不同类型的演员轨道");
        if (cameraTracks != 1) return invalid("缺少镜头轨道");
        if (CinematicSampler.roles(scene).size() > MAX_ROLES) return invalid("角色或取景目标过多");
        if (items > MAX_TIMELINE_ITEMS) return invalid("全场关键帧与片段总数超限");
        return DataResult.success(scene);
    }

    public static boolean validVirtual(VirtualTrack track, int duration) {
        if (!validRole(track.role()) || !absolute(track.space()) || !ordered(track.keys(), PoseKey::tick, 0, duration)
                || track.keys().getFirst().tick() != 0 || track.model() != VirtualModel.PLAYER && !track.clips().isEmpty()) return false;
        return track.keys().stream().allMatch(key -> validPose(key.position(), key.yaw(), key.pitch()))
                && validClips(track.clips(), duration, Clip::start, Clip::end, clip -> clip.animation().toString().length() <= 128);
    }

    private static boolean validNpc(NpcTrack track, int duration) {
        return validRole(track.role()) && absolute(track.space()) && ordered(track.keys(), NpcKey::tick, 0, duration)
                && track.keys().stream().allMatch(key -> validPose(key.position(), key.yaw(), key.pitch()) && validAngle(key.headYaw()))
                && validClips(track.actions(), duration, NpcAction::start, NpcAction::end, action -> action.action().toString().length() <= 128);
    }

    static <T> boolean validClips(List<T> clips, int duration, ToIntFunction<T> from, ToIntFunction<T> to, java.util.function.Predicate<T> valid) {
        if (clips.size() > MAX_KEYS) return false;
        int end = 0;
        for (T clip : clips) {
            if (from.applyAsInt(clip) < end || to.applyAsInt(clip) <= from.applyAsInt(clip) || to.applyAsInt(clip) > duration || !valid.test(clip)) return false;
            end = to.applyAsInt(clip);
        }
        return true;
    }

    private static boolean absolute(Space space) {
        return space.kind() != SpaceKind.ACTOR && validSpace(space);
    }
    public static DataResult<CameraTrack> validateCamera(CameraTrack camera, int duration) {
        if (camera.shots().isEmpty() || camera.shots().size() > MAX_SHOTS) return invalid("分镜数量无效");
        int previousEnd = 0;
        for (Shot shot : camera.shots()) {
            if (shot.start() != previousEnd || shot.end() <= shot.start() || shot.end() > duration) return invalid("分镜须从 0 开始连续覆盖全场");
            if (!shot.transition().valid(shot.end() - shot.start()) || shot.start() == 0 && shot.transition().ticks() > 0) {
                return invalid("首镜须直切，其余转场时长须在分镜内，曲线控制点须在 0 到 1 之间: " + shot.start());
            }
            if (!validSpace(shot.space()) || !validAim(shot.aim())) return invalid("分镜坐标系或注视目标无效: " + shot.start());
            if (shot.keys().isEmpty() && shot.perspective() != Perspective.CAMERA) {
                previousEnd = shot.end();
                continue;
            }
            if (!ordered(shot.keys(), CameraKey::tick, shot.start(), shot.end()) || shot.keys().getFirst().tick() != shot.start()) {
                return invalid("镜头关键帧须从分镜起点开始且严格递增: " + shot.start());
            }
            for (CameraKey key : shot.keys()) {
                if (!validPose(key.position(), key.yaw(), key.pitch()) || !validAngle(key.roll())
                        || !Float.isFinite(key.fov()) || key.fov() < 5 || key.fov() > 150) return invalid("镜头关键帧坐标、角度或视场角无效: " + key.tick());
            }
            previousEnd = shot.end();
        }
        return previousEnd == duration ? DataResult.success(camera) : invalid("分镜未覆盖全场");
    }

    public static boolean validRole(String role) {
        return ROLE.matcher(role).matches();
    }

    public static boolean validPosition(Vec3 position) {
        return Math.abs(position.x) <= WORLD_LIMIT && Math.abs(position.z) <= WORLD_LIMIT && Math.abs(position.y) <= WORLD_LIMIT;
    }

    public static boolean validAngle(float angle) {
        return Math.abs(angle) <= 36_000;
    }

    private static boolean validPose(Vec3 position, float yaw, float pitch) {
        return validPosition(position) && validAngle(yaw) && Math.abs(pitch) <= 90;
    }

    private static boolean validSpace(Space space) {
        String role = space.role();
        return space.kind() == SpaceKind.ACTOR ? role != null && validRole(role) : role == null;
    }

    private static boolean validAim(Aim aim) {
        if (aim == null) return true;
        Vec3 point = aim.point();
        String role = aim.role();
        return point == null ? role != null && validRole(role) && !aim.relativeToScene() : role == null && validPosition(point);
    }

    static <T> boolean ordered(List<T> keys, ToIntFunction<T> time, int start, int end) {
        if (keys.isEmpty() || keys.size() > MAX_KEYS) return false;
        int previous = start - 1;
        for (T key : keys) {
            int tick = time.applyAsInt(key);
            if (tick <= previous || tick > end) return false;
            previous = tick;
        }
        return true;
    }

    private static <T> DataResult<T> invalid(String message) {
        return DataResult.error(() -> message);
    }
}
