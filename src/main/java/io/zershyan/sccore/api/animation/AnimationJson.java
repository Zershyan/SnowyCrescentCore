package io.zershyan.sccore.api.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import io.zershyan.sccore.api.animation.AnimationClip.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class AnimationJson {
    public static final int FORMAT_VERSION = 1;
    public static final int MAX_BYTES = 512 * 1024;

    public static AnimationClip read(InputStream stream) throws IOException {
        byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) throw new IOException("动画文件过大");
        return parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
    }

    public static AnimationClip read(String json) throws IOException {
        if (json.length() > MAX_BYTES || json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IOException("动画文件过大");
        return parse(json);
    }

    private static AnimationClip parse(String json) throws IOException {
        try (var reader = new JsonReader(new StringReader(json))) {
            int version = -1, duration = 0, loop = -1;
            var joints = new EnumMap<Joint, Map<Channel, List<Key>>>(Joint.class);
            var fields = new HashSet<String>();
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                if (!fields.add(field)) throw new IOException("重复字段：" + field);
                switch (field) {
                    case "format_version" -> version = number(reader).nextInt();
                    case "duration" -> duration = number(reader).nextInt();
                    case "loop_from" -> loop = number(reader).nextInt();
                    case "joints" -> readJoints(reader, joints);
                    case "author", "description" -> reader.nextString();
                    default -> throw new IOException("未知动画字段：" + field);
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT || version != FORMAT_VERSION) throw new IOException("动画版本或文档结构无效");
            return new AnimationClip(duration, loop, joints);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new IOException("动画数据无效：" + e.getMessage(), e);
        }
    }

    private static void readJoints(JsonReader reader, Map<Joint, Map<Channel, List<Key>>> joints) throws IOException {
        int count = 0;
        reader.beginObject();
        while (reader.hasNext()) {
            Joint joint = Joint.valueOf(reader.nextName().toUpperCase(Locale.ROOT));
            var tracks = new EnumMap<Channel, List<Key>>(Channel.class);
            if (joints.put(joint, tracks) != null) throw new IOException("重复关节：" + joint);
            reader.beginObject();
            while (reader.hasNext()) {
                Channel channel = Channel.valueOf(reader.nextName().toUpperCase(Locale.ROOT));
                var keys = new ArrayList<Key>();
                if (tracks.put(channel, keys) != null) throw new IOException("重复通道：" + channel);
                reader.beginArray();
                while (reader.hasNext()) {
                    if (++count > AnimationClip.MAX_KEYS) throw new IOException("关键帧过多");
                    reader.beginArray();
                    float tick = (float) number(reader).nextDouble();
                    float value = (float) number(reader).nextDouble();
                    Easing easing = reader.hasNext() ? Easing.valueOf(reader.nextString().toUpperCase(Locale.ROOT)) : Easing.LINEAR;
                    reader.endArray();
                    keys.add(new Key(tick, value, easing));
                }
                reader.endArray();
            }
            reader.endObject();
        }
        reader.endObject();
    }

    private static JsonReader number(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.NUMBER) throw new IOException("需要数值：" + reader.getPath());
        return reader;
    }

    public static String write(AnimationClip clip) {
        var root = new JsonObject();
        root.addProperty("format_version", FORMAT_VERSION);
        root.addProperty("duration", clip.duration());
        if (clip.loopFrom() >= 0) root.addProperty("loop_from", clip.loopFrom());
        var joints = new JsonObject();
        for (Joint joint : Joint.values()) {
            var tracks = clip.joints().get(joint);
            if (tracks == null) continue;
            var channels = new JsonObject();
            for (Channel channel : Channel.values()) {
                if (!tracks.containsKey(channel)) continue;
                var keys = new JsonArray();
                for (Key key : tracks.get(channel)) {
                    var tuple = new JsonArray();
                    tuple.add(key.tick());
                    tuple.add(key.value());
                    if (key.easing() != Easing.LINEAR) tuple.add(key.easing().name().toLowerCase(Locale.ROOT));
                    keys.add(tuple);
                }
                channels.add(channel.name().toLowerCase(Locale.ROOT), keys);
            }
            joints.add(joint.name().toLowerCase(Locale.ROOT), channels);
        }
        root.add("joints", joints);
        return root.toString();
    }
}
