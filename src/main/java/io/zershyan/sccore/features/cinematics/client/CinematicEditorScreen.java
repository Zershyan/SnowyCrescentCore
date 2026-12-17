package io.zershyan.sccore.features.cinematics.client;

import com.google.gson.JsonObject;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson.Document;
import io.zershyan.sccore.features.cinematics.CinematicEditorDraft;
import io.zershyan.sccore.features.cinematics.CinematicEditorFields.Kind;
import io.zershyan.sccore.features.cinematics.CinematicEditorTimeline;
import io.zershyan.sccore.features.cinematics.CinematicEditorTimeline.Ref;
import io.zershyan.sccore.features.cinematics.CinematicEditorTimeline.Row;
import io.zershyan.sccore.features.cinematics.CinematicEditorTimeline.Span;
import io.zershyan.sccore.features.cinematics.CinematicPresentation.TargetRef;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Target;

import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import static io.zershyan.sccore.features.cinematics.client.CinematicEditorClient.text;
import static io.zershyan.sccore.features.cinematics.CinematicCodecs.MAX_JSON_BYTES;

final class CinematicEditorScreen extends Screen {
    private static final int TOP = 70;
    private static final int ROW = 20;
    private static final int MARGIN = 8;
    private static final int CATALOG = 116;
    private static final int LABEL = 94;
    private static final int BOTTOM = 64;
    private static final int INSPECTOR = 162;
    private final CinematicEditorClient editor;
    private CinematicEditorDraft draft = CinematicEditorDraft.blank();
    private List<ResourceLocation> catalog = List.of();
    private List<Row> rows = List.of();
    private JsonObject document = draft.document();
    private List<Button> documentButtons = List.of();
    private Ref selection = Ref.SCENE;
    private int selectedRow;
    private int firstRow;
    private int firstId;
    private int next = -1;
    private int tick;
    private double zoom = 1;
    private int origin;
    private @Nullable Span dragging;
    private int dragTick;
    private int dragOffset;
    private boolean scrubbing;
    private boolean showingCatalog = true;
    private @Nullable CinematicAnchor previewAnchor;
    private final Map<String, TargetRef> bindings = new HashMap<>();
    private final Map<String, Target> markers = new HashMap<>();
    private @Nullable JsonObject clipboard;
    private @Nullable Kind clipboardKind;
    private Component message = text("hint");

    CinematicEditorScreen(CinematicEditorClient editor) {
        super(text("title"));
        this.editor = editor;
        refresh();
    }

    @Override
    protected void init() {
        var create = button(0, 24, "new", () -> discardThen(() -> setDraft(CinematicEditorDraft.blank())));
        var copy = button(1, 24, "duplicate", () -> {
            var duplicate = draft.copy(draft.id().withSuffix("_copy"));
            discardThen(() -> setDraft(duplicate));
        });
        var importJson = button(2, 24, "import", this::openExports);
        var export = button(3, 24, "export", this::exportFile);
        var publish = button(4, 24, "publish", () -> show(new CinematicEditorForm(this, draft.id(), this::publish)));
        button(5, 24, "catalog", () -> showingCatalog = !showingCatalog);
        button(6, 24, "close", this::onClose);
        var add = button(0, 46, "add", this::add);
        var edit = button(1, 46, "properties", this::properties);
        var remove = button(2, 46, "delete", this::delete);
        var undo = button(3, 46, "undo", this::undo);
        var redo = button(4, 46, "redo", this::redo);
        var preview = button(5, 46, "preview", this::preview);
        var play = button(6, 46, "preview_play", () -> startPreview(true));
        documentButtons = List.of(create, copy, importJson, export, publish, add, edit, remove, undo, redo, preview, play);
        refresh();
        tick();
    }

    private Button button(int index, int y, String key, Runnable action) {
        int step = Math.max(1, (width - MARGIN * 2) / 7);
        return addRenderableWidget(Button.builder(text("button." + key), ignored -> action.run())
                .tooltip(Tooltip.create(text("button." + key)))
                .bounds(MARGIN + index * step, y, Math.max(1, step - 3), 20).build());
    }

    @Override
    public void tick() {
        for (Button button : documentButtons) button.active = !editor.busy();
    }

    void list(List<ResourceLocation> ids, int next) {
        catalog = ids;
        this.next = next;
        firstId = 0;
    }

    void setDraft(CinematicEditorDraft draft) {
        this.draft = draft;
        tick = 0;
        origin = 0;
        firstRow = selectedRow = 0;
        selection = Ref.SCENE;
        bindings.clear();
        markers.clear();
        previewAnchor = null;
        refresh();
        status(text("document.loaded", draft.id().toString()));
        SCCore.LOGGER.debug("过场编辑器已打开草稿 {}", draft.id());
    }

    void published(ResourceLocation id, String source, String base, Document document) {
        draft.published(id, source, base, document);
        status(text("result.ok", id.toString()));
        SCCore.LOGGER.debug("过场编辑器已重新读取发布场景 {}", id);
    }

    void status(Component message) { this.message = message; }
    boolean live() { return editor.live(); }
    void show(Screen screen) { editor.show(screen); }
    void returnAt(int tick) { this.tick = Mth.clamp(tick, 0, duration()); }

    private void refresh() {
        document = draft.document();
        rows = CinematicEditorTimeline.rows(document);
        selectedRow = Mth.clamp(selectedRow, 0, rows.size() - 1);
        firstRow = Mth.clamp(firstRow, 0, Math.max(0, rows.size() - visibleRows()));
        tick = Mth.clamp(tick, 0, duration());
        origin = Mth.clamp(origin, 0, maxOrigin());
    }

    private int duration() { return draft.scene().durationTicks(); }
    private int visibleRows() { return Math.max(1, (height - TOP - BOTTOM) / ROW); }
    private int listBottom() { return TOP + ROW * visibleRows(); }
    private int timelineLeft() { return MARGIN + (showingCatalog ? CATALOG : 0); }
    private int timeLeft() { return timelineLeft() + LABEL; }
    private boolean showsInspector() { return width >= 550; }
    private int timelineRight() { return width - MARGIN - (showsInspector() ? INSPECTOR + MARGIN : 0); }
    private int timeWidth() { return Math.max(1, timelineRight() - timeLeft()); }
    private int window() { return Math.max(1, (int) Math.ceil(duration() / zoom)); }
    private int maxOrigin() { return Math.max(0, duration() - window()); }
    private int x(int at) { return timeLeft() + (int) Math.round((at - origin) * (double) timeWidth() / window()); }
    private int time(double x) { return Mth.clamp((int) Math.round(origin + (x - timeLeft()) * window() / timeWidth()), 0, duration()); }
    private Row row() { return rows.get(selectedRow); }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, 0xf0192029);
        var title = text("document.title", draft.id().toString(), draft.dirty() ? "*" : "", draft.scene().formatVersion());
        graphics.drawString(font, title, MARGIN, 10, 0xffe5efff);
        if (showingCatalog) renderCatalog(graphics, mouseX, mouseY);
        if (timelineRight() > timeLeft()) renderTimeline(graphics);
        if (showsInspector()) renderInspector(graphics);
        int bottom = listBottom() + 5;
        Component details = text("document.tick", tick, duration(), (int) (zoom * 100), selectionLabel());
        graphics.drawString(font, font.plainSubstrByWidth(details.getString(), width - MARGIN * 2), MARGIN, bottom, 0xffb7c6d9);
        if (!draft.source().isEmpty()) graphics.drawString(font, font.plainSubstrByWidth(text("document.source", draft.source()).getString(), width - MARGIN * 2), MARGIN, bottom + 12, 0xff8fa1b5);
        graphics.drawString(font, font.plainSubstrByWidth(message.getString(), width - MARGIN * 2), MARGIN, bottom + 25, 0xffffd48f);
        graphics.drawString(font, font.plainSubstrByWidth(text("hint.keys").getString(), width - MARGIN * 2), MARGIN, bottom + 39, 0xffa4b5c9);
    }

    private Component selectionLabel() { return kind(CinematicEditorTimeline.kind(document, selection)); }

    private void renderInspector(GuiGraphics graphics) {
        int left = timelineRight() + MARGIN;
        graphics.fill(left, TOP, width - MARGIN, listBottom(), 0xff101820);
        int x = left + 5;
        graphics.drawString(font, selectionLabel(), x, TOP + 6, 0xffe2ebf5);
        var kind = CinematicEditorTimeline.kind(document, selection);
        var item = CinematicEditorTimeline.get(document, selection);
        int y = TOP + 21;
        for (var field : kind.fields()) {
            if (y > listBottom() - 12) break;
            String content = CinematicEditorForm.label(field).getString() + ": " + field.read(item);
            graphics.drawString(font, font.plainSubstrByWidth(content, INSPECTOR - 10), x, y, 0xffb7c6d9);
            y += 13;
        }
    }

    private void renderCatalog(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(MARGIN, TOP, CATALOG, listBottom(), 0xff101820);
        int count = Math.max(0, visibleRows() - 1);
        for (int i = 0; i < count && firstId + i < catalog.size(); i++) {
            var id = catalog.get(firstId + i);
            int y = TOP + i * ROW;
            if (mouseX >= MARGIN && mouseX < CATALOG && mouseY >= y && mouseY < y + ROW) graphics.fill(MARGIN, y, CATALOG, y + ROW, 0xff364b5e);
            graphics.drawString(font, font.plainSubstrByWidth(id.toString(), CATALOG - MARGIN - 5), MARGIN + 3, y + 6,
                    id.equals(draft.id()) ? 0xff81d9ff : 0xffdae3ed);
        }
        int footer = listBottom() - ROW + 6;
        graphics.drawString(font, text("button.first"), MARGIN + 3, footer, 0xff93c9ee);
        if (next >= 0) graphics.drawString(font, text("button.next"), CATALOG / 2 + 4, footer, 0xff93c9ee);
    }

    private void renderTimeline(GuiGraphics graphics) {
        graphics.fill(timelineLeft(), TOP, timelineRight(), listBottom(), 0xff121b26);
        for (int i = 0; i < visibleRows() && firstRow + i < rows.size(); i++) {
            int index = firstRow + i;
            var row = rows.get(index);
            int y = TOP + i * ROW;
            graphics.fill(timelineLeft(), y, timelineRight(), y + ROW - 1, index == selectedRow ? 0xff314b64 : (index % 2 == 0 ? 0xff202d3b : 0xff243242));
            String label = kind(row.kind()).getString() + (row.label().isEmpty() ? "" : " " + row.label());
            graphics.drawString(font, font.plainSubstrByWidth(label, LABEL - 7), timelineLeft() + 3, y + 6, 0xffe2ebf5);
        }
        graphics.enableScissor(timeLeft(), TOP, timelineRight(), listBottom());
        int step = gridStep(window());
        for (int at = origin / step * step; at <= origin + window(); at += step) {
            graphics.vLine(x(at), TOP, listBottom() - 1, 0x508da7c1);
            graphics.drawString(font, Integer.toString(at), x(at) + 2, TOP + 6, 0xff9ab0c4);
        }
        for (int i = 0; i < visibleRows() && firstRow + i < rows.size(); i++) {
            int y = TOP + i * ROW;
            for (Span span : rows.get(firstRow + i).spans()) {
                int start = span == dragging ? dragTick : span.start();
                int left = x(start);
                int color = span.ref().equals(selection) ? 0xffffcc76 : span.point() ? 0xff89e5f8 : 0xff508fd1;
                if (span.point()) graphics.fill(left - 3, y + 5, left + 4, y + ROW - 5, color);
                else {
                    int end = span.ref().lane() == CinematicEditorTimeline.Lane.SHOTS ? span.end() : start + span.end() - span.start();
                    graphics.fill(left, y + 4, Math.max(left + 3, x(end)), y + ROW - 4, color);
                }
            }
        }
        graphics.vLine(x(tick), TOP, listBottom() - 1, 0xffff934c);
        graphics.disableScissor();
    }

    private static int gridStep(int window) {
        int result = 1;
        while (window / result > 12) result *= 2;
        return result;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button != 0 || editor.busy() || mouseY < TOP || mouseY >= listBottom()) return false;
        int index = (int) (mouseY - TOP) / ROW;
        if (showingCatalog && mouseX >= MARGIN && mouseX < CATALOG) {
            if (index == visibleRows() - 1) {
                if (mouseX < CATALOG / 2) editor.page(0);
                else if (next >= 0) editor.page(next);
            } else if (index + firstId < catalog.size()) discardThen(() -> editor.read(catalog.get(index + firstId)));
            return true;
        }
        if (showsInspector() && mouseX >= timelineRight() + MARGIN && mouseX < width - MARGIN) {
            properties();
            return true;
        }
        if (mouseX < timelineLeft() || mouseX >= timelineRight()) return false;
        if (index + firstRow >= rows.size()) return false;
        selectedRow = index + firstRow;
        var row = row();
        selection = row.ref();
        if (mouseX < timeLeft()) return true;
        tick = time(mouseX);
        for (Span span : row.spans().reversed()) {
            if (span.point() ? Math.abs(x(span.start()) - mouseX) <= 5 : mouseX >= x(span.start()) && mouseX <= Math.max(x(span.start()) + 3, x(span.end()))) {
                selection = span.ref();
                dragging = span;
                dragTick = span.start();
                dragOffset = tick - dragTick;
                return true;
            }
        }
        scrubbing = true;
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == 0 && dragging != null) {
            dragTick = Math.clamp(time(x) - dragOffset, 0, duration());
            tick = dragTick;
            return true;
        }
        if (button == 0 && scrubbing) { tick = time(x); return true; }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (button == 0 && dragging != null) {
            var span = dragging;
            dragging = null;
            if (dragTick != span.start()) edit(document -> CinematicEditorTimeline.move(document, span.ref(), dragTick));
            return true;
        }
        if (button == 0 && scrubbing) { scrubbing = false; return true; }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (y < TOP || y >= listBottom()) return super.mouseScrolled(x, y, horizontal, vertical);
        if (vertical == 0) return false;
        int delta = vertical > 0 ? -1 : 1;
        if (showingCatalog && x < CATALOG) firstId = Mth.clamp(firstId + delta, 0, Math.max(0, catalog.size() - visibleRows() + 1));
        else if (hasControlDown()) {
            int focus = time(x);
            double fraction = Mth.clamp((x - timeLeft()) / timeWidth(), 0, 1);
            zoom = Mth.clamp(zoom * Math.pow(1.25, -delta), 1, 32);
            origin = Mth.clamp((int) Math.round(focus - fraction * window()), 0, maxOrigin());
        } else if (hasShiftDown()) origin = Mth.clamp(origin + delta * Math.max(1, window() / 8), 0, maxOrigin());
        else firstRow = Mth.clamp(firstRow + delta, 0, Math.max(0, rows.size() - visibleRows()));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (!editor.busy()) {
            if (hasControlDown()) {
                switch (key) {
                    case GLFW.GLFW_KEY_Z -> { if (hasShiftDown()) redo(); else undo(); return true; }
                    case GLFW.GLFW_KEY_Y -> { redo(); return true; }
                    case GLFW.GLFW_KEY_C -> { if (hasShiftDown()) exportClipboard(); else copySelection(); return true; }
                    case GLFW.GLFW_KEY_V -> { if (hasShiftDown()) importClipboard(); else pasteSelection(); return true; }
                    default -> { }
                }
            }
            if (key == GLFW.GLFW_KEY_DELETE) { delete(); return true; }
            if (key == GLFW.GLFW_KEY_ENTER) { properties(); return true; }
            if (key == GLFW.GLFW_KEY_SPACE) { preview(); return true; }
            if (key == GLFW.GLFW_KEY_F) { editor.frame(); return true; }
            if (key == GLFW.GLFW_KEY_G) { captureCamera(); return true; }
            if (key == GLFW.GLFW_KEY_B) { stageSettings(); return true; }
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private void add() {
        var row = row();
        if (row.lane() != null) edit(document -> CinematicEditorTimeline.add(document, row, tick, null));
        else show(new CinematicEditorForm(this, CinematicEditorTimeline.ADD_TRACKS, kind -> edit(document -> CinematicEditorTimeline.addTrack(document, kind))));
    }

    private void properties() {
        var ref = selection;
        var kind = CinematicEditorTimeline.kind(document, ref);
        if (kind.fields().isEmpty()) { status(text("document.select_item")); return; }
        show(new CinematicEditorForm(this, kind, CinematicEditorTimeline.get(document, ref),
                values -> edit(documentCopy -> CinematicEditorTimeline.apply(documentCopy, ref, values)) ? null : message));
    }

    private void delete() { edit(document -> CinematicEditorTimeline.remove(document, selection)); }

    private void copySelection() {
        if (selection.lane() == null || selection.lane() == CinematicEditorTimeline.Lane.SHOTS) return;
        clipboard = CinematicEditorTimeline.get(document, selection).deepCopy();
        clipboardKind = CinematicEditorTimeline.kind(document, selection);
        status(text("document.copied"));
    }

    private void pasteSelection() {
        var row = row();
        if (clipboard == null || row.lane() == null || row.lane().kind() != clipboardKind) return;
        edit(document -> CinematicEditorTimeline.add(document, row, tick, clipboard));
    }

    private boolean edit(Function<JsonObject, Ref> update) {
        if (editor.busy() || !editor.live()) return false;
        try {
            selection = draft.edit(update);
            refresh();
            for (int i = 0; i < rows.size(); i++) {
                var row = rows.get(i);
                if (row.ref().equals(selection) || row.spans().stream().anyMatch(span -> span.ref().equals(selection))) {
                    selectedRow = i;
                    if (i < firstRow || i >= firstRow + visibleRows()) firstRow = i;
                    break;
                }
            }
            status(text("document.changed"));
            return true;
        } catch (RuntimeException exception) {
            status(text("document.error", detail(exception)));
            return false;
        }
    }

    private void undo() { if (draft.undo()) resetSelection(); }
    private void redo() { if (draft.redo()) resetSelection(); }
    private void resetSelection() {
        selection = Ref.SCENE;
        selectedRow = firstRow = 0;
        refresh();
        status(text("document.changed"));
    }

    private void publish(ResourceLocation id) {
        try {
            byte[] bytes = draft.export();
            confirm(text("publish.title"), text("publish.body", id.toString()), () -> editor.publish(id, draft.base(id), bytes));
        } catch (RuntimeException exception) {
            status(text("document.error", detail(exception)));
        }
    }

    private Path exports() { return getMinecraft().gameDirectory.toPath().resolve("sccore").resolve("cinematics"); }

    private void exportClipboard() {
        try {
            getMinecraft().keyboardHandler.setClipboard(new String(draft.export(), StandardCharsets.UTF_8));
            draft.markSaved();
            status(text("document.clipboard_exported"));
        } catch (RuntimeException exception) { status(text("document.error", detail(exception))); }
    }

    private void importClipboard() {
        var input = getMinecraft().keyboardHandler.getClipboard();
        if (input.length() > MAX_JSON_BYTES) { status(text("result.too_large", "JSON")); return; }
        discardThen(() -> {
            try {
                var scene = CinematicSceneJson.read(input.getBytes(StandardCharsets.UTF_8));
                setDraft(new CinematicEditorDraft(SCCore.id("imported_scene"), "", "", scene));
            } catch (IOException | RuntimeException exception) { status(text("document.error", detail(exception))); }
        });
    }

    private void openExports() {
        try {
            Path path = Files.createDirectories(exports());
            Util.getPlatform().openPath(path);
            status(text("document.drop"));
        } catch (IOException exception) { status(text("document.error", detail(exception))); }
    }

    private void exportFile() {
        try {
            Path folder = Files.createDirectories(exports());
            String name = draft.id().toString().replace(':', '_').replace('/', '_');
            Path output = folder.resolve(name + ".json");
            for (int i = 2; Files.exists(output); i++) output = folder.resolve(name + "-" + i + ".json");
            Files.write(output, draft.export(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            draft.markSaved();
            status(text("document.exported", output.getFileName().toString()));
        } catch (IOException | RuntimeException exception) { status(text("document.error", detail(exception))); }
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (files.size() != 1 || editor.busy() || !editor.live()) { status(text("document.drop")); return; }
        Path path = files.getFirst();
        discardThen(() -> importFile(path));
    }

    private void importFile(Path path) {
        try {
            if (!Files.isRegularFile(path) || !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")) throw new IOException("JSON");
            try (InputStream stream = Files.newInputStream(path)) {
                var scene = CinematicSceneJson.read(stream.readNBytes(MAX_JSON_BYTES + 1));
                String name = path.getFileName().toString().toLowerCase(Locale.ROOT).replaceFirst("\\.json$", "").replaceAll("[^a-z0-9_-]", "_");
                var id = SCCore.id(name.isBlank() ? "imported_scene" : name.substring(0, Math.min(name.length(), 64)));
                setDraft(new CinematicEditorDraft(id, "", "", scene));
            }
        } catch (IOException | RuntimeException exception) { status(text("document.error", detail(exception))); }
    }

    private void preview() { startPreview(false); }

    private void startPreview(boolean play) {
        if (!editor.live() || editor.busy()) return;
        var stage = stage();
        var controller = CinematicController.INSTANCE;
        if (stage == null || !controller.startPreview(draft.scene(), stage, tick == duration() && play ? 0 : tick, play)) {
            status(text("preview.unavailable"));
            return;
        }
        var local = controller.preview();
        if (local != null) show(new CinematicPreviewScreen(this, local));
    }

    private @Nullable CinematicPreviewStage stage() {
        var anchor = previewAnchor;
        var player = getMinecraft().player;
        if (anchor == null) {
            if (player == null) return null;
            anchor = new CinematicAnchor(player.position(), Mth.wrapDegrees(player.getYRot()));
        }
        return new CinematicPreviewStage(anchor, bindings, markers);
    }

    private void captureCamera() {
        var mc = getMinecraft();
        var localStage = stage();
        var level = mc.level;
        var camera = mc.gameRenderer.getMainCamera();
        if (localStage == null || level == null || !camera.isInitialized()) return;
        var shots = CinematicSampler.camera(draft.scene()).shots();
        int shotIndex = 0;
        for (int i = 1; i < shots.size() && shots.get(i).start() <= tick; i++) shotIndex = i;
        var shot = shots.get(shotIndex);
        var anchor = switch (shot.space().kind()) {
            case WORLD -> CinematicAnchor.WORLD;
            case SCENE -> localStage.anchor();
            case ACTOR -> {
                var role = shot.space().role();
                var target = role == null ? null : localStage.target(level, role, 1);
                yield target == null ? null : target.anchor();
            }
        };
        if (anchor == null) { status(text("preview.unavailable")); return; }
        var coordinates = anchor.toLocal(camera.getPosition());
        var fields = Map.of("position", vector(coordinates), "yaw", Float.toString(Mth.wrapDegrees(camera.getYRot() - anchor.yaw())),
                "pitch", Float.toString(camera.getXRot()), "roll", Float.toString(camera.getRoll()), "fov", Integer.toString(mc.options.fov().get()));
        int targetShot = shotIndex;
        if (edit(document -> CinematicEditorTimeline.capture(document, targetShot, tick, fields))) previewAnchor = localStage.anchor();
    }

    private static String vector(Vec3 point) { return point.x + ", " + point.y + ", " + point.z; }

    private void stageSettings() {
        var localStage = stage();
        var mc = getMinecraft();
        if (localStage == null) return;
        var camera = mc.gameRenderer.getMainCamera();
        var hit = mc.hitResult;
        var player = mc.player;
        var roles = CinematicSampler.bindingRoles(draft.scene()).stream().sorted().toList();
        show(new CinematicEditorForm(this, localStage.anchor(), roles, settings -> {
            var role = settings.role();
            switch (settings.action()) {
                case ANCHOR -> {
                    if (settings.anchor() != null) previewAnchor = settings.anchor();
                }
                case BIND -> {
                    if (!roles.contains(role)) return text("capture.role_required");
                    var entity = hit instanceof EntityHitResult result ? result.getEntity() : player;
                    if (entity == null || entity.isRemoved() || !entity.isAlive()) return text("preview.unavailable");
                    bindings.put(role, new TargetRef(entity.getUUID(), entity.getId()));
                    markers.remove(role);
                }
                case MARK -> {
                    if (!roles.contains(role)) return text("capture.role_required");
                    Vec3 point = settings.point();
                    if (point == null) point = hit == null ? camera.getPosition() : hit.getLocation();
                    markers.put(role, new Target(new CinematicAnchor(point, 0), point));
                    bindings.remove(role);
                }
                case CLEAR -> {
                    if (!roles.contains(role)) return text("capture.role_required");
                    markers.remove(role);
                    bindings.remove(role);
                }
            }
            status(text("capture.saved"));
            return null;
        }, player == null ? localStage.anchor() : new CinematicAnchor(player.position(), Mth.wrapDegrees(player.getYRot()))));
    }

    private void confirm(Component title, Component body, Runnable action) {
        show(new ConfirmScreen(yes -> {
            if (!live()) return;
            show(this);
            if (yes) action.run();
        }, title, body) {
            @Override public boolean isPauseScreen() { return false; }
        });
    }

    private void discardThen(Runnable action) {
        if (!draft.dirty()) action.run();
        else confirm(text("discard.title"), text("discard.body"), action);
    }

    @Override public void onClose() { discardThen(editor::close); }
    @Override public boolean isPauseScreen() { return false; }

    static Component kind(Kind kind) { return text("kind." + kind.name().toLowerCase(Locale.ROOT)); }
    static String detail(Throwable exception) {
        String value = exception.getMessage();
        return value == null ? "?" : value.substring(0, Math.min(value.length(), 160));
    }
}
