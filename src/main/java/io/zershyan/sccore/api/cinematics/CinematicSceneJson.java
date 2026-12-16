package io.zershyan.sccore.api.cinematics;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.zershyan.sccore.cinematics.CinematicCodecs;
import io.zershyan.sccore.util.json.JsonDocuments;

import java.io.IOException;

/** 读写过场资源文档，不依赖游戏世界。可选扩展和未识别字段不参与播放，但会随文档保存。 */
public final class CinematicSceneJson {
    /** 读取 UTF-8 文档，校验唯一受支持的过场格式版本及其播放数据。 */
    public static Document read(byte[] bytes) throws IOException {
        var json = JsonDocuments.read(bytes, CinematicCodecs.MAX_JSON_BYTES);
        var version = json.get("format_version");
        if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()) {
            throw new IOException("format_version 必须是数字 " + CinematicScene.FORMAT_VERSION);
        }
        try {
            if (version.getAsBigDecimal().intValueExact() != CinematicScene.FORMAT_VERSION) {
                throw new IOException("不支持的过场格式版本: " + version);
            }
        } catch (ArithmeticException | NumberFormatException exception) {
            throw new IOException("无效的过场格式版本: " + version, exception);
        }
        var scene = CinematicCodecs.SCENE.parse(JsonOps.INSTANCE, json).getOrThrow(IOException::new);
        return new Document(scene, json);
    }

    /** 验证调用方编辑后的 JSON，返回独立快照；不就地改写输入。 */
    public static Document fromJson(JsonObject json) {
        try {
            return read(JsonDocuments.write(json, CinematicCodecs.MAX_JSON_BYTES));
        } catch (IOException exception) {
            throw new IllegalArgumentException(exception.getMessage(), exception);
        }
    }

    /** 将 Java 场景转换为文档；新文档只包含场景本身的数据。 */
    public static Document fromScene(CinematicScene scene) {
        var json = CinematicCodecs.SCENE.encodeStart(JsonOps.INSTANCE, scene).getOrThrow().getAsJsonObject();
        return new Document(scene, json);
    }

    /** 导出未丢弃未知字段的 UTF-8 文档；超过资源上限时拒绝写出。 */
    public static byte[] write(Document document) {
        return JsonDocuments.write(document.json, CinematicCodecs.MAX_JSON_BYTES);
    }

    public static final class Document {
        private final CinematicScene scene;
        private final JsonObject json;

        private Document(CinematicScene scene, JsonObject json) {
            this.scene = scene;
            this.json = json;
        }

        /** 供运行时使用的已校验模型，不含文档扩展。 */
        public CinematicScene scene() { return scene; }

        /** 完整 JSON 的独立副本，可编辑后交回 {@link CinematicSceneJson#fromJson(JsonObject)} 验证。 */
        public JsonObject json() { return json.deepCopy(); }

        @Override
        public boolean equals(Object other) {
            return this == other || other instanceof Document document && json.equals(document.json);
        }

        @Override
        public int hashCode() { return json.hashCode(); }
    }
}
