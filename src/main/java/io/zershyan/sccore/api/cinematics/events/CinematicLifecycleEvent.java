package io.zershyan.sccore.api.cinematics.events;

import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

import java.util.UUID;

/** 在服务端游戏线程发布，不可取消。 */
public abstract sealed class CinematicLifecycleEvent extends Event {
    private final Session session;

    private CinematicLifecycleEvent(Session session) {
        this.session = session;
    }

    public final Session session() {
        return session;
    }

    public record Session(UUID id, ResourceLocation scene, ServerLevel level, CinematicAnchor anchor) {
    }

    public enum EndReason {
        COMPLETE, STOPPED, TIMEOUT, VIEW_LOST, PARTICIPANT_LOST, ACTOR_BLOCKED, SKIPPED
    }

    public static final class Started extends CinematicLifecycleEvent {
        public Started(Session session) {
            super(session);
        }
    }

    public static final class Ended extends CinematicLifecycleEvent {
        private final EndReason reason;

        public Ended(Session session, EndReason reason) {
            super(session);
            this.reason = reason;
        }

        public EndReason reason() {
            return reason;
        }
    }
}
