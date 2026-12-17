package io.zershyan.sccore.api.cinematics;

import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** 服务端过场入口；仅在所属服务器的游戏线程调用。 */
public interface CinematicApi {
    /** 校验观众、演员与舞台后准备播放；未受理时返回可判别的失败原因。 */
    PlayResult play(PlayRequest request);

    /** 结束指定会话并释放其控制状态；会话不存在时返回 false。 */
    boolean stop(UUID sessionId);

    /** 查询当前会话；会话已结束或不存在时返回空。 */
    Optional<Status> status(UUID sessionId);

    /** 查询包含播放进度、速率与暂停状态的快照。 */
    default Optional<PlaybackStatus> playbackStatus(UUID sessionId) {
        return Optional.empty();
    }

    default ControlResult control(UUID sessionId, Control command) {
        return ControlResult.NOT_FOUND;
    }

    sealed interface Control permits Pause, Resume, Rate, Seek {
    }

    record Pause() implements Control {
    }

    record Resume() implements Control {
    }

    record Rate(double value) implements Control {
    }

    record Seek(double tick) implements Control {
    }

    enum ControlResult {
        APPLIED, NOT_FOUND, WRONG_PHASE, OUT_OF_RANGE, OUTSIDE_STAGE, BUSY
    }

    record PlaybackStatus(Status status, double position, double rate, boolean paused) {
    }

    record PlayRequest(ResourceLocation sceneId, Set<UUID> viewers, ResourceKey<Level> dimension,
                       CinematicAnchor anchor, Map<String, UUID> bindings) {
        public PlayRequest {
            Objects.requireNonNull(sceneId);
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(anchor);
            viewers = Set.copyOf(viewers);
            bindings = Map.copyOf(bindings);
        }
    }

    sealed interface PlayResult permits Started, Rejected {
    }

    record Started(UUID sessionId) implements PlayResult {
    }

    record Rejected(Failure reason, String detail) implements PlayResult {
    }

    enum Failure {
        UNAVAILABLE, UNKNOWN_SCENE, INVALID_REQUEST, INVALID_PARTICIPANT, BUSY, MISSING_CHANNEL, SCENE_TOO_LARGE, OUTSIDE_STAGE
    }

    enum Phase {
        PREPARING, SCHEDULED, PLAYING
    }

    record Status(ResourceLocation sceneId, Phase phase, int elapsedTicks, int viewers) {
    }
}
