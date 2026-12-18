package io.zershyan.sccore.api.cinematics.scene;

import io.zershyan.sccore.features.cinematics.CinematicValidation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 不含世界对象的过场定义。时间使用游戏 tick，轨道与关键帧保留编排顺序。 */
public record CinematicScene(int formatVersion, int durationTicks, Options options, List<Track> tracks) {
    public static final int FORMAT_VERSION = 1;

    public CinematicScene {
        Objects.requireNonNull(options);
        tracks = List.copyOf(tracks);
    }

    public CinematicScene(int durationTicks, Options options, List<Track> tracks) {
        this(FORMAT_VERSION, durationTicks, options, tracks);
    }

    public static Builder builder(int durationTicks) {
        return new Builder(durationTicks);
    }

    public record Options(CinematicFraming framing, boolean hideHand, boolean restoreActorPose, SkipMode skipMode) {
        public static final Options DEFAULT = new Options(CinematicFraming.DEFAULT, true, true, SkipMode.DISABLED);

        public Options {
            Objects.requireNonNull(framing);
            Objects.requireNonNull(skipMode);
        }

        public Options(boolean hideHud, boolean hideHand, boolean restoreActorPose, SkipMode skipMode) {
            this(new CinematicFraming(CinematicFraming.DEFAULT.aspect(), hideHud ? CinematicFraming.Hud.HIDE : CinematicFraming.Hud.KEEP,
                    CinematicFraming.DEFAULT.enterTicks(), CinematicFraming.DEFAULT.exit()), hideHand, restoreActorPose, skipMode);
        }

        public Options(boolean hideHud, boolean hideHand, boolean restoreActorPose) {
            this(hideHud, hideHand, restoreActorPose, SkipMode.DISABLED);
        }

        public boolean hideHud() { return framing.hud() != CinematicFraming.Hud.KEEP; }
    }

    public enum SkipMode implements StringRepresentable {
        DISABLED, INDIVIDUAL, MAJORITY, UNANIMOUS;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public sealed interface Track permits CameraTrack, PoseTrack, AnimationTrack, EventTrack, NpcTrack, VirtualTrack, CinematicVisualTrack {
    }

    public record NpcTrack(String role, Space space, boolean freezeAi, List<NpcKey> keys, List<NpcAction> actions) implements Track {
        public NpcTrack {
            Objects.requireNonNull(role);
            Objects.requireNonNull(space);
            keys = List.copyOf(keys);
            actions = List.copyOf(actions);
        }
    }

    public record NpcKey(int tick, Vec3 position, float yaw, float headYaw, float pitch, NpcStance stance) {
        public NpcKey {
            Objects.requireNonNull(position);
            Objects.requireNonNull(stance);
        }
    }

    public enum NpcStance implements StringRepresentable {
        STANDING, CROUCHING, SWIMMING;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public record NpcAction(int start, int end, ResourceLocation action, boolean optional) {
        public NpcAction {
            Objects.requireNonNull(action);
        }
    }

    public record VirtualTrack(String role, VirtualModel model, Space space, List<PoseKey> keys, List<Clip> clips) implements Track {
        public VirtualTrack {
            Objects.requireNonNull(role);
            Objects.requireNonNull(model);
            Objects.requireNonNull(space);
            keys = List.copyOf(keys);
            clips = List.copyOf(clips);
        }
    }

    public enum VirtualModel implements StringRepresentable {
        PLAYER, VILLAGER;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public record EventTrack(List<TimelineEvent> events) implements Track {
        public EventTrack {
            events = List.copyOf(events);
        }
    }

    public record TimelineEvent(int tick, ResourceLocation event) {
        public TimelineEvent {
            Objects.requireNonNull(event);
        }
    }

    public record CameraTrack(List<Shot> shots) implements Track {
        public CameraTrack {
            shots = List.copyOf(shots);
        }
    }

    public record PoseTrack(String role, Space space, List<PoseKey> keys) implements Track {
        public PoseTrack {
            Objects.requireNonNull(role);
            Objects.requireNonNull(space);
            keys = List.copyOf(keys);
        }
    }

    public record AnimationTrack(String role, List<Clip> clips) implements Track {
        public AnimationTrack {
            Objects.requireNonNull(role);
            clips = List.copyOf(clips);
        }
    }

    public enum Perspective implements StringRepresentable {
        CAMERA, FIRST_PERSON, THIRD_PERSON_BACK, THIRD_PERSON_FRONT;

        @Override public String getSerializedName() { return name().toLowerCase(java.util.Locale.ROOT); }
    }

    /** 人称镜头使用演员坐标系时跟随该角色，否则跟随各自的观众；只有自由镜头需要位置关键帧。 */
    public record Shot(int start, int end, Space space, Interpolation interpolation, Easing easing,
                       @Nullable Aim aim, List<CameraKey> keys, Perspective perspective, CinematicTransition transition) {
        public Shot {
            Objects.requireNonNull(space);
            Objects.requireNonNull(interpolation);
            Objects.requireNonNull(easing);
            Objects.requireNonNull(perspective);
            Objects.requireNonNull(transition);
            keys = List.copyOf(keys);
        }

        public Shot(int start, int end, Space space, Interpolation interpolation, Easing easing, @Nullable Aim aim, List<CameraKey> keys) {
            this(start, end, space, interpolation, easing, aim, keys, Perspective.CAMERA, CinematicTransition.CUT);
        }

        public Shot(int start, int end, Space space, Perspective perspective, CinematicTransition transition) {
            this(start, end, space, Interpolation.LINEAR, Easing.LINEAR, null, List.of(), perspective, transition);
        }
    }

    public record CameraKey(int tick, Vec3 position, float yaw, float pitch, float roll, float fov) {
        public CameraKey {
            Objects.requireNonNull(position);
        }
    }

    public record PoseKey(int tick, Vec3 position, float yaw, float pitch) {
        public PoseKey {
            Objects.requireNonNull(position);
        }
    }

    public record Clip(int start, int end, ResourceLocation animation) {
        public Clip {
            Objects.requireNonNull(animation);
        }
    }

    public record Space(SpaceKind kind, @Nullable String role) {
        public static final Space WORLD = new Space(SpaceKind.WORLD, null);
        public static final Space SCENE = new Space(SpaceKind.SCENE, null);

        public Space {
            Objects.requireNonNull(kind);
        }

        public static Space actor(String role) {
            return new Space(SpaceKind.ACTOR, Objects.requireNonNull(role));
        }
    }

    public record Aim(@Nullable Vec3 point, @Nullable String role, boolean relativeToScene) {
        public static Aim point(Vec3 point, boolean relativeToScene) {
            return new Aim(Objects.requireNonNull(point), null, relativeToScene);
        }

        public static Aim actor(String role) {
            return new Aim(null, Objects.requireNonNull(role), false);
        }
    }

    public enum SpaceKind implements StringRepresentable {
        WORLD("world"), SCENE("scene"), ACTOR("actor");

        private final String name;

        SpaceKind(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public enum Interpolation implements StringRepresentable {
        LINEAR("linear"), CATMULL_ROM("catmull_rom");

        private final String name;

        Interpolation(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public enum Easing implements StringRepresentable {
        LINEAR("linear"), SMOOTHSTEP("smoothstep"), EASE_IN("ease_in"), EASE_OUT("ease_out");

        private final String name;

        Easing(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public static final class Builder {
        private final int durationTicks;
        private final List<Track> tracks = new ArrayList<>();
        private Options options = Options.DEFAULT;

        private Builder(int durationTicks) {
            this.durationTicks = durationTicks;
        }

        public Builder options(Options options) {
            this.options = Objects.requireNonNull(options);
            return this;
        }

        public Builder track(Track track) {
            tracks.add(Objects.requireNonNull(track));
            return this;
        }

        public CinematicScene build() {
            return CinematicValidation.validate(new CinematicScene(durationTicks, options, tracks)).getOrThrow();
        }
    }
}
