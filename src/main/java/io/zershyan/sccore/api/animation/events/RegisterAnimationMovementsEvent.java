package io.zershyan.sccore.api.animation.events;

import io.zershyan.sccore.api.animation.clip.AnimationClip;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** 服务端启动时在游戏总线发布。只使用移动轨道；同 ID 的数据包优先。 */
public final class RegisterAnimationMovementsEvent extends Event {
    private final Map<ResourceLocation, AnimationClip> entries = new HashMap<>();

    public void register(ResourceLocation id, AnimationClip clip) {
        if (clip.movement().isEmpty()) throw new IllegalArgumentException("缺少移动轨道：" + id);
        if (entries.putIfAbsent(Objects.requireNonNull(id), clip) != null) {
            throw new IllegalArgumentException("重复移动轨道：" + id);
        }
    }

    public Map<ResourceLocation, AnimationClip> entries() {
        return Map.copyOf(entries);
    }
}
