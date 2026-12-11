package io.zershyan.sccore.cinematics;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.CinematicScene;
import io.zershyan.sccore.api.cinematics.CinematicScene.*;
import io.zershyan.sccore.cinematics.CinematicEditorTimeline.Ref;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Function;

public final class CinematicEditorDraft {
    private static final int HISTORY_LIMIT = 64;
    private final ArrayDeque<CinematicScene> undo = new ArrayDeque<>();
    private final ArrayDeque<CinematicScene> redo = new ArrayDeque<>();
    private CinematicScene scene;
    private CinematicScene saved;
    private ResourceLocation id;
    private String base;
    private String source;

    public CinematicEditorDraft(ResourceLocation id, String source, String base, CinematicScene scene) {
        this.id = id;
        this.source = source;
        this.base = base;
        this.scene = saved = scene;
    }

    public static CinematicEditorDraft blank() {
        var shot = new Shot(0, 100, Space.SCENE, Interpolation.LINEAR, Easing.LINEAR, null,
                List.of(new CameraKey(0, new Vec3(0, 1.62, -3), 0, 0, 0, 70)));
        return new CinematicEditorDraft(SCCore.id("new_scene"), "", "", CinematicScene.builder(100).track(new CameraTrack(List.of(shot))).build());
    }

    public CinematicScene scene() { return scene; }
    public ResourceLocation id() { return id; }
    public String source() { return source; }
    public String base(ResourceLocation target) { return id.equals(target) ? base : ""; }
    public boolean dirty() { return !scene.equals(saved); }
    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public void markSaved() { saved = scene; }

    public void published(ResourceLocation target, String packSource, String revision, CinematicScene published) {
        id = target;
        source = packSource;
        base = revision;
        saved = published;
    }

    public CinematicEditorDraft copy(ResourceLocation target) {
        return new CinematicEditorDraft(target, "", "", scene);
    }

    public JsonObject document() {
        return CinematicCodecs.SCENE.encodeStart(JsonOps.INSTANCE, scene).getOrThrow().getAsJsonObject();
    }

    public Ref edit(Function<JsonObject, Ref> action) {
        var document = document();
        Ref selection = action.apply(document);
        document.addProperty("format_version", CinematicScene.FORMAT_VERSION);
        var next = CinematicCodecs.SCENE.parse(JsonOps.INSTANCE, document).getOrThrow();
        if (scene.formatVersion() == CinematicScene.LEGACY_FORMAT_VERSION && !CinematicScene.requiresV2(next.options(), next.tracks())) {
            next = new CinematicScene(next.durationTicks(), next.options(), next.tracks());
        }
        if (!scene.equals(next)) {
            push(undo, scene);
            redo.clear();
            scene = next;
        }
        return selection;
    }

    public boolean undo() { return restore(undo, redo); }
    public boolean redo() { return restore(redo, undo); }

    private boolean restore(ArrayDeque<CinematicScene> from, ArrayDeque<CinematicScene> to) {
        if (from.isEmpty()) return false;
        push(to, scene);
        scene = from.removeLast();
        return true;
    }

    private static void push(ArrayDeque<CinematicScene> history, CinematicScene scene) {
        if (history.size() == HISTORY_LIMIT) history.removeFirst();
        history.addLast(scene);
    }

    public static CinematicScene decode(byte[] bytes) throws IOException {
        return CinematicJson.read(CinematicCodecs.SCENE, bytes);
    }

    public byte[] export() {
        byte[] bytes = CinematicJson.write(CinematicCodecs.SCENE, scene);
        if (bytes.length > CinematicCodecs.MAX_JSON_BYTES) throw new IllegalArgumentException("过场 JSON 超过大小限制");
        return bytes;
    }
}
