package io.zershyan.sccore.api.animation.events;

import io.zershyan.sccore.api.animation.clip.AnimationClip;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.event.IModBusEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** 客户端每次资源重载时在模组总线发布。资源包可以覆盖同名的程序动画。 */
public final class RegisterAnimationsEvent extends Event implements IModBusEvent {
    private final Map<ResourceLocation, AnimationClip> animations = new HashMap<>();

    public void register(ResourceLocation id, AnimationClip clip) {
        if (animations.putIfAbsent(Objects.requireNonNull(id), Objects.requireNonNull(clip)) != null) {
            throw new IllegalArgumentException("重复动画：" + id);
        }
    }

    public Map<ResourceLocation, AnimationClip> entries() {
        return Map.copyOf(animations);
    }
}
