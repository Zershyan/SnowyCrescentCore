package io.zershyan.sccore.features.cinematics;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicFraming;
import io.zershyan.sccore.api.cinematics.scene.CinematicFraming.Aspect;
import io.zershyan.sccore.api.cinematics.scene.CinematicFraming.Hud;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition.Curve;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition.Effect;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;



public final class CinematicCodecs {
    public static final int MAX_JSON_BYTES = 256 * 1024;
    public static final int MAX_PRESENTATION_BYTES = 128 * 1024;

    private static final Codec<String> ROLE = Codec.STRING.validate(role -> CinematicValidation.validRole(role)
            ? DataResult.success(role) : DataResult.error(() -> "无效的角色名: " + role));
    private static final Codec<CinematicTransition> TRANSITION = RecordCodecBuilder.create(instance -> instance.group(
            StringRepresentable.fromEnum(Effect::values).fieldOf("effect").forGetter(CinematicTransition::effect),
            Codec.INT.optionalFieldOf("ticks", 0).forGetter(CinematicTransition::ticks),
            StringRepresentable.fromEnum(Curve::values).optionalFieldOf("curve", Curve.SMOOTHSTEP).forGetter(CinematicTransition::curve),
            Codec.DOUBLE.optionalFieldOf("x1", .42).forGetter(CinematicTransition::x1),
            Codec.DOUBLE.optionalFieldOf("y1", 0d).forGetter(CinematicTransition::y1),
            Codec.DOUBLE.optionalFieldOf("x2", .58).forGetter(CinematicTransition::x2),
            Codec.DOUBLE.optionalFieldOf("y2", 1d).forGetter(CinematicTransition::y2)
    ).apply(instance, CinematicTransition::new));

    static final MapCodec<CinematicFraming> FRAMING = RecordCodecBuilder.mapCodec(instance -> instance.group(
            StringRepresentable.fromEnum(Aspect::values).optionalFieldOf("aspect", CinematicFraming.DEFAULT.aspect()).forGetter(CinematicFraming::aspect),
            StringRepresentable.fromEnum(Hud::values).optionalFieldOf("hud").forGetter(frame -> switch (frame.hud()) {
                case HIDE, KEEP -> Optional.empty();
                default -> Optional.of(frame.hud());
            }),
            Codec.BOOL.optionalFieldOf("hide_hud").forGetter(frame -> switch (frame.hud()) {
                case HIDE, KEEP -> Optional.of(frame.hud() == Hud.HIDE);
                default -> Optional.empty();
            }),
            Codec.INT.optionalFieldOf("enter_ticks", CinematicFraming.DEFAULT.enterTicks()).forGetter(CinematicFraming::enterTicks),
            TRANSITION.optionalFieldOf("exit", CinematicTransition.RETURN).forGetter(CinematicFraming::exit)
    ).apply(instance, (aspect, hud, hide, enter, exit) -> new CinematicFraming(aspect,
            hide.map(value -> value ? Hud.HIDE : Hud.KEEP).orElse(hud.orElse(CinematicFraming.DEFAULT.hud())), enter, exit)));

    private static final Codec<Options> OPTIONS = RecordCodecBuilder.create(instance -> instance.group(
            FRAMING.forGetter(Options::framing),
            Codec.BOOL.optionalFieldOf("hide_hand", true).forGetter(Options::hideHand),
            Codec.BOOL.optionalFieldOf("restore_actor_pose", true).forGetter(Options::restoreActorPose),
            StringRepresentable.fromEnum(SkipMode::values).optionalFieldOf("skip", SkipMode.DISABLED).forGetter(Options::skipMode)
    ).apply(instance, Options::new));

    private static final Codec<Space> SPACE = RecordCodecBuilder.create(instance -> instance.group(
            StringRepresentable.fromEnum(SpaceKind::values).fieldOf("kind").forGetter(Space::kind),
            ROLE.optionalFieldOf("role").forGetter(space -> Optional.ofNullable(space.role()))
    ).apply(instance, (kind, role) -> new Space(kind, role.orElse(null))));

    private static final Codec<Aim> AIM = RecordCodecBuilder.create(instance -> instance.group(
            Vec3.CODEC.optionalFieldOf("point").forGetter(aim -> Optional.ofNullable(aim.point())),
            ROLE.optionalFieldOf("role").forGetter(aim -> Optional.ofNullable(aim.role())),
            Codec.BOOL.optionalFieldOf("relative_to_scene", false).forGetter(Aim::relativeToScene)
    ).apply(instance, (point, role, relative) -> new Aim(point.orElse(null), role.orElse(null), relative)));

    static final Codec<CameraKey> CAMERA_KEY = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("tick").forGetter(CameraKey::tick),
            Vec3.CODEC.fieldOf("position").forGetter(CameraKey::position),
            Codec.FLOAT.optionalFieldOf("yaw", 0f).forGetter(CameraKey::yaw),
            Codec.FLOAT.optionalFieldOf("pitch", 0f).forGetter(CameraKey::pitch),
            Codec.FLOAT.optionalFieldOf("roll", 0f).forGetter(CameraKey::roll),
            Codec.FLOAT.optionalFieldOf("fov", 70f).forGetter(CameraKey::fov)
    ).apply(instance, CameraKey::new));

    private static final Codec<PoseKey> POSE_KEY = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("tick").forGetter(PoseKey::tick),
            Vec3.CODEC.fieldOf("position").forGetter(PoseKey::position),
            Codec.FLOAT.optionalFieldOf("yaw", 0f).forGetter(PoseKey::yaw),
            Codec.FLOAT.optionalFieldOf("pitch", 0f).forGetter(PoseKey::pitch)
    ).apply(instance, PoseKey::new));

    private static final Codec<Clip> CLIP = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("start").forGetter(Clip::start),
            Codec.INT.fieldOf("end").forGetter(Clip::end),
            ResourceLocation.CODEC.fieldOf("animation").forGetter(Clip::animation)
    ).apply(instance, Clip::new));

    static final Codec<Shot> SHOT = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("start").forGetter(Shot::start),
            Codec.INT.fieldOf("end").forGetter(Shot::end),
            SPACE.optionalFieldOf("space", Space.SCENE).forGetter(Shot::space),
            StringRepresentable.fromEnum(Interpolation::values).optionalFieldOf("interpolation", Interpolation.LINEAR).forGetter(Shot::interpolation),
            StringRepresentable.fromEnum(Easing::values).optionalFieldOf("easing", Easing.LINEAR).forGetter(Shot::easing),
            AIM.optionalFieldOf("aim").forGetter(shot -> Optional.ofNullable(shot.aim())),
            CAMERA_KEY.listOf(0, CinematicValidation.MAX_KEYS).optionalFieldOf("keys", List.of()).forGetter(Shot::keys),
            StringRepresentable.fromEnum(Perspective::values).optionalFieldOf("perspective", Perspective.CAMERA).forGetter(Shot::perspective),
            TRANSITION.optionalFieldOf("transition", CinematicTransition.CUT).forGetter(Shot::transition)
    ).apply(instance, (start, end, space, interpolation, easing, aim, keys, perspective, transition) ->
            new Shot(start, end, space, interpolation, easing, aim.orElse(null), keys, perspective, transition)));

    public static final MapCodec<CameraTrack> CAMERA = SHOT.listOf(1, CinematicValidation.MAX_SHOTS).fieldOf("shots")
            .xmap(CameraTrack::new, CameraTrack::shots);
    private static final MapCodec<PoseTrack> POSE = RecordCodecBuilder.mapCodec(instance -> instance.group(
            ROLE.fieldOf("role").forGetter(PoseTrack::role),
            SPACE.optionalFieldOf("space", Space.SCENE).forGetter(PoseTrack::space),
            POSE_KEY.listOf(1, CinematicValidation.MAX_KEYS).fieldOf("keys").forGetter(PoseTrack::keys)
    ).apply(instance, PoseTrack::new));
    private static final MapCodec<AnimationTrack> ANIMATION = RecordCodecBuilder.mapCodec(instance -> instance.group(
            ROLE.fieldOf("role").forGetter(AnimationTrack::role),
            CLIP.listOf(1, CinematicValidation.MAX_KEYS).fieldOf("clips").forGetter(AnimationTrack::clips)
    ).apply(instance, AnimationTrack::new));

    private static final Codec<TimelineEvent> TIMELINE_EVENT = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("tick").forGetter(TimelineEvent::tick),
            ResourceLocation.CODEC.fieldOf("event").forGetter(TimelineEvent::event)
    ).apply(instance, TimelineEvent::new));
    private static final MapCodec<EventTrack> EVENTS = TIMELINE_EVENT.listOf(1, CinematicValidation.MAX_KEYS)
            .fieldOf("events").xmap(EventTrack::new, EventTrack::events);
    private static final Codec<NpcKey> NPC_KEY = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("tick").forGetter(NpcKey::tick),
            Vec3.CODEC.fieldOf("position").forGetter(NpcKey::position),
            Codec.FLOAT.optionalFieldOf("yaw", 0f).forGetter(NpcKey::yaw),
            Codec.FLOAT.optionalFieldOf("head_yaw", 0f).forGetter(NpcKey::headYaw),
            Codec.FLOAT.optionalFieldOf("pitch", 0f).forGetter(NpcKey::pitch),
            StringRepresentable.fromEnum(NpcStance::values).optionalFieldOf("stance", NpcStance.STANDING).forGetter(NpcKey::stance)
    ).apply(instance, NpcKey::new));
    private static final Codec<NpcAction> NPC_ACTION = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("start").forGetter(NpcAction::start),
            Codec.INT.fieldOf("end").forGetter(NpcAction::end),
            ResourceLocation.CODEC.fieldOf("action").forGetter(NpcAction::action),
            Codec.BOOL.optionalFieldOf("optional", false).forGetter(NpcAction::optional)
    ).apply(instance, NpcAction::new));
    private static final MapCodec<NpcTrack> NPC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            ROLE.fieldOf("role").forGetter(NpcTrack::role),
            SPACE.optionalFieldOf("space", Space.SCENE).forGetter(NpcTrack::space),
            Codec.BOOL.optionalFieldOf("freeze_ai", true).forGetter(NpcTrack::freezeAi),
            NPC_KEY.listOf(1, CinematicValidation.MAX_KEYS).fieldOf("keys").forGetter(NpcTrack::keys),
            NPC_ACTION.listOf(0, CinematicValidation.MAX_KEYS).optionalFieldOf("actions", List.of()).forGetter(NpcTrack::actions)
    ).apply(instance, NpcTrack::new));
    public static final MapCodec<VirtualTrack> VIRTUAL = RecordCodecBuilder.mapCodec(instance -> instance.group(
            ROLE.fieldOf("role").forGetter(VirtualTrack::role),
            StringRepresentable.fromEnum(VirtualModel::values).fieldOf("model").forGetter(VirtualTrack::model),
            SPACE.optionalFieldOf("space", Space.SCENE).forGetter(VirtualTrack::space),
            POSE_KEY.listOf(1, CinematicValidation.MAX_KEYS).fieldOf("keys").forGetter(VirtualTrack::keys),
            CLIP.listOf(0, CinematicValidation.MAX_KEYS).optionalFieldOf("clips", List.of()).forGetter(VirtualTrack::clips)
    ).apply(instance, VirtualTrack::new));
    private record TrackType<T extends Track>(ResourceLocation id, Class<T> implementation, MapCodec<T> codec) {
        TrackType(String path, Class<T> implementation, MapCodec<T> codec) {
            this(SCCore.id(path), implementation, codec);
        }
    }

    private static final List<TrackType<?>> TRACK_TYPES = List.of(
            new TrackType<>("camera", CameraTrack.class, CAMERA),
            new TrackType<>("player_pose", PoseTrack.class, POSE),
            new TrackType<>("player_animation", AnimationTrack.class, ANIMATION),
            new TrackType<>("events", EventTrack.class, EVENTS),
            new TrackType<>("npc", NpcTrack.class, NPC),
            new TrackType<>("virtual_actor", VirtualTrack.class, VIRTUAL),
            new TrackType<>("presentation", CinematicVisualTrack.class, CinematicVisualCodecs.TRACK));
    private static final Map<ResourceLocation, TrackType<?>> TRACK_BY_ID = TRACK_TYPES.stream()
            .collect(Collectors.toUnmodifiableMap(TrackType::id, Function.identity()));
    private static final Map<Class<?>, ResourceLocation> TRACK_IDS = TRACK_TYPES.stream()
            .collect(Collectors.toUnmodifiableMap(TrackType::implementation, TrackType::id));
    private static final Codec<Track> TRACK = ResourceLocation.CODEC.partialDispatch("type", track -> {
        var id = TRACK_IDS.get(track.getClass());
        return id == null ? DataResult.error(() -> "未注册的过场轨道: " + track.getClass().getName()) : DataResult.success(id);
    }, id -> {
        var type = TRACK_BY_ID.get(id);
        return type == null ? DataResult.error(() -> "未知的过场轨道类型: " + id) : DataResult.success(type.codec());
    });

    public static final Codec<CinematicScene> SCENE = RecordCodecBuilder.<CinematicScene>create(instance -> instance.group(
            Codec.INT.fieldOf("format_version").forGetter(CinematicScene::formatVersion),
            Codec.INT.fieldOf("duration_ticks").forGetter(CinematicScene::durationTicks),
            OPTIONS.optionalFieldOf("options", Options.DEFAULT).forGetter(CinematicScene::options),
            TRACK.listOf(1, CinematicValidation.MAX_TRACKS).fieldOf("tracks").forGetter(CinematicScene::tracks)
    ).apply(instance, CinematicScene::new))
            .validate(CinematicValidation::validate);

    private CinematicCodecs() {
    }
}
