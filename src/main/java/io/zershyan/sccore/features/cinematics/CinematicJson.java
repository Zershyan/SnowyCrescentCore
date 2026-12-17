package io.zershyan.sccore.features.cinematics;

import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import io.zershyan.sccore.util.json.JsonDocuments;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class CinematicJson {
    public static <T> T read(Codec<T> codec, byte[] bytes) throws IOException {
        var json = JsonDocuments.read(bytes, CinematicCodecs.MAX_JSON_BYTES);
        return codec.parse(JsonOps.INSTANCE, json).getOrThrow(IOException::new);
    }

    public static <T> byte[] write(Codec<T> codec, T value) {
        return codec.encodeStart(JsonOps.INSTANCE, value).getOrThrow().toString().getBytes(StandardCharsets.UTF_8);
    }
}
