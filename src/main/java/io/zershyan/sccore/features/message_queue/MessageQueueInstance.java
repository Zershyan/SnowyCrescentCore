package io.zershyan.sccore.features.message_queue;

import io.zershyan.sccore.api.message_queue.MessageQueue;
import io.zershyan.sccore.api.message_queue.subscription.QueueConsumer;
import io.zershyan.sccore.api.message_queue.subscription.QueueSubscription;
import io.zershyan.sccore.registry.message_queue.DeliveryMode;
import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import io.zershyan.sccore.registry.message_queue.OverflowPolicy;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * {@link MessageQueue} 的核心线程安全运行时实现。
 */
final class MessageQueueInstance<T> implements MessageQueue<T> {
    private static final Logger LOGGER = LoggerFactory.getLogger(MessageQueueInstance.class);

    private final ResourceLocation id;
    private final MessageQueueType<T> type;
    private final Object lock = new Object();
    private final Map<String, ArrayDeque<T>> partitions = new LinkedHashMap<>();
    private final Set<String> dispatchingPartitions = new HashSet<>();
    private final CopyOnWriteArrayList<SubscriptionEntry<T>> immediateConsumers = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<SubscriptionEntry<T>> tickConsumers = new CopyOnWriteArrayList<>();

    private final BooleanSupplier generationClosed;
    private final @Nullable AtomicBoolean persistenceDirty;
    private int roundRobinCursor;

    MessageQueueInstance(
            ResourceLocation id, MessageQueueType<T> type, BooleanSupplier generationClosed,
            @Nullable AtomicBoolean persistenceDirty
    ) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.generationClosed = generationClosed;
        this.persistenceDirty = persistenceDirty;
    }

    @Override
    public ResourceLocation id() {
        return id;
    }

    @Override
    public MessageQueueType<T> type() {
        return type;
    }

    @Override
    public boolean offer(String partitionKey, T message) {
        Objects.requireNonNull(partitionKey, "partitionKey");
        Objects.requireNonNull(message, "message");
        if (!type.messageClass().isInstance(message)) {
            throw new IllegalArgumentException(
                    "Queue " + id + " expects " + type.messageClass().getName()
                            + ", got " + message.getClass().getName()
            );
        }

        synchronized (lock) {
            if (generationClosed.getAsBoolean()) {
                return false;
            }
            ArrayDeque<T> deque = partitions.get(partitionKey);
            if (deque == null) {
                if (type.maxPartitions() > 0 && partitions.size() >= type.maxPartitions()) {
                    return false;
                }
                deque = new ArrayDeque<>();
                partitions.put(partitionKey, deque);
            } else if (type.maxCapacity() > 0 && deque.size() >= type.maxCapacity()) {
                if (type.overflowPolicy() == OverflowPolicy.REJECT) {
                    return false;
                }
                deque.pollFirst();
            }
            deque.addLast(message);
            markDirty();
        }
        if (hasMatchingConsumer(immediateConsumers, partitionKey)) {
            dispatchImmediate(partitionKey);
        }
        return true;
    }

    @Override
    public @Nullable T poll(String partitionKey) {
        Objects.requireNonNull(partitionKey, "partitionKey");
        return pollInternal(partitionKey);
    }

    @Override
    public @Nullable T peek(String partitionKey) {
        Objects.requireNonNull(partitionKey, "partitionKey");
        synchronized (lock) {
            ArrayDeque<T> deque = partitions.get(partitionKey);
            return deque == null ? null : deque.peekFirst();
        }
    }

    @Override
    public List<T> drain(String partitionKey) {
        return drain(partitionKey, Integer.MAX_VALUE);
    }

    @Override
    public List<T> drain(String partitionKey, int maxElements) {
        Objects.requireNonNull(partitionKey, "partitionKey");
        if (maxElements < 0) {
            throw new IllegalArgumentException("maxElements must be >= 0, got: " + maxElements);
        }
        if (maxElements == 0) {
            return List.of();
        }

        List<T> drained;
        synchronized (lock) {
            ArrayDeque<T> deque = partitions.get(partitionKey);
            if (deque == null || deque.isEmpty()) {
                return List.of();
            }
            int count = Math.min(maxElements, deque.size());
            drained = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                drained.add(deque.pollFirst());
            }
            if (deque.isEmpty()) {
                partitions.remove(partitionKey);
            }
            markDirty();
        }
        return List.copyOf(drained);
    }

    @Override
    public int size(String partitionKey) {
        Objects.requireNonNull(partitionKey, "partitionKey");
        synchronized (lock) {
            ArrayDeque<T> deque = partitions.get(partitionKey);
            return deque == null ? 0 : deque.size();
        }
    }

    @Override
    public boolean isEmpty(String partitionKey) {
        return size(partitionKey) == 0;
    }

    @Override
    public void clear(String partitionKey) {
        Objects.requireNonNull(partitionKey, "partitionKey");
        synchronized (lock) {
            ArrayDeque<T> deque = partitions.remove(partitionKey);
            if (deque != null && !deque.isEmpty()) {
                markDirty();
            }
        }
    }

    @Override
    public int totalSize() {
        synchronized (lock) {
            int sum = 0;
            for (ArrayDeque<T> deque : partitions.values()) {
                sum += deque.size();
            }
            return sum;
        }
    }

    @Override
    public boolean isAllEmpty() {
        synchronized (lock) {
            return partitions.isEmpty();
        }
    }

    @Override
    public Set<String> activePartitions() {
        synchronized (lock) {
            return Set.copyOf(partitions.keySet());
        }
    }

    @Override
    public void clearAll() {
        synchronized (lock) {
            if (!partitions.isEmpty()) {
                partitions.clear();
                markDirty();
            }
        }
    }

    @Override
    public QueueSubscription subscribe(DeliveryMode mode, QueueConsumer<T> consumer) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(consumer, "consumer");
        return registerSubscription(null, mode, consumer);
    }

    @Override
    public QueueSubscription subscribe(String partitionKey, DeliveryMode mode, Consumer<T> consumer) {
        Objects.requireNonNull(partitionKey, "partitionKey");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(consumer, "consumer");
        return registerSubscription(partitionKey, mode, (key, message) -> consumer.accept(message));
    }

    @Override
    public void dispatchPending() {
        if (immediateConsumers.isEmpty()) {
            return;
        }
        for (String key : activePartitions()) {
            dispatchImmediate(key);
        }
    }

    @Override
    public void dispatchPending(String partitionKey) {
        Objects.requireNonNull(partitionKey, "partitionKey");
        dispatchImmediate(partitionKey);
    }

    /**
     * 主线程 Tick 驱动：对有匹配 {@link DeliveryMode#TICK} 消费者的非空分区按轮询策略限流投递。
     */
    void tickDispatch() {
        if (tickConsumers.isEmpty()) {
            return;
        }

        List<String> keys = new ArrayList<>();
        int initialPending = 0;
        synchronized (lock) {
            if (partitions.isEmpty()) {
                return;
            }
            for (Map.Entry<String, ArrayDeque<T>> entry : partitions.entrySet()) {
                String key = entry.getKey();
                ArrayDeque<T> deque = entry.getValue();
                if (!deque.isEmpty() && hasMatchingConsumer(tickConsumers, key)) {
                    keys.add(key);
                    initialPending += deque.size();
                }
            }
        }
        if (keys.isEmpty()) {
            return;
        }

        int limit = type.maxConsumePerTick() > 0 ? type.maxConsumePerTick() : initialPending;
        int index = Math.floorMod(roundRobinCursor, keys.size());
        int consumed = 0;

        while (consumed < limit && !keys.isEmpty()) {
            String key = keys.get(index);
            List<SubscriptionEntry<T>> consumers = collectMatchingConsumers(tickConsumers, key);
            if (consumers.isEmpty()) {
                keys.remove(index);
                if (!keys.isEmpty()) {
                    index %= keys.size();
                }
                continue;
            }

            T message = pollInternal(key);
            if (message == null) {
                keys.remove(index);
                if (!keys.isEmpty()) {
                    index %= keys.size();
                }
                continue;
            }

            invokeConsumers(consumers, key, message);
            consumed++;
            index = (index + 1) % keys.size();
        }

        roundRobinCursor = keys.isEmpty() ? 0 : index;
    }

    Map<String, List<T>> snapshotForSave() {
        synchronized (lock) {
            if (partitions.isEmpty()) {
                return Map.of();
            }
            Map<String, List<T>> snapshot = new LinkedHashMap<>(partitions.size());
            for (Map.Entry<String, ArrayDeque<T>> entry : partitions.entrySet()) {
                if (!entry.getValue().isEmpty()) {
                    snapshot.put(entry.getKey(), new ArrayList<>(entry.getValue()));
                }
            }
            return snapshot;
        }
    }

    /**
     * 将存档恢复的消息合并到对应分区队头，同时遵守容量与溢出策略。
     */
    void restoreFromSavedData(Map<String, List<T>> restored) {
        if (restored.isEmpty()) {
            return;
        }
        synchronized (lock) {
            for (Map.Entry<String, List<T>> entry : restored.entrySet()) {
                String key = entry.getKey();
                List<T> historical = entry.getValue();
                if (historical.isEmpty()) {
                    continue;
                }

                ArrayDeque<T> existing = partitions.get(key);
                if (existing == null && type.maxPartitions() > 0 && partitions.size() >= type.maxPartitions()) {
                    LOGGER.warn("Skip restoring partition '{}' of queue {}: maxPartitions ({}) reached",
                            key, id, type.maxPartitions());
                    continue;
                }

                List<T> merged = new ArrayList<>(historical.size() + (existing == null ? 0 : existing.size()));
                merged.addAll(historical);
                if (existing != null) {
                    merged.addAll(existing);
                }

                int maxCap = type.maxCapacity();
                if (maxCap > 0 && merged.size() > maxCap) {
                    if (type.overflowPolicy() == OverflowPolicy.DROP_OLDEST) {
                        merged = merged.subList(merged.size() - maxCap, merged.size());
                    } else {
                        merged = merged.subList(0, maxCap);
                    }
                }

                partitions.put(key, new ArrayDeque<>(merged));
            }
        }
    }

    /**
     * 生命周期结束时释放队列中的消息和订阅。
     */
    void shutdown() {
        synchronized (lock) {
            invalidateSubscriptions(immediateConsumers);
            invalidateSubscriptions(tickConsumers);
            partitions.clear();
            dispatchingPartitions.clear();
            roundRobinCursor = 0;
        }
    }

    private QueueSubscription registerSubscription(
            @Nullable String partitionKey,
            DeliveryMode mode,
            QueueConsumer<T> consumer
    ) {
        synchronized (lock) {
            if (generationClosed.getAsBoolean()) {
                throw new IllegalStateException("Message queue " + id + " has been shut down");
            }
            CopyOnWriteArrayList<SubscriptionEntry<T>> target =
                    mode == DeliveryMode.IMMEDIATE ? immediateConsumers : tickConsumers;
            SubscriptionEntry<T> entry = new SubscriptionEntry<>(partitionKey, consumer, target, generationClosed);
            target.add(entry);
            return entry;
        }
    }

    private static <T> void invalidateSubscriptions(CopyOnWriteArrayList<SubscriptionEntry<T>> subscriptions) {
        subscriptions.forEach(SubscriptionEntry::deactivate);
        subscriptions.clear();
    }

    private @Nullable T pollInternal(String partitionKey) {
        synchronized (lock) {
            ArrayDeque<T> deque = partitions.get(partitionKey);
            if (deque == null) {
                return null;
            }
            T message = deque.pollFirst();
            if (deque.isEmpty()) {
                partitions.remove(partitionKey);
            }
            if (message != null) {
                markDirty();
            }
            return message;
        }
    }

    private void dispatchImmediate(String partitionKey) {
        while (true) {
            if (!hasMatchingConsumer(immediateConsumers, partitionKey)) {
                return;
            }
            synchronized (lock) {
                ArrayDeque<T> deque = partitions.get(partitionKey);
                if (deque == null || deque.isEmpty() || !dispatchingPartitions.add(partitionKey)) {
                    return;
                }
            }
            try {
                while (true) {
                    List<SubscriptionEntry<T>> consumers = collectMatchingConsumers(immediateConsumers, partitionKey);
                    if (consumers.isEmpty()) {
                        break;
                    }
                    T message = pollInternal(partitionKey);
                    if (message == null) {
                        break;
                    }
                    invokeConsumers(consumers, partitionKey, message);
                }
            } finally {
                synchronized (lock) {
                    dispatchingPartitions.remove(partitionKey);
                }
            }
        }
    }

    private void invokeConsumers(List<SubscriptionEntry<T>> consumers, String partitionKey, T message) {
        for (SubscriptionEntry<T> entry : consumers) {
            if (!entry.isActive()) {
                continue;
            }
            try {
                entry.consumer.accept(partitionKey, message);
            } catch (Throwable throwable) {
                LOGGER.error("Message queue {} consumer failed on partition '{}'", id, partitionKey, throwable);
            }
        }
    }

    private void markDirty() {
        if (persistenceDirty != null) {
            persistenceDirty.set(true);
        }
    }

    private static <T> boolean hasMatchingConsumer(
            CopyOnWriteArrayList<SubscriptionEntry<T>> list,
            String partitionKey
    ) {
        for (SubscriptionEntry<T> entry : list) {
            if (entry.matches(partitionKey)) {
                return true;
            }
        }
        return false;
    }

    private static <T> List<SubscriptionEntry<T>> collectMatchingConsumers(
            CopyOnWriteArrayList<SubscriptionEntry<T>> list,
            String partitionKey
    ) {
        List<SubscriptionEntry<T>> matched = null;
        for (SubscriptionEntry<T> entry : list) {
            if (entry.matches(partitionKey)) {
                if (matched == null) {
                    matched = new ArrayList<>(2);
                }
                matched.add(entry);
            }
        }
        return matched == null ? List.of() : matched;
    }

    private static final class SubscriptionEntry<T> implements QueueSubscription {
        private final @Nullable String partitionKey;
        private final QueueConsumer<T> consumer;
        private final CopyOnWriteArrayList<SubscriptionEntry<T>> owner;
        private final BooleanSupplier generationClosed;
        private final AtomicBoolean active = new AtomicBoolean(true);

        private SubscriptionEntry(
                @Nullable String partitionKey,
                QueueConsumer<T> consumer,
                CopyOnWriteArrayList<SubscriptionEntry<T>> owner,
                BooleanSupplier generationClosed
        ) {
            this.partitionKey = partitionKey;
            this.consumer = consumer;
            this.owner = owner;
            this.generationClosed = generationClosed;
        }

        private boolean matches(String targetPartition) {
            return isActive() && (partitionKey == null || partitionKey.equals(targetPartition));
        }

        @Override
        public boolean isActive() {
            return active.get() && !generationClosed.getAsBoolean();
        }

        @Override
        public void unsubscribe() {
            if (deactivate()) {
                owner.remove(this);
            }
        }

        private boolean deactivate() {
            return active.compareAndSet(true, false);
        }
    }
}
