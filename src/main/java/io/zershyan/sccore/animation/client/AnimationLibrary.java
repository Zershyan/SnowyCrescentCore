package io.zershyan.sccore.animation.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.animation.AnimationClip;
import io.zershyan.sccore.api.animation.AnimationJson;
import io.zershyan.sccore.api.animation.RegisterAnimationsEvent;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.fml.ModLoader;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

final class AnimationLibrary extends SimplePreparableReloadListener<Map<ResourceLocation, AnimationClip>> {
    private static final FileToIdConverter FILES = FileToIdConverter.json("sccore/animations");
    private static Map<ResourceLocation, AnimationClip> clips = Map.of();

    static Map<ResourceLocation, AnimationClip> clips() {
        return clips;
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
        var event = new RegisterAnimationsEvent();
        ModLoader.postEvent(event);
        var merged = new HashMap<>(event.entries());
        merged.putAll(resources);
        clips = Map.copyOf(merged);
    }
}
