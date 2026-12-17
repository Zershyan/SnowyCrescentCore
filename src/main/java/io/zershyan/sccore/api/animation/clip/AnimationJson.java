package io.zershyan.sccore.api.animation.clip;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.zershyan.sccore.api.animation.clip.AnimationClip.*;
import io.zershyan.sccore.util.json.JsonDocuments;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 动画资源的 V1 格式。已有元组关键帧不变；对象关键帧可携带可选字段。 */
public final class AnimationJson {
    public static final int FORMAT_VERSION = 1;
    public static final int MAX_BYTES = 512 * 1024;

    /** 加载播放数据；需要保留文档扩展时使用 {@link #readDocument(InputStream)}。 */
    public static AnimationClip read(InputStream stream) throws IOException {
        return readDocument(stream).clip();
    }

    /** 加载播放数据；需要保留文档扩展时使用 {@link #readDocument(String)}。 */
    public static AnimationClip read(String json) throws IOException {
        return readDocument(json).clip();
    }

    /** 读取有大小限制的 UTF-8 动画资源，不关闭调用方的流。 */
    public static Document readDocument(InputStream stream) throws IOException {
        return decode(JsonDocuments.read(stream.readNBytes(MAX_BYTES + 1), MAX_BYTES));
    }

    /** 读取并保留文档中的可选扩展、说明与关键帧数据。 */
    public static Document readDocument(String json) throws IOException {
        return decode(JsonDocuments.read(json, MAX_BYTES));
    }

    /** 验证修改后的动画文档，不就地改写输入。 */
    public static Document fromJson(JsonObject json) throws IOException {
        return decode(JsonDocuments.read(JsonDocuments.write(json, MAX_BYTES), MAX_BYTES));
    }

    /** 导出完整文档，不丢弃未识别的扩展。 */
    public static String writeDocument(Document document) {
        return new String(JsonDocuments.write(document.json, MAX_BYTES), StandardCharsets.UTF_8);
    }

    private static Document decode(JsonObject json) throws IOException {
        try {
            int version = number(json.get("format_version"), "format_version").getAsBigDecimal().intValueExact();
            if (version != FORMAT_VERSION) throw new IOException("不支持的动画格式版本: " + version);
            int duration = number(json.get("duration"), "duration").getAsBigDecimal().intValueExact();
            int loop = json.has("loop_from") ? number(json.get("loop_from"), "loop_from").getAsBigDecimal().intValueExact() : -1;
            var joints = new EnumMap<Joint, Map<Channel, List<Key>>>(Joint.class);
            var tracks = new TrackReader();
            for (var field : json.entrySet()) {
                switch (field.getKey()) {
                    case "joints" -> {
                        for (var joint : field.getValue().getAsJsonObject().entrySet()) {
                            if (joint.getKey().equals("extensions")) continue;
                            var id = name(Joint.class, joint.getKey());
                            if (joints.containsKey(id)) throw new IOException("重复关节：" + id);
                            joints.put(id, tracks.read(joint.getValue(), Channel.class));
                        }
                    }
                    case "author", "description" -> text(field.getValue(), field.getKey());
                    case "format_version", "duration", "loop_from", "movement", "camera", "extensions" -> { }
                    default -> throw new IOException("未知动画字段：" + field.getKey());
                }
            }
            var movement = tracks.optional(json.get("movement"), MovementChannel.class);
            var camera = tracks.optional(json.get("camera"), CameraChannel.class);
            return new Document(new AnimationClip(duration, loop, joints, movement, camera), json);
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException exception) {
            throw new IOException("动画数据无效：" + exception.getMessage(), exception);
        }
    }

    private static final class TrackReader {
        private int count;

        <C extends Enum<C>> Map<C, List<Key>> optional(JsonElement element, Class<C> type) throws IOException {
            return element == null ? Map.of() : read(element, type);
        }

        <C extends Enum<C>> Map<C, List<Key>> read(JsonElement element, Class<C> type) throws IOException {
            var tracks = new EnumMap<C, List<Key>>(type);
            for (var entry : element.getAsJsonObject().entrySet()) {
                if (entry.getKey().equals("extensions")) continue;
                var channel = name(type, entry.getKey());
                if (tracks.containsKey(channel)) throw new IOException("重复通道：" + channel);
                var keys = new ArrayList<Key>();
                for (var value : entry.getValue().getAsJsonArray()) {
                    if (++count > AnimationClip.MAX_KEYS) throw new IOException("关键帧过多");
                    keys.add(key(value));
                }
                tracks.put(channel, keys);
            }
            if (tracks.isEmpty()) throw new IOException("缺少动画通道：" + type.getSimpleName());
            return tracks;
        }
    }

    private static Key key(JsonElement element) throws IOException {
        if (element.isJsonArray()) {
            var values = element.getAsJsonArray();
            if (values.size() < 2 || values.size() > 3) throw new IOException("关键帧元组需要 2 或 3 项");
            return key(values.get(0), values.get(1), values.size() == 3 ? values.get(2) : null);
        }
        var object = element.getAsJsonObject();
        return key(object.get("tick"), object.get("value"), object.get("easing"));
    }

    private static Key key(JsonElement tick, JsonElement value, JsonElement easing) throws IOException {
        return new Key(number(tick, "tick").getAsFloat(), number(value, "value").getAsFloat(),
                easing == null ? Easing.LINEAR : name(Easing.class, text(easing, "easing")));
    }

    private static <T extends Enum<T>> T name(Class<T> type, String name) {
        return Enum.valueOf(type, name.toUpperCase(Locale.ROOT));
    }

    private static JsonElement number(JsonElement value, String field) throws IOException {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IOException("动画字段必须是数值：" + field);
        }
        return value;
    }

    private static String text(JsonElement value, String field) throws IOException {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) throw new IOException("动画字段必须是文本：" + field);
        return value.getAsString();
    }

    /** 将纯播放模型写成原有的紧凑元组格式，不包含文档扩展。 */
    public static String write(AnimationClip clip) {
        var root = new JsonObject();
        root.addProperty("format_version", FORMAT_VERSION);
        root.addProperty("duration", clip.duration());
        if (clip.loopFrom() >= 0) root.addProperty("loop_from", clip.loopFrom());
        if (!clip.joints().isEmpty()) {
            var joints = new JsonObject();
            for (Joint joint : Joint.values()) {
                var tracks = clip.joints().get(joint);
                if (tracks != null) joints.add(joint.name().toLowerCase(Locale.ROOT), writeTracks(tracks));
            }
            root.add("joints", joints);
        }
        if (!clip.movement().isEmpty()) root.add("movement", writeTracks(clip.movement()));
        if (!clip.camera().isEmpty()) root.add("camera", writeTracks(clip.camera()));
        return root.toString();
    }

    private static <C extends Enum<C>> JsonObject writeTracks(Map<C, List<Key>> tracks) {
        var channels = new JsonObject();
        new EnumMap<>(tracks).forEach((channel, track) -> {
            var keys = new JsonArray();
            for (Key key : track) {
                var tuple = new JsonArray();
                tuple.add(key.tick());
                tuple.add(key.value());
                if (key.easing() != Easing.LINEAR) tuple.add(key.easing().name().toLowerCase(Locale.ROOT));
                keys.add(tuple);
            }
            channels.add(channel.name().toLowerCase(Locale.ROOT), keys);
        });
        return channels;
    }

    public static final class Document {
        private final AnimationClip clip;
        private final JsonObject json;

        private Document(AnimationClip clip, JsonObject json) {
            this.clip = clip;
            this.json = json;
        }

        /** 不含扩展数据的播放快照。 */
        public AnimationClip clip() { return clip; }

        /** 完整 JSON 的独立副本，可通过 {@link AnimationJson#fromJson(JsonObject)} 生成修改后的文档。 */
        public JsonObject json() { return json.deepCopy(); }
    }
}
