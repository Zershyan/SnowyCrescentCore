package io.zershyan.sccore.api.message_queue;

import io.zershyan.sccore.api.message_queue.partition.QueuePartition;
import io.zershyan.sccore.api.message_queue.subscription.QueueConsumer;
import io.zershyan.sccore.api.message_queue.subscription.QueueSubscription;
import io.zershyan.sccore.registry.message_queue.DeliveryMode;
import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 运行时消息队列操作接口。
 *
 * <p>单个队列由一个默认通道（{@link #DEFAULT_PARTITION}）及任意数量按字符串键隔离的分区组成，
 * 每个分区内部严格保持 FIFO 顺序，所有读写操作均为线程安全。</p>
 *
 * <p>消费采用点对点出队语义：每条消息仅出队一次。若目标分区存在活跃的
 * {@link DeliveryMode#IMMEDIATE} 消费者，消息入队后会立刻排空并投递给全部匹配的即时消费者；
 * 否则消息留在队列中，可手动拉取或交由 {@link DeliveryMode#TICK} 消费者在主线程 Tick 阶段按限流轮询消费。</p>
 *
 * <p>运行时开始清理时，已有订阅失效。旧队列拒绝入队（返回 {@code false}），
 * 也不再接受订阅（抛出 {@link IllegalStateException}）。请从新的运行时获取队列。</p>
 *
 * @param <T> 队列承载的消息类型
 */
public interface MessageQueue<T> {
    /**
     * 未显式指定分区键时使用的默认分区键。
     */
    String DEFAULT_PARTITION = "";

    /**
     * 当前队列的注册表 ID。
     */
    ResourceLocation id();

    /**
     * 当前队列对应的不可变注册定义。
     */
    MessageQueueType<T> type();

    /**
     * 向指定分区尾部入队一条消息。
     *
     * <p>若达到单分区容量上限，将遵循 {@link MessageQueueType#overflowPolicy()}；
     * 若新分区导致超过 {@link MessageQueueType#maxPartitions()}，则直接拒绝并返回 {@code false}。</p>
     *
     * @param partitionKey 分区键，不可为 {@code null}
     * @param message      消息对象，不可为 {@code null}
     * @return 成功入队返回 {@code true}，被拒绝返回 {@code false}
     */
    boolean offer(String partitionKey, T message);

    /**
     * 向默认通道尾部入队一条消息。
     */
    default boolean offer(T message) {
        return offer(DEFAULT_PARTITION, message);
    }

    /**
     * 取出并移除指定分区队头的一条消息。
     *
     * @param partitionKey 分区键
     * @return 队头消息，分区为空时返回 {@code null}
     */
    @Nullable
    T poll(String partitionKey);

    /**
     * 取出并移除默认通道队头的一条消息。
     */
    default @Nullable T poll() {
        return poll(DEFAULT_PARTITION);
    }

    /**
     * 查看但不移除指定分区队头的一条消息。
     *
     * @param partitionKey 分区键
     * @return 队头消息，分区为空时返回 {@code null}
     */
    @Nullable
    T peek(String partitionKey);

    /**
     * 查看但不移除默认通道队头的一条消息。
     */
    default @Nullable T peek() {
        return peek(DEFAULT_PARTITION);
    }

    /**
     * 一次性取出并移除指定分区内的全部消息（按 FIFO 顺序）。
     *
     * @param partitionKey 分区键
     * @return 不可变消息列表，分区为空时返回空列表
     */
    List<T> drain(String partitionKey);

    /**
     * 一次性取出并移除默认通道内的全部消息。
     */
    default List<T> drain() {
        return drain(DEFAULT_PARTITION);
    }

    /**
     * 批量取出并移除指定分区内最多 {@code maxElements} 条消息（按 FIFO 顺序）。
     *
     * @param partitionKey 分区键
     * @param maxElements  最大取出条数，须 {@code >= 0}
     * @return 不可变消息列表
     */
    List<T> drain(String partitionKey, int maxElements);

    /**
     * 批量取出并移除默认通道内最多 {@code maxElements} 条消息。
     */
    default List<T> drain(int maxElements) {
        return drain(DEFAULT_PARTITION, maxElements);
    }

    /**
     * 查询指定分区当前积压的消息条数。
     */
    int size(String partitionKey);

    /**
     * 查询默认通道当前积压的消息条数。
     */
    default int size() {
        return size(DEFAULT_PARTITION);
    }

    /**
     * 判断指定分区当前是否为空。
     */
    boolean isEmpty(String partitionKey);

    /**
     * 判断默认通道当前是否为空。
     */
    default boolean isEmpty() {
        return isEmpty(DEFAULT_PARTITION);
    }

    /**
     * 清空指定分区中的所有消息。
     */
    void clear(String partitionKey);

    /**
     * 清空默认通道中的所有消息。
     */
    default void clear() {
        clear(DEFAULT_PARTITION);
    }

    /**
     * 查询当前队列所有分区的积压消息总数。
     */
    int totalSize();

    /**
     * 判断当前队列所有分区是否均为空。
     */
    boolean isAllEmpty();

    /**
     * 获取当前仍有未消费消息的活跃分区键快照。
     */
    Set<String> activePartitions();

    /**
     * 清空当前队列内所有分区的未消费消息（不取消已注册的消费者订阅）。
     */
    void clearAll();

    /**
     * 使用队列默认投递模式订阅全部分区的消息。
     */
    default QueueSubscription subscribe(QueueConsumer<T> consumer) {
        return subscribe(type().defaultDeliveryMode(), consumer);
    }

    /**
     * 使用指定投递模式订阅全部分区的消息。
     *
     * <p>若以 {@link DeliveryMode#IMMEDIATE} 模式订阅，本方法不会在订阅期间隐式回调历史积压；
     * 若需立刻处理已有积压，请在订阅完成后调用 {@link #dispatchPending()}。</p>
     *
     * @param mode     投递模式
     * @param consumer 消费者回调
     * @return 可用于取消订阅的句柄
     */
    QueueSubscription subscribe(DeliveryMode mode, QueueConsumer<T> consumer);

    /**
     * 使用队列默认投递模式订阅单个分区的消息。
     */
    default QueueSubscription subscribe(String partitionKey, Consumer<T> consumer) {
        return subscribe(partitionKey, type().defaultDeliveryMode(), consumer);
    }

    /**
     * 使用指定投递模式订阅单个分区的消息。
     *
     * @param partitionKey 目标分区键
     * @param mode         投递模式
     * @param consumer     消费者回调
     * @return 可用于取消订阅的句柄
     */
    QueueSubscription subscribe(String partitionKey, DeliveryMode mode, Consumer<T> consumer);

    /**
     * 立即将所有活跃分区中的积压消息派发给对应的 {@link DeliveryMode#IMMEDIATE} 消费者。
     * 没有匹配即时消费者的分区保持不动。
     */
    void dispatchPending();

    /**
     * 立即将指定分区中的积压消息派发给对应的 {@link DeliveryMode#IMMEDIATE} 消费者。
     * 若该分区没有匹配的即时消费者，则保持不动。
     *
     * @param partitionKey 目标分区键
     */
    void dispatchPending(String partitionKey);

    /**
     * 获取绑定到指定分区的轻量视图句柄。
     *
     * @param partitionKey 分区键
     * @return 分区视图
     */
    default QueuePartition<T> partition(String partitionKey) {
        return new QueuePartition<>(this, partitionKey);
    }
}
