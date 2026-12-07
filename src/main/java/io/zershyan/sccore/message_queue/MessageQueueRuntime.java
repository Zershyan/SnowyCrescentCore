package io.zershyan.sccore.message_queue;

import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 单个逻辑端（或单个 {@link MinecraftServer} 实例）持有的消息队列集合。
 */
final class MessageQueueRuntime {
    private final boolean serverSide;
    private final ConcurrentHashMap<ResourceLocation, MessageQueueInstance<?>> queues = new ConcurrentHashMap<>();
    private final Object persistenceLock = new Object();

    private volatile @Nullable Runnable dirtyCallback;
    private volatile boolean persistenceBound;

    MessageQueueRuntime(boolean serverSide) {
        this.serverSide = serverSide;
    }

    @SuppressWarnings("unchecked")
    <T> MessageQueueInstance<T> getOrCreateQueue(MessageQueueType<T> type) {
        Objects.requireNonNull(type, "type");
        ResourceLocation id = type.id();
        if (id == null) {
            throw new IllegalStateException("MessageQueueType is not registered in SCCRegistries.MESSAGE_QUEUE");
        }
        if (serverSide && !type.scope().supportsServer()) {
            throw new IllegalStateException("MessageQueue " + id + " does not support server side (scope=" + type.scope() + ")");
        }
        if (!serverSide && !type.scope().supportsClient()) {
            throw new IllegalStateException("MessageQueue " + id + " does not support client side (scope=" + type.scope() + ")");
        }

        MessageQueueInstance<?> existing = queues.computeIfAbsent(id, key -> new MessageQueueInstance<>(key, type));
        if (existing.type() != type) {
            throw new IllegalStateException("Queue id " + id + " is already bound to a different MessageQueueType");
        }
        if (serverSide && type.isPersistent()) {
            Runnable callback = this.dirtyCallback;
            if (callback != null) {
                existing.bindDirtyCallback(callback);
            }
        }
        return (MessageQueueInstance<T>) existing;
    }

    /**
     * 在主世界就绪后绑定并加载 {@link MessageQueueSavedData}，确保持久化队列自动恢复与落盘。
     */
    void ensurePersistenceLoaded(MinecraftServer server) {
        if (!serverSide || persistenceBound) {
            return;
        }
        synchronized (persistenceLock) {
            if (persistenceBound) {
                return;
            }
            ServerLevel overworld = server.overworld();
            if (overworld == null) {
                return;
            }

            boolean hasPreExistingPending = false;
            for (MessageQueueInstance<?> queue : queues.values()) {
                if (queue.type().isPersistent() && !queue.isAllEmpty()) {
                    hasPreExistingPending = true;
                    break;
                }
            }

            MessageQueueSavedData savedData = overworld.getDataStorage().computeIfAbsent(
                    MessageQueueSavedData.factory(this),
                    MessageQueueSavedData.DATA_NAME
            );
            Runnable callback = savedData::setDirty;
            this.dirtyCallback = callback;
            for (MessageQueueInstance<?> queue : queues.values()) {
                if (queue.type().isPersistent()) {
                    queue.bindDirtyCallback(callback);
                }
            }
            if (hasPreExistingPending) {
                savedData.setDirty();
            }
            // 加载与绑定全部完成后再置位，确保并发访问等待恢复完成
            persistenceBound = true;
        }
    }

    Collection<MessageQueueInstance<?>> persistentQueues() {
        List<MessageQueueInstance<?>> result = new ArrayList<>();
        for (MessageQueueInstance<?> queue : queues.values()) {
            if (queue.type().isPersistent()) {
                result.add(queue);
            }
        }
        return result;
    }

    void tick() {
        for (MessageQueueInstance<?> queue : queues.values()) {
            queue.tickDispatch();
        }
    }

    void clear() {
        synchronized (persistenceLock) {
            this.dirtyCallback = null;
            this.persistenceBound = false;
        }
        for (MessageQueueInstance<?> queue : queues.values()) {
            queue.shutdown();
        }
        queues.clear();
    }
}
