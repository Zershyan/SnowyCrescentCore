package io.zershyan.sccore.features.animation;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.clip.AnimationJson;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

public final class AnimationLibrary extends SimplePreparableReloadListener<Map<ResourceLocation, AnimationClip>> {
    private static final FileToIdConverter FILES = FileToIdConverter.json("sccore/animations");
    private final BiConsumer<ResourceManager, Map<ResourceLocation, AnimationClip>> publish;

    public AnimationLibrary(BiConsumer<ResourceManager, Map<ResourceLocation, AnimationClip>> publish) {
        this.publish = publish;
    }

    public static Map<ResourceLocation, AnimationClip> merge(Map<ResourceLocation, AnimationClip> registered,
                                                              Map<ResourceLocation, AnimationClip> resources) {
        var merged = new HashMap<>(registered);
        merged.putAll(resources);
        return Map.copyOf(merged);
    }

    @Override
    protected Map<ResourceLocation, AnimationClip> prepare(ResourceManager manager, ProfilerFiller profiler) {
        var result = new HashMap<ResourceLocation, AnimationClip>();
        FILES.listMatchingResources(manager).forEach((path, resource) -> {
            try (var stream = resource.open()) {
                result.put(FILES.fileToId(path), AnimationJson.read(stream));
            } catch (IOException | IllegalArgumentException e) {
                SCCore.LOGGER.warn("无法载入动画 {}：{}", path, e.getMessage());
            }
        });
        return result;
    }

    @Override
    protected void apply(Map<ResourceLocation, AnimationClip> resources, ResourceManager manager, ProfilerFiller profiler) {
        publish.accept(manager, resources);
    }
}
