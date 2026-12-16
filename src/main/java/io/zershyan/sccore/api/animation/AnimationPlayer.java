package io.zershyan.sccore.api.animation;

import io.zershyan.sccore.animation.AnimationLayers;
import io.zershyan.sccore.registry.AnimationAttachments;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** 在所属游戏线程调用。服务端的写入同步给本人和追踪者；客户端只能写本地层。 */
public record AnimationPlayer(Player player) {
    public AnimationPlayer {
        Objects.requireNonNull(player);
    }

    public void play(ResourceLocation layer, ResourceLocation animation, int lifetime) {
        play(layer, animation, lifetime, 0, 1, 1);
    }

    public void play(ResourceLocation layer, ResourceLocation animation, int lifetime, int priority, float speed, float weight) {
        var next = new HashMap<>(layers());
        next.put(Objects.requireNonNull(layer), new Playback(animation, player.level().getGameTime(), priority, lifetime, speed, weight));
        player.setData(AnimationAttachments.writable(player), new AnimationLayers(next));
    }

    public boolean stop(ResourceLocation layer) {
        var next = new HashMap<>(layers());
        if (next.remove(layer) == null) return false;
        if (next.isEmpty()) clear();
        else player.setData(AnimationAttachments.writable(player), new AnimationLayers(next));
        return true;
    }

    public void clear() {
        player.removeData(AnimationAttachments.writable(player));
    }

    public Map<ResourceLocation, Playback> layers() {
        return player.getExistingData(AnimationAttachments.writable(player)).orElse(AnimationLayers.EMPTY)
                .active(player.level().getGameTime()).entries();
    }

    public Map<ResourceLocation, Playback> syncedLayers() {
        return player.getExistingData(AnimationAttachments.SYNCED).orElse(AnimationLayers.EMPTY)
                .active(player.level().getGameTime()).entries();
    }
}
