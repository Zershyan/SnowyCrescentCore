package io.zershyan.sccore.api.cinematics.events;

import io.zershyan.sccore.api.cinematics.npc.CinematicNpcAction;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** 每个服务器启动时在游戏总线上发布一次，注册场景和服务端时间轴处理器。 */
public final class CinematicRegistrationEvent extends Event {
    private final Map<ResourceLocation, CinematicScene> definitions = new HashMap<>();
    private final Map<ResourceLocation, Consumer<EventContext>> handlers = new HashMap<>();
    private final Map<ResourceLocation, CinematicNpcAction> npcActions = new HashMap<>();

    public void register(ResourceLocation id, CinematicScene scene) {
        Objects.requireNonNull(id);
        CinematicValidation.validate(scene).getOrThrow();
        if (definitions.putIfAbsent(id, scene) != null) {
            throw new IllegalArgumentException("重复的 Java 过场 ID: " + id);
        }
    }

    public void registerEvent(ResourceLocation id, Consumer<EventContext> handler) {
        Objects.requireNonNull(id);
        if (handlers.putIfAbsent(id, Objects.requireNonNull(handler)) != null) {
            throw new IllegalArgumentException("重复的过场事件 ID: " + id);
        }
    }

    public Map<ResourceLocation, CinematicScene> definitions() {
        return Map.copyOf(definitions);
    }

    public Map<ResourceLocation, Consumer<EventContext>> handlers() {
        return Map.copyOf(handlers);
    }

    public void registerNpcAction(ResourceLocation id, CinematicNpcAction action) {
        if (npcActions.putIfAbsent(Objects.requireNonNull(id), Objects.requireNonNull(action)) != null) {
            throw new IllegalArgumentException("重复的 NPC 动作 ID: " + id);
        }
    }

    public Map<ResourceLocation, CinematicNpcAction> npcActions() {
        return Map.copyOf(npcActions);
    }
    public record EventContext(CinematicLifecycleEvent.Session session, ResourceLocation event, int tick) {
    }
}
