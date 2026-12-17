package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson.Document;
import io.zershyan.sccore.features.cinematics.CinematicCodecs;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;

final class CinematicCatalog {
    private static final FileToIdConverter FILES = FileToIdConverter.json("cinematics");
    private static final Map<ResourceManager, Scan> PREPARED = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<ResourceLocation, CinematicScene> javaScenes;
    private Map<ResourceLocation, Document> packs = Map.of();
    private Map<ResourceLocation, String> loadedSources = Map.of();
    private Map<ResourceLocation, Set<String>> resourceSources = Map.of();
    private Map<ResourceLocation, String> revisions = Map.of();
    private Set<ResourceLocation> ids;
    private List<ResourceLocation> orderedIds;
    private long generation;

    CinematicCatalog(Map<ResourceLocation, CinematicScene> javaScenes) {
        this.javaScenes = Map.copyOf(javaScenes);
        ids = this.javaScenes.keySet();
        orderedIds = ids.stream().sorted().toList();
    }

    void publish(ResourceManager resources) {
        Scan scan = PREPARED.remove(resources);
        if (scan != null) publish(scan);
    }

    void publish(Scan scan) {
        var next = new HashMap<>(scan.valid());
        var sources = new HashMap<>(scan.validSources());
        var digests = new HashMap<>(scan.revisions());
        for (ResourceLocation id : scan.discovered()) {
            if (next.containsKey(id) || !packs.containsKey(id)) continue;
            next.put(id, packs.get(id));
            if (loadedSources.containsKey(id)) sources.put(id, loadedSources.get(id));
            if (revisions.containsKey(id)) digests.put(id, revisions.get(id));
        }
        var activeIds = new HashSet<>(javaScenes.keySet());
        activeIds.addAll(next.keySet());
        packs = Map.copyOf(next);
        loadedSources = Map.copyOf(sources);
        revisions = Map.copyOf(digests);
        resourceSources = scan.resourceSources();
        ids = Set.copyOf(activeIds);
        orderedIds = ids.stream().sorted().toList();
        generation++;
    }

    @Nullable CinematicScene find(ResourceLocation id) {
        var pack = packs.get(id);
        return pack == null ? javaScenes.get(id) : pack.scene();
    }

    @Nullable Document document(ResourceLocation id) {
        var pack = packs.get(id);
        if (pack != null) return pack;
        var scene = javaScenes.get(id);
        return scene == null ? null : CinematicSceneJson.fromScene(scene);
    }

    Set<ResourceLocation> ids() { return ids; }
    List<ResourceLocation> orderedIds() { return orderedIds; }
    long generation() { return generation; }
    String source(ResourceLocation id) { return loadedSources.getOrDefault(id, "java"); }
    String revision(ResourceLocation id) { return revisions.getOrDefault(id, ""); }

    boolean hasExternal(ResourceLocation id) {
        return javaScenes.containsKey(id) || resourceSources.getOrDefault(id, Set.of()).stream()
                .anyMatch(source -> !CinematicEditorStorage.PACK_ID.equals(source));
    }

    record Scan(Set<ResourceLocation> discovered, Map<ResourceLocation, Document> valid,
                Map<ResourceLocation, String> validSources, Map<ResourceLocation, Set<String>> resourceSources,
                Map<ResourceLocation, String> revisions) {
        Scan(Set<ResourceLocation> discovered, Map<ResourceLocation, Document> valid) {
            this(discovered, valid, Map.of(), Map.of(), Map.of());
        }
    }

    static final class Listener extends SimplePreparableReloadListener<Scan> {
        @Override
        protected Scan prepare(ResourceManager manager, ProfilerFiller profiler) {
            var files = FILES.listMatchingResourceStacks(manager);
            Map<ResourceLocation, Document> valid = new HashMap<>();
            Map<ResourceLocation, String> sources = new HashMap<>();
            Map<ResourceLocation, Set<String>> allSources = new HashMap<>();
            Map<ResourceLocation, String> digests = new HashMap<>();
            files.forEach((file, stack) -> {
                var id = FILES.fileToId(file);
                allSources.put(id, stack.stream().map(resource -> resource.sourcePackId()).collect(Collectors.toUnmodifiableSet()));
                if (stack.isEmpty()) return;
                var resource = stack.getLast();
                try (InputStream input = resource.open()) {
                    byte[] data = input.readNBytes(CinematicCodecs.MAX_JSON_BYTES + 1);
                    valid.put(id, CinematicSceneJson.read(data));
                    sources.put(id, resource.sourcePackId());
                    if (CinematicEditorStorage.PACK_ID.equals(resource.sourcePackId())) digests.put(id, CinematicEditorStorage.digest(data));
                } catch (IOException | RuntimeException e) {
                    SCCore.LOGGER.warn("无法读取过场 {}（数据包 {}）：{}", file, resource.sourcePackId(), e.getMessage());
                }
            });
            return new Scan(Set.copyOf(allSources.keySet()), Map.copyOf(valid), Map.copyOf(sources), Map.copyOf(allSources), Map.copyOf(digests));
        }

        @Override
        protected void apply(Scan scan, ResourceManager manager, ProfilerFiller profiler) {
            PREPARED.put(manager, scan);
        }
    }
}
