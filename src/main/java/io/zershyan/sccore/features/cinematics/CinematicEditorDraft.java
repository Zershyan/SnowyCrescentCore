package io.zershyan.sccore.features.cinematics;

import com.google.gson.JsonObject;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.*;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson.Document;
import io.zershyan.sccore.features.cinematics.CinematicEditorTimeline.Ref;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Function;

public final class CinematicEditorDraft {
    private static final int HISTORY_LIMIT = 64;
    private final ArrayDeque<Document> undo = new ArrayDeque<>();
    private final ArrayDeque<Document> redo = new ArrayDeque<>();
    private Document current;
    private Document saved;
    private ResourceLocation id;
    private String base;
    private String source;

    public CinematicEditorDraft(ResourceLocation id, String source, String base, CinematicScene scene) {
        this(id, source, base, CinematicSceneJson.fromScene(scene));
    }

    public CinematicEditorDraft(ResourceLocation id, String source, String base, Document document) {
        this.id = id;
        this.source = source;
        this.base = base;
        this.current = saved = document;
    }

    public static CinematicEditorDraft blank() {
        var shot = new Shot(0, 100, Space.SCENE, Interpolation.LINEAR, Easing.LINEAR, null,
                List.of(new CameraKey(0, new Vec3(0, 1.62, -3), 0, 0, 0, 70)));
        return new CinematicEditorDraft(SCCore.id("new_scene"), "", "", CinematicScene.builder(100).track(new CameraTrack(List.of(shot))).build());
    }

    public CinematicScene scene() { return current.scene(); }
    public ResourceLocation id() { return id; }
    public String source() { return source; }
    public String base(ResourceLocation target) { return id.equals(target) ? base : ""; }
    public boolean dirty() { return !current.equals(saved); }
    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public void markSaved() { saved = current; }

    public void published(ResourceLocation target, String packSource, String revision, Document published) {
        id = target;
        source = packSource;
        base = revision;
        saved = published;
    }

    public CinematicEditorDraft copy(ResourceLocation target) {
        return new CinematicEditorDraft(target, "", "", current);
    }

    public JsonObject document() { return current.json(); }

    public Ref edit(Function<JsonObject, Ref> action) {
        var document = document();
        Ref selection = action.apply(document);
        var next = CinematicSceneJson.fromJson(document);
        if (!current.equals(next)) {
            push(undo, current);
            redo.clear();
            current = next;
        }
        return selection;
    }

    public boolean undo() { return restore(undo, redo); }
    public boolean redo() { return restore(redo, undo); }

    private boolean restore(ArrayDeque<Document> from, ArrayDeque<Document> to) {
        if (from.isEmpty()) return false;
        push(to, current);
        current = from.removeLast();
        return true;
    }

    private static void push(ArrayDeque<Document> history, Document document) {
        if (history.size() == HISTORY_LIMIT) history.removeFirst();
        history.addLast(document);
    }

    public static CinematicScene decode(byte[] bytes) throws IOException {
        return CinematicSceneJson.read(bytes).scene();
    }

    public byte[] export() { return CinematicSceneJson.write(current); }
}
