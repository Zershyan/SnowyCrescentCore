package io.zershyan.sccore.features.cinematics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import io.zershyan.sccore.api.cinematics.scene.CinematicFraming;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.Perspective;
import io.zershyan.sccore.api.cinematics.scene.CinematicTransition;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class CinematicEditorFields {
    private CinematicEditorFields() {
    }

    public enum Kind {
        SCENE(null, withTransition("options.exit", CinematicTransition.RETURN,
                integer("duration_ticks", 100), choices("options.aspect", CinematicFraming.Aspect.values()),
                choices("options.hud", CinematicFraming.Hud.values()), integer("options.enter_ticks", CinematicFraming.DEFAULT.enterTicks()),
                flag("options.hide_hand", true), flag("options.restore_actor_pose", true),
                choice("options.skip", "disabled", "individual", "majority", "unanimous"))),
        CAMERA("sccore:camera"),
        SHOT(null, withTransition("transition", CinematicTransition.CUT,
                integer("start", 0), integer("end", 100), choices("perspective", Perspective.values()),
                choice("space.kind", "scene", "world", "actor"), text("space.role", ""),
                choice("interpolation", "linear", "catmull_rom"), choice("easing", "linear", "smoothstep", "ease_in", "ease_out"),
                vector("aim.point", ""), text("aim.role", ""), flag("aim.relative_to_scene", false))),
        CAMERA_KEY(null, integer("tick", 0), vector("position", "0, 2, -4"), decimal("yaw", 0), decimal("pitch", 0), decimal("roll", 0), decimal("fov", 70)),
        PLAYER_POSE("sccore:player_pose", text("role", "actor"), choice("space.kind", "scene", "world")),
        PLAYER_ANIMATION("sccore:player_animation", text("role", "actor")),
        POSE_KEY(null, integer("tick", 0), vector("position", "0, 0, 0"), decimal("yaw", 0), decimal("pitch", 0)),
        CLIP(null, integer("start", 0), integer("end", 20), text("animation", "sccore:waltz_lady")),
        NPC("sccore:npc", text("role", "guide"), choice("space.kind", "scene", "world"), flag("freeze_ai", true)),
        NPC_KEY(null, integer("tick", 0), vector("position", "0, 0, 0"), decimal("yaw", 0), decimal("head_yaw", 0), decimal("pitch", 0),
                choice("stance", "standing", "crouching", "swimming")),
        NPC_ACTION(null, integer("start", 0), integer("end", 20), text("action", "sccore:custom_action"), flag("optional", true)),
        VIRTUAL("sccore:virtual_actor", text("role", "puppet"), choice("model", "player", "villager"), choice("space.kind", "scene", "world")),
        EVENTS("sccore:events"),
        EVENT(null, integer("tick", 0), text("event", "sccore:marker")),
        VISUALS("sccore:presentation"),
        OVERLAY(null, integer("tick", 0), decimal("letterbox", .1), decimal("fade", 0)),
        SUBTITLE(null, integer("start", 0), integer("end", 20), text("text", "cinematic.sccore.stage.opening"), flag("translate", true)),
        SHAKE(null, integer("start", 0), integer("end", 20), decimal("degrees", 2), decimal("cycles_per_second", 3)),
        SOUND(null, integer("tick", 0), text("sound", "minecraft:block.note_block.chime"), vector("position", ""), decimal("volume", 1), decimal("pitch", 1)),
        PARTICLES(null, integer("tick", 0), text("particle", "minecraft:end_rod"), vector("position", "0, 1, 0"),
                vector("velocity", "0, 0, 0"), integer("count", 1), decimal("spread", 0)),
        ENVIRONMENT(null, integer("tick", 0), optionalInt("day_time"), optionalDecimal("rain"), optionalDecimal("thunder"),
                optionalInt("fog_color"), optionalDecimal("fog_distance"));

        private final @Nullable String id;
        private final List<Field> fields;

        Kind(@Nullable String id, Field... fields) {
            this.id = id;
            this.fields = List.of(fields);
        }

        public @Nullable String id() { return id; }
        public List<Field> fields() { return fields; }
        public boolean point() { return fields.stream().anyMatch(field -> field.key.equals("tick")); }
        public boolean interval() { return fields.stream().anyMatch(field -> field.key.equals("start")); }

        public JsonObject defaults() {
            var result = new JsonObject();
            if (id != null) result.addProperty("type", id);
            for (Field field : fields) field.write(result, field.fallback);
            return result;
        }

        public static Kind track(String id) {
            for (Kind kind : values()) if (id.equals(kind.id)) return kind;
            throw new IllegalArgumentException("未知的轨道类型");
        }
    }

    public record Field(String key, Type type, String fallback, List<String> choices, boolean optional) {
        public String read(JsonObject object) {
            if (key.equals("options.hud")) {
                var legacy = get(object, "options.hide_hud");
                if (legacy != null) return legacy.getAsBoolean() ? "hide" : "keep";
            }
            var value = get(object, key);
            if (value == null && key.equals("options.exit.ticks") && get(object, "options.exit") != null) return "0";
            if (value == null || value.isJsonNull()) return fallback;
            if (!value.isJsonArray()) return value.getAsString();
            var coordinates = new ArrayList<String>(3);
            for (JsonElement element : value.getAsJsonArray()) coordinates.add(element.getAsString());
            return String.join(", ", coordinates);
        }

        public void write(JsonObject object, String input) {
            if (input.isBlank() && optional) {
                put(object, key, null);
                return;
            }
            try {
                String value = input.strip();
                JsonElement parsed = switch (type) {
                    case TEXT -> new JsonPrimitive(input);
                    case INTEGER -> new JsonPrimitive(Integer.parseInt(value));
                    case DECIMAL -> new JsonPrimitive(number(value));
                    case FLAG, CHOICE -> {
                        if (!choices.contains(value)) throw new IllegalArgumentException();
                        yield type == Type.FLAG ? new JsonPrimitive(Boolean.parseBoolean(value)) : new JsonPrimitive(value);
                    }
                    case VECTOR -> {
                        String[] axes = value.split("\\s*,\\s*", -1);
                        if (axes.length != 3) throw new IllegalArgumentException();
                        var vector = new JsonArray();
                        for (String axis : axes) vector.add(number(axis));
                        yield vector;
                    }
                };
                put(object, key, parsed);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException(key, exception);
            }
        }
    }

    public enum Type { TEXT, INTEGER, DECIMAL, VECTOR, FLAG, CHOICE }

    private static double number(String value) {
        double number = Double.parseDouble(value);
        if (!Double.isFinite(number)) throw new IllegalArgumentException();
        return number;
    }

    private static @Nullable JsonElement get(JsonObject object, String key) {
        int separator = key.indexOf('.');
        if (separator < 0) return object.get(key);
        JsonElement parent = object.get(key.substring(0, separator));
        return parent == null ? null : get(parent.getAsJsonObject(), key.substring(separator + 1));
    }

    private static void put(JsonObject object, String key, @Nullable JsonElement value) {
        int separator = key.indexOf('.');
        if (separator < 0) {
            if (value == null) object.remove(key);
            else object.add(key, value);
            return;
        }
        String parentName = key.substring(0, separator);
        String child = key.substring(separator + 1);
        var parent = object.getAsJsonObject(parentName);
        if (parent == null) {
            if (value == null) return;
            parent = new JsonObject();
            object.add(parentName, parent);
        }
        put(parent, child, value);
        if (parent.isEmpty()) object.remove(parentName);
    }

    private static Field[] withTransition(String path, CinematicTransition value, Field... base) {
        var fields = new ArrayList<>(List.of(base));
        fields.add(path.equals("options.exit") ? choice(path + ".effect", "move", "cut")
                : choices(path + ".effect", CinematicTransition.Effect.values()));
        fields.add(integer(path + ".ticks", value.ticks()));
        fields.add(choices(path + ".curve", CinematicTransition.Curve.values()));
        fields.add(decimal(path + ".x1", value.x1()));
        fields.add(decimal(path + ".y1", value.y1()));
        fields.add(decimal(path + ".x2", value.x2()));
        fields.add(decimal(path + ".y2", value.y2()));
        return fields.toArray(Field[]::new);
    }

    private static Field choices(String key, StringRepresentable[] values) {
        var names = Arrays.stream(values).map(StringRepresentable::getSerializedName).toList();
        return new Field(key, Type.CHOICE, names.getFirst(), names, false);
    }

    private static Field text(String key, String fallback) { return new Field(key, Type.TEXT, fallback, List.of(), fallback.isEmpty()); }
    private static Field integer(String key, int fallback) { return new Field(key, Type.INTEGER, Integer.toString(fallback), List.of(), false); }
    private static Field optionalInt(String key) { return new Field(key, Type.INTEGER, "", List.of(), true); }
    private static Field decimal(String key, double fallback) { return new Field(key, Type.DECIMAL, Double.toString(fallback), List.of(), false); }
    private static Field optionalDecimal(String key) { return new Field(key, Type.DECIMAL, "", List.of(), true); }
    private static Field vector(String key, String fallback) { return new Field(key, Type.VECTOR, fallback, List.of(), fallback.isEmpty()); }
    private static Field flag(String key, boolean fallback) { return new Field(key, Type.FLAG, Boolean.toString(fallback), List.of("false", "true"), false); }
    private static Field choice(String key, String fallback, String... rest) {
        var options = new ArrayList<String>(1 + rest.length);
        options.add(fallback);
        options.addAll(List.of(rest));
        return new Field(key, Type.CHOICE, fallback, List.copyOf(options), false);
    }
}
