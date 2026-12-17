package io.zershyan.sccore.registry.attachment;

import io.zershyan.sccore.features.animation.AnimationTimeline;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.Playback;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

public record AnimationLayers(Map<ResourceLocation, Playback> entries) {
    public static final int MAX_LAYERS = 16;
    public static final StreamCodec<FriendlyByteBuf, AnimationLayers> CODEC = StreamCodec.ofMember(AnimationLayers::encode, AnimationLayers::decode);
    private static final Comparator<Map.Entry<ResourceLocation, Playback>> ORDER = Comparator
            .<Map.Entry<ResourceLocation, Playback>>comparingInt(entry -> entry.getValue().priority())
            .thenComparing(Map.Entry::getKey);
    public static final AnimationLayers EMPTY = new AnimationLayers(Map.of());

    public AnimationLayers {
        if (entries.size() > MAX_LAYERS) throw new IllegalArgumentException("动画层过多");
        var ordered = new LinkedHashMap<ResourceLocation, Playback>();
        entries.entrySet().stream().sorted(ORDER).forEach(entry -> ordered.put(entry.getKey(), entry.getValue()));
        entries = Collections.unmodifiableMap(ordered);
    }

    public AnimationLayers active(long now) {
        for (var playback : entries.values()) {
            if (playback.expired(now)) {
                var remaining = new HashMap<>(entries);
                remaining.values().removeIf(value -> value.expired(now));
                return new AnimationLayers(remaining);
            }
        }
        return this;
    }

    public static Iterable<Map.Entry<ResourceLocation, Playback>> ordered(AnimationLayers synced, AnimationLayers local, long now) {
        var server = synced.active(now).entries;
        var client = local.active(now).entries;
        if (server.isEmpty() || client.isEmpty()) return (server.isEmpty() ? client : server).entrySet();
        var ordered = new ArrayList<>(server.entrySet());
        for (var entry : client.entrySet()) {
            if (!server.containsKey(entry.getKey())) ordered.add(entry);
        }
        ordered.sort(ORDER);
        return ordered;
    }

    public @Nullable AnimationTimeline select(AnimationLayers local, long now, Map<ResourceLocation, AnimationClip> clips,
                                               Predicate<AnimationClip> accepts) {
        Playback selected = null;
        for (var entry : ordered(this, local, now)) {
            var playback = entry.getValue();
            if (playback.weight() == 0) continue;
            var clip = clips.get(playback.animation());
            if (clip != null && accepts.test(clip)) selected = playback;
        }
        return selected == null ? null : new AnimationTimeline(clips.get(selected.animation()), selected);
    }

    private void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(entries.size());
        entries.forEach((layer, playback) -> {
            buffer.writeResourceLocation(layer);
            buffer.writeResourceLocation(playback.animation());
            buffer.writeVarLong(playback.start());
            buffer.writeVarInt(playback.priority());
            buffer.writeVarInt(playback.lifetime());
            buffer.writeFloat(playback.speed());
            buffer.writeFloat(playback.weight());
        });
    }

    private static AnimationLayers decode(FriendlyByteBuf buffer) {
        int size = buffer.readVarInt();
        if (size < 0 || size > MAX_LAYERS) throw new IllegalArgumentException("动画层数量无效");
        var entries = new HashMap<ResourceLocation, Playback>();
        for (int i = 0; i < size; i++) {
            var layer = buffer.readResourceLocation();
            var playback = new Playback(buffer.readResourceLocation(), buffer.readVarLong(), buffer.readVarInt(),
                    buffer.readVarInt(), buffer.readFloat(), buffer.readFloat());
            if (entries.put(layer, playback) != null) throw new IllegalArgumentException("重复动画层：" + layer);
        }
        return new AnimationLayers(entries);
    }
}
