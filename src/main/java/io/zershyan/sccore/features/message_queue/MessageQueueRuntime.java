package io.zershyan.sccore.features.message_queue;

import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.DimensionDataStorage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 单个逻辑端（或单个 {@link MinecraftServer} 实例）持有的消息队列集合。
 */
final class MessageQueueRuntime {
    private final boolean serverSide;
    private final ConcurrentHashMap<ResourceLocation, MessageQueueInstance<?>> queues = new ConcurrentHashMap<>();
    private final Object lifecycleLock = new Object();
    private final AtomicBoolean persistenceDirty = new AtomicBoolean();

    private AtomicBoolean generationClosed = new AtomicBoolean();
    private volatile boolean persistenceLoaded;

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

        synchronized (lifecycleLock) {
            if (generationClosed.get()) {
                throw new IllegalStateException("Message queue runtime has been shut down");
            }
            MessageQueueInstance<?> existing = queues.computeIfAbsent(id, key -> new MessageQueueInstance<>(
                    key, type, generationClosed::get, serverSide && type.isPersistent() ? persistenceDirty : null
            ));
            if (existing.type() != type) {
                throw new IllegalStateException("Queue id " + id + " is already bound to a different MessageQueueType");
            }
            return (MessageQueueInstance<T>) existing;
        }
    }

    /**
     * 在主世界就绪后加载 {@link MessageQueueSavedData}，恢复持久化队列。
     */
    void ensurePersistenceLoaded(MinecraftServer server) {
        if (!serverSide || persistenceLoaded) {
            return;
        }
        ServerLevel overworld = server.overworld();
        if (overworld != null) {
            ensurePersistenceLoaded(overworld.getDataStorage());
        }
    }

    void ensurePersistenceLoaded(DimensionDataStorage storage) {
        synchronized (lifecycleLock) {
            if (!serverSide || persistenceLoaded || generationClosed.get()) {
                return;
            }
            storage.computeIfAbsent(MessageQueueSavedData.factory(this), MessageQueueSavedData.DATA_NAME);
            persistenceLoaded = true;
        }
    }

    boolean consumeDirtyFlag() {
        return persistenceDirty.getAndSet(false);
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
        synchronized (lifecycleLock) {
            generationClosed.set(true);
            queues.values().forEach(MessageQueueInstance::shutdown);
            queues.clear();
            persistenceDirty.set(false);
            if (!serverSide) {
                generationClosed = new AtomicBoolean();
            }
        }
    }
}
