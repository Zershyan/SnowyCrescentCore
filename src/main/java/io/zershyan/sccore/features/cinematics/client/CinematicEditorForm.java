package io.zershyan.sccore.features.cinematics.client;

import com.google.gson.JsonObject;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.features.cinematics.CinematicEditorFields.Field;
import io.zershyan.sccore.features.cinematics.CinematicEditorFields.Kind;
import io.zershyan.sccore.features.cinematics.CinematicEditorFields.Type;
import io.zershyan.sccore.features.cinematics.CinematicEditorIds;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import static io.zershyan.sccore.features.cinematics.client.CinematicEditorClient.text;

final class CinematicEditorForm extends Screen {
    private static final int TOP = 34;
    private static final int ROW = 25;
    private final CinematicEditorScreen parent;
    private final List<Field> fields;
    private List<Field> visibleFields = List.of();
    private final List<Kind> kinds;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final @Nullable Function<Map<String, String>, @Nullable Component> apply;
    private final @Nullable Consumer<Kind> add;
    private final @Nullable CinematicAnchor capture;
    private @Nullable Component error;
    private int first;

    CinematicEditorForm(CinematicEditorScreen parent, Kind kind, JsonObject initial, Function<Map<String, String>, @Nullable Component> apply) {
        this(parent, CinematicEditorScreen.kind(kind), kind.fields(), List.of(), apply, null, null);
        for (Field field : fields) values.put(field.key(), field.read(initial));
    }

    CinematicEditorForm(CinematicEditorScreen parent, List<Kind> kinds, Consumer<Kind> add) {
        this(parent, text("button.add_track"), List.of(), kinds, null, add, null);
    }

    CinematicEditorForm(CinematicEditorScreen parent, ResourceLocation id, Consumer<ResourceLocation> publish) {
        this(parent, text("publish.title"), List.of(field("id", Type.TEXT, id.toString())), List.of(), values -> {
            var target = ResourceLocation.tryParse(values.get("id").strip());
            if (target == null || !CinematicEditorIds.writable(target)) return text("document.error", "ID");
            parent.show(parent);
            publish.accept(target);
            return null;
        }, null, null);
    }

    CinematicEditorForm(CinematicEditorScreen parent, CinematicAnchor anchor, List<String> roles,
                        Function<StageSettings, @Nullable Component> apply, CinematicAnchor capture) {
        this(parent, text("capture.title"), List.of(new Field("preview_action", Type.CHOICE, "anchor", List.of("anchor", "bind", "mark", "clear"), false),
                roles.isEmpty() ? field("role", Type.TEXT, "") : new Field("role", Type.CHOICE, roles.getFirst(), roles, false),
                field("preview_origin", Type.VECTOR, vector(anchor.origin())), field("preview_yaw", Type.DECIMAL, Float.toString(anchor.yaw())),
                field("preview_point", Type.VECTOR, "")), List.of(), values -> {
            var action = StageAction.valueOf(values.get("preview_action").toUpperCase(Locale.ROOT));
            var origin = action == StageAction.ANCHOR ? position(values.get("preview_origin")) : null;
            var point = action == StageAction.MARK && !values.get("preview_point").isBlank() ? position(values.get("preview_point")) : null;
            float yaw = origin == null ? 0 : Float.parseFloat(values.get("preview_yaw"));
            if (!CinematicValidation.validAngle(yaw)) throw new IllegalArgumentException("preview_yaw");
            return apply.apply(new StageSettings(action, values.get("role"), origin == null ? null : new CinematicAnchor(origin, yaw), point));
        }, null, capture);
    }

    private CinematicEditorForm(CinematicEditorScreen parent, Component title, List<Field> fields, List<Kind> kinds,
                                @Nullable Function<Map<String, String>, @Nullable Component> apply, @Nullable Consumer<Kind> add,
                                @Nullable CinematicAnchor capture) {
        super(title);
        this.parent = parent;
        this.fields = fields;
        this.kinds = kinds;
        this.apply = apply;
        this.add = add;
        this.capture = capture;
        for (var field : fields) values.put(field.key(), field.fallback());
    }

    private static Field field(String key, Type type, String value) { return new Field(key, type, value, List.of(), value.isEmpty()); }
    enum StageAction { ANCHOR, BIND, MARK, CLEAR }
    record StageSettings(StageAction action, String role, @Nullable CinematicAnchor anchor, @Nullable Vec3 point) {}

    private static String vector(Vec3 point) { return point.x + ", " + point.y + ", " + point.z; }

    private static Vec3 position(String input) {
        var tag = new JsonObject();
        field("position", Type.VECTOR, "0,0,0").write(tag, input);
        var axes = tag.getAsJsonArray("position");
        var pos = new Vec3(axes.get(0).getAsDouble(), axes.get(1).getAsDouble(), axes.get(2).getAsDouble());
        if (!CinematicValidation.validPosition(pos)) throw new IllegalArgumentException("position");
        return pos;
    }

    private int left() { return (width - Math.min(width - 24, 390)) / 2; }
    private int visible() { return Math.max(1, (height - TOP - 54) / ROW); }

    private boolean showField(Field field) {
        String key = field.key();
        if (!"camera".equals(values.getOrDefault("perspective", "camera"))
                && (key.startsWith("aim.") || key.equals("interpolation") || key.equals("easing"))) return false;
        if (key.startsWith("transition.") && "0".equals(values.get("start"))) return false;
        int dot = key.lastIndexOf('.');
        if (dot < 0) return true;
        var base = key.substring(0, dot);
        if (!base.equals("transition") && !base.equals("options.exit")) return true;
        if (key.endsWith(".effect")) return true;
        if ("cut".equals(values.get(base + ".effect"))) return false;
        return key.endsWith(".ticks") || key.endsWith(".curve") || "bezier".equals(values.get(base + ".curve"));
    }

    private void cycle(Field field) {
        var key = field.key();
        int current = field.choices().indexOf(values.get(key));
        var next = field.choices().get(Math.floorMod(current + (hasShiftDown() ? -1 : 1), field.choices().size()));
        values.put(key, next);
        if (key.endsWith(".effect")) {
            String ticks = key.replace(".effect", ".ticks");
            if (next.equals("cut")) values.put(ticks, "0");
            else if ("0".equals(values.get(ticks))) {
                int duration = key.startsWith("options.") ? 16 : Math.clamp(readTick("end") - readTick("start"), 1, 16);
                values.put(ticks, Integer.toString(duration));
            }
        }
        rebuildWidgets();
    }

    private int readTick(String key) {
        try { return Integer.parseInt(values.get(key)); }
        catch (NumberFormatException ignored) { return 0; }
    }

    @Override
    protected void init() {
        visibleFields = fields.stream().filter(this::showField).toList();
        int left = left();
        int right = width - left;
        int valueX = width / 2 - 25;
        first = Math.clamp(first, 0, Math.max(0, Math.max(visibleFields.size(), kinds.size()) - visible()));
        for (int i = 0; i < visible() && first + i < visibleFields.size(); i++) {
            var field = visibleFields.get(first + i);
            int y = TOP + i * ROW;
            AbstractWidget widget;
            if (field.choices().isEmpty()) {
                var input = new EditBox(font, valueX, y, right - valueX, 20, label(field));
                input.setMaxLength(1024);
                input.setValue(values.get(field.key()));
                input.setResponder(value -> values.put(field.key(), value));
                widget = input;
            } else {
                widget = Button.builder(choiceLabel(field), button -> cycle(field)).bounds(valueX, y, right - valueX, 20).build();
            }
            addRenderableWidget(widget);
        }
        for (int i = 0; i < visible() && first + i < kinds.size(); i++) {
            var kind = kinds.get(first + i);
            addRenderableWidget(Button.builder(CinematicEditorScreen.kind(kind), ignored -> {
                if (add == null || !parent.live()) return;
                onClose();
                add.accept(kind);
            }).bounds(left, TOP + i * ROW, right - left, 20).build());
        }
        if (add == null) addRenderableWidget(Button.builder(text("button.apply"), ignored -> submit()).bounds(left, height - 29, 72, 20).build());
        var anchor = capture;
        if (anchor != null) addRenderableWidget(Button.builder(text("button.capture_anchor"), ignored -> {
            values.put("preview_action", "anchor");
            values.put("preview_origin", vector(anchor.origin()));
            values.put("preview_yaw", Float.toString(anchor.yaw()));
            rebuildWidgets();
        }).bounds(left + 76, height - 29, Math.max(10, right - left - 152), 20).build());
        addRenderableWidget(Button.builder(text("button.back"), ignored -> onClose()).bounds(right - 72, height - 29, 72, 20).build());
    }

    private Component choiceLabel(Field field) {
        var value = values.get(field.key());
        if (field.key().equals("perspective") || field.key().equals("options.hud") || field.key().endsWith(".effect") || field.key().endsWith(".curve")) {
            return text("choice." + value);
        }
        return field.key().equals("preview_action") ? text("capture.action." + value) : Component.literal(value);
    }

    static Component label(Field field) { return text("field." + field.key()); }

    private void submit() {
        if (!parent.live() || apply == null) return;
        try {
            error = apply.apply(Map.copyOf(values));
            if (error == null && getMinecraft().screen == this) onClose();
        } catch (RuntimeException exception) {
            error = text("document.error", CinematicEditorScreen.detail(exception));
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        graphics.fill(0, 0, width, height, 0xee17212b);
        graphics.drawCenteredString(font, title, width / 2, 14, 0xffedf5ff);
        for (int i = 0; i < visible() && first + i < visibleFields.size(); i++) {
            String label = label(visibleFields.get(first + i)).getString();
            graphics.drawString(font, font.plainSubstrByWidth(label, width / 2 - 29 - left()), left(), TOP + i * ROW + 6, 0xffc8d6e8);
        }
        if (error != null) graphics.drawString(font, font.plainSubstrByWidth(error.getString(), width - left() * 2), left(), height - 43, 0xffffa584);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return false;
        int changed = Mth.clamp(first + (vertical > 0 ? -1 : 1), 0, Math.max(0, Math.max(visibleFields.size(), kinds.size()) - visible()));
        if (changed != first) { first = changed; rebuildWidgets(); }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ENTER && add == null) { submit(); return true; }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override public void onClose() { parent.show(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
