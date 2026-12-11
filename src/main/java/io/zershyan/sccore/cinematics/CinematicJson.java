package io.zershyan.sccore.cinematics;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class CinematicJson {
    private static final TypeAdapter<JsonElement> JSON = new Gson().getAdapter(JsonElement.class);

    private CinematicJson() {
    }

    public static <T> T read(Codec<T> codec, byte[] bytes) throws IOException {
        if (bytes.length == 0 || bytes.length > CinematicCodecs.MAX_JSON_BYTES) throw new IOException("过场 JSON 大小不受支持");
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        checkDepth(text);
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            JsonElement json = JSON.read(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("JSON 根值之后有多余数据");
            return codec.parse(JsonOps.INSTANCE, json).getOrThrow();
        }
    }

    private static void checkDepth(String text) throws IOException {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char token = text.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (token == '\\') escaped = true;
                else if (token == '"') quoted = false;
            } else if (token == '"') quoted = true;
            else if (token == '{' || token == '[') {
                if (++depth > 48) throw new IOException("过场 JSON 嵌套过深");
            } else if ((token == '}' || token == ']') && --depth < 0) {
                throw new IOException("过场 JSON 的结构无效");
            }
        }
    }

    public static <T> byte[] write(Codec<T> codec, T value) {
        return codec.encodeStart(JsonOps.INSTANCE, value).getOrThrow().toString().getBytes(StandardCharsets.UTF_8);
    }
}
