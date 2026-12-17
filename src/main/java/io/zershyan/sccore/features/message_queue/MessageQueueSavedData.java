package io.zershyan.sccore.features.message_queue;

import com.mojang.serialization.Codec;
import io.zershyan.sccore.registry.SCCRegistries;
import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 服务端持久化消息队列的世界存档存储（挂载于主世界 {@code DimensionDataStorage}）。
 */
final class MessageQueueSavedData extends SavedData {
    static final String DATA_NAME = "sccore_message_queues";
    private static final String TAG_QUEUES = "queues";
    private static final String TAG_VALUE = "v";
    private static final Logger LOGGER = LoggerFactory.getLogger(MessageQueueSavedData.class);

    private final MessageQueueRuntime runtime;
    private final Map<String, CompoundTag> unloadedRawQueues = new LinkedHashMap<>();

    private MessageQueueSavedData(MessageQueueRuntime runtime) {
        this.runtime = runtime;
    }

    static Factory<MessageQueueSavedData> factory(MessageQueueRuntime runtime) {
        return new Factory<>(
                () -> new MessageQueueSavedData(runtime),
                (tag, registries) -> load(tag, registries, runtime)
        );
    }

    private static MessageQueueSavedData load(
            CompoundTag tag,
            HolderLookup.Provider registries,
            MessageQueueRuntime runtime
    ) {
        MessageQueueSavedData data = new MessageQueueSavedData(runtime);
        if (!tag.contains(TAG_QUEUES, Tag.TAG_COMPOUND)) {
            return data;
        }

        CompoundTag queuesTag = tag.getCompound(TAG_QUEUES);
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registries);

        for (String rawQueueId : queuesTag.getAllKeys()) {
            if (!queuesTag.contains(rawQueueId, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag partitionsTag = queuesTag.getCompound(rawQueueId);
            ResourceLocation queueId = ResourceLocation.tryParse(rawQueueId);
            MessageQueueType<?> type = queueId == null ? null : SCCRegistries.MESSAGE_QUEUE.get(queueId);

            if (type == null || !type.isPersistent() || !type.scope().supportsServer()) {
                // 保留未加载模组或已取消持久化队列的原始数据，避免重启误丢离线消息
                data.unloadedRawQueues.put(rawQueueId, partitionsTag.copy());
                continue;
            }

            restoreTypedQueue(runtime, queueId, type, partitionsTag, ops);
        }
        return data;
    }

    private static <T> void restoreTypedQueue(
            MessageQueueRuntime runtime,
            ResourceLocation queueId,
            MessageQueueType<T> type,
            CompoundTag partitionsTag,
            RegistryOps<Tag> ops
    ) {
        Codec<T> codec = type.codec();
        if (codec == null) {
            return;
        }

        Map<String, List<T>> restored = new LinkedHashMap<>();
        for (String partitionKey : partitionsTag.getAllKeys()) {
            if (!partitionsTag.contains(partitionKey, Tag.TAG_LIST)) {
                continue;
            }
            ListTag listTag = partitionsTag.getList(partitionKey, Tag.TAG_COMPOUND);
            List<T> messages = new ArrayList<>(listTag.size());
            for (int i = 0; i < listTag.size(); i++) {
                final int messageIndex = i;
                CompoundTag wrapper = listTag.getCompound(i);
                Tag valueTag = wrapper.get(TAG_VALUE);
                if (valueTag == null) {
                    continue;
                }
                codec.parse(ops, valueTag)
                        .resultOrPartial(err -> LOGGER.warn(
                                "Failed to decode message #{} in queue {} partition '{}': {}",
                                messageIndex, queueId, partitionKey, err
                        ))
                        .ifPresent(messages::add);
            }
            if (!messages.isEmpty()) {
                restored.put(partitionKey, messages);
            }
        }

        if (!restored.isEmpty()) {
            runtime.getOrCreateQueue(type).restoreFromSavedData(restored);
        }
    }

    @Override
    public void save(@NotNull File file, HolderLookup.@NotNull Provider registries) {
        // 先取走当前标记，保存快照期间发生的修改留给下次保存。
        if (runtime.consumeDirtyFlag()) {
            setDirty();
        }
        super.save(file, registries);
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        CompoundTag queuesTag = new CompoundTag();
        for (Map.Entry<String, CompoundTag> entry : unloadedRawQueues.entrySet()) {
            queuesTag.put(entry.getKey(), entry.getValue().copy());
        }

        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        for (MessageQueueInstance<?> queue : runtime.persistentQueues()) {
            CompoundTag partitionsTag = encodeTypedQueue(queue, ops);
            if (!partitionsTag.isEmpty()) {
                queuesTag.put(queue.id().toString(), partitionsTag);
            }
        }

        if (!queuesTag.isEmpty()) {
            tag.put(TAG_QUEUES, queuesTag);
        }
        return tag;
    }

    private static <T> CompoundTag encodeTypedQueue(MessageQueueInstance<T> queue, RegistryOps<Tag> ops) {
        Codec<T> codec = queue.type().codec();
        CompoundTag partitionsTag = new CompoundTag();
        if (codec == null) {
            return partitionsTag;
        }

        Map<String, List<T>> snapshot = queue.snapshotForSave();
        for (Map.Entry<String, List<T>> entry : snapshot.entrySet()) {
            String partitionKey = entry.getKey();
            List<T> messages = entry.getValue();
            if (messages.isEmpty()) {
                continue;
            }
            ListTag listTag = new ListTag();
            for (T message : messages) {
                codec.encodeStart(ops, message)
                        .resultOrPartial(err -> LOGGER.warn(
                                "Failed to encode message in queue {} partition '{}': {}",
                                queue.id(), partitionKey, err
                        ))
                        .ifPresent(encoded -> {
                            // 使用 CompoundTag 包装元素，规避 ListTag 不允许混合 Tag 类型的问题
                            CompoundTag wrapper = new CompoundTag();
                            wrapper.put(TAG_VALUE, encoded);
                            listTag.add(wrapper);
                        });
            }
            if (!listTag.isEmpty()) {
                partitionsTag.put(partitionKey, listTag);
            }
        }
        return partitionsTag;
    }
}
