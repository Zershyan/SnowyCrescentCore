package io.zershyan.sccore.api.animation;

import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.registry.attachment.AnimationLayers;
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
        SCCAttachments.replace(player, new AnimationLayers(next));
    }

    /** 移除当前端侧的指定动画层；不存在时返回 false。 */
    public boolean stop(ResourceLocation layer) {
        var next = new HashMap<>(layers());
        if (next.remove(layer) == null) return false;
        SCCAttachments.replace(player, new AnimationLayers(next));
        return true;
    }

    public void clear() {
        SCCAttachments.replace(player, AnimationLayers.EMPTY);
    }

    public Map<ResourceLocation, Playback> layers() {
        return player.getExistingData(SCCAttachments.writable(player)).orElse(AnimationLayers.EMPTY)
                .active(player.level().getGameTime()).entries();
    }

    public Map<ResourceLocation, Playback> syncedLayers() {
        return player.getExistingData(SCCAttachments.SYNCED).orElse(AnimationLayers.EMPTY)
                .active(player.level().getGameTime()).entries();
    }
}
