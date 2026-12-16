package io.zershyan.sccore.api.json;

import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/** 读取动画或过场文档中任意对象节点的命名空间扩展；不会执行扩展内容。 */
public final class JsonExtensions {
    /** 扩展不存在时返回空；存在但不满足调用方 Codec 时返回带扩展 ID 的错误。 */
    public static <T> DataResult<Optional<T>> read(JsonObject node, ResourceLocation id, Codec<T> codec) {
        var extensions = node.get("extensions");
        if (extensions == null) return DataResult.success(Optional.empty());
        if (!extensions.isJsonObject()) return DataResult.error(() -> "extensions 必须是对象");
        var value = extensions.getAsJsonObject().get(id.toString());
        if (value == null) return DataResult.success(Optional.empty());
        return codec.parse(JsonOps.INSTANCE, value.deepCopy()).map(Optional::of).mapError(error -> id + ": " + error);
    }
}
