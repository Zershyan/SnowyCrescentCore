package io.zershyan.sccore.util.json;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class JsonDocuments {
    private static final int MAX_DEPTH = 48;
    private static final TypeAdapter<JsonElement> PRIMITIVE = new Gson().getAdapter(JsonElement.class);

    public static JsonObject read(byte[] bytes, int maxBytes) throws IOException {
        checkSize(bytes.length, maxBytes);
        return readText(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
    }

    public static JsonObject read(String text, int maxBytes) throws IOException {
        checkSize(text.length(), maxBytes);
        checkSize(text.getBytes(StandardCharsets.UTF_8).length, maxBytes);
        return readText(text);
    }

    public static byte[] write(JsonObject json, int maxBytes) {
        byte[] bytes = json.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxBytes) throw new IllegalArgumentException("JSON 长度超过 " + maxBytes + " 字节");
        return bytes;
    }

    private static void checkSize(int length, int maxBytes) throws IOException {
        if (length == 0 || length > maxBytes) throw new IOException("JSON 长度必须在 1 到 " + maxBytes + " 字节之间");
    }

    private static JsonObject readText(String text) throws IOException {
        try (var reader = new JsonReader(new StringReader(text))) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) throw new IOException("JSON 根值必须是对象");
            var root = readObject(reader, 0, false);
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("JSON 根值之后有多余数据");
            return root;
        }
    }

    private static JsonElement readValue(JsonReader reader, int depth, boolean opaque) throws IOException {
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> readObject(reader, depth, opaque);
            case BEGIN_ARRAY -> {
                checkDepth(reader, depth);
                var array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) array.add(readValue(reader, depth + 1, opaque));
                reader.endArray();
                yield array;
            }
            case STRING, NUMBER, BOOLEAN, NULL -> PRIMITIVE.read(reader);
            default -> throw new IOException("无效 JSON 值：" + reader.getPath());
        };
    }

    private static JsonObject readObject(JsonReader reader, int depth, boolean opaque) throws IOException {
        checkDepth(reader, depth);
        var object = new JsonObject();
        reader.beginObject();
        while (reader.hasNext()) {
            String name = reader.nextName();
            if (object.has(name)) throw new IOException("重复 JSON 字段：" + reader.getPath());
            boolean extension = !opaque && name.equals("extensions");
            String path = extension ? reader.getPath() : null;
            var value = readValue(reader, depth + 1, opaque || extension);
            if (extension) validateExtensions(value, path);
            object.add(name, value);
        }
        reader.endObject();
        return object;
    }

    private static void checkDepth(JsonReader reader, int depth) throws IOException {
        if (depth >= MAX_DEPTH) throw new IOException("JSON 嵌套过深：" + reader.getPath());
    }

    private static void validateExtensions(JsonElement value, String path) throws IOException {
        if (!value.isJsonObject()) throw new IOException(path + " 必须是对象");
        for (String key : value.getAsJsonObject().keySet()) {
            var id = ResourceLocation.tryParse(key);
            if (key.indexOf(':') < 1 || id == null || id.getPath().isEmpty()) {
                throw new IOException(path + " 下的扩展键必须是 modid:路径：" + key);
            }
        }
    }
}
