package io.zershyan.sccore.api.cinematics.events;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;

import java.util.UUID;

/** 在客户端游戏总线上发布的玩家动作提示，不携带镜头或世界控制权。 */
public final class CinematicAnimationEvent extends Event {
    private final Cue cue;

    public CinematicAnimationEvent(Cue cue) {
        this.cue = cue;
    }

    public Cue cue() {
        return cue;
    }

    /** duration 为 0 表示清理；速率为 0 表示暂停。 */
    public record Cue(UUID session, UUID actor, int entityId, ResourceLocation animation, int revision, double position,
                      int duration, double rate, int latencyMillis) {
        public Cue(UUID session, UUID actor, int entityId, ResourceLocation animation, int elapsedTicks, int remainingTicks) {
            this(session, actor, entityId, animation, 0, remainingTicks == 0 ? 0 : elapsedTicks,
                    remainingTicks == 0 ? 0 : elapsedTicks + remainingTicks, 1, 0);
        }

        public int elapsedTicks() { return (int) position; }
        public int remainingTicks() { return Math.max(0, duration - elapsedTicks()); }
    }
}
