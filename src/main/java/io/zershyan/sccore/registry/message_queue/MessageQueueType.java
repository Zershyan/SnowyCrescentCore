package io.zershyan.sccore.registry.message_queue;

import com.mojang.serialization.Codec;
import io.zershyan.sccore.registry.SCCRegistries;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * 注册到 {@link SCCRegistries#MESSAGE_QUEUE} 的不可变消息队列定义。
 *
 * <p>调用方应通过 {@code DeferredRegister.create(SCCRegistries.MESSAGE_QUEUE, modId)}
 * 注册本类实例，再经由 {@code SCCoreApi} 获取对应端侧的运行时队列。</p>
 *
 * @param <T> 队列承载的消息类型
 */
public final class MessageQueueType<T> {
    /**
     * 表示不限制容量、分区数或单 Tick 消费上限的常量。
     */
    public static final int UNBOUNDED = 0;
    public static final int DEFAULT_MAX_CAPACITY = 1024;
    public static final int DEFAULT_MAX_CONSUME_PER_TICK = 64;

    private final Class<T> messageClass;
    private final int maxCapacity;
    private final int maxPartitions;
    private final OverflowPolicy overflowPolicy;
    private final DeliveryMode defaultDeliveryMode;
    private final int maxConsumePerTick;
    private final QueueScope scope;
    private final @Nullable Codec<T> codec;

    private MessageQueueType(Builder<T> builder) {
        this.messageClass = builder.messageClass;
        this.maxCapacity = builder.maxCapacity;
        this.maxPartitions = builder.maxPartitions;
        this.overflowPolicy = builder.overflowPolicy;
        this.defaultDeliveryMode = builder.defaultDeliveryMode;
        this.maxConsumePerTick = builder.maxConsumePerTick;
        this.scope = builder.scope;
        this.codec = builder.codec;
    }

    /**
     * 创建消息队列类型的链式构造器。
     *
     * @param messageClass 队列承载的消息类型，用于运行期入队校验
     * @param <T>          消息泛型
     * @return 构造器实例
     */
    public static <T> Builder<T> builder(Class<T> messageClass) {
        return new Builder<>(messageClass);
    }

    /**
     * 获取当前队列类型在 {@link SCCRegistries#MESSAGE_QUEUE} 中的注册 ID。
     *
     * @return 已注册时返回对应 {@link ResourceLocation}，未注册返回 {@code null}
     */
    public @Nullable ResourceLocation id() {
        return SCCRegistries.MESSAGE_QUEUE.getKey(this);
    }

    public Class<T> messageClass() {
        return messageClass;
    }

    /**
     * 单个分区的最大消息容量，{@link #UNBOUNDED} 表示无限制。
     */
    public int maxCapacity() {
        return maxCapacity;
    }

    /**
     * 最大活跃分区数量，{@link #UNBOUNDED} 表示无限制。
     */
    public int maxPartitions() {
        return maxPartitions;
    }

    public OverflowPolicy overflowPolicy() {
        return overflowPolicy;
    }

    public DeliveryMode defaultDeliveryMode() {
        return defaultDeliveryMode;
    }

    /**
     * {@link DeliveryMode#TICK} 模式下单次 Tick 最多消费的消息条数，{@link #UNBOUNDED} 表示按当次存量全量消费。
     */
    public int maxConsumePerTick() {
        return maxConsumePerTick;
    }

    public QueueScope scope() {
        return scope;
    }

    /**
     * 服务端持久化所用的 {@link Codec}，为 {@code null} 表示仅内存队列。
     */
    public @Nullable Codec<T> codec() {
        return codec;
    }

    /**
     * 是否启用了服务端存档持久化。
     */
    public boolean isPersistent() {
        return codec != null;
    }

    public static final class Builder<T> {
        private final Class<T> messageClass;
        private int maxCapacity = DEFAULT_MAX_CAPACITY;
        private int maxPartitions = UNBOUNDED;
        private OverflowPolicy overflowPolicy = OverflowPolicy.REJECT;
        private DeliveryMode defaultDeliveryMode = DeliveryMode.TICK;
        private int maxConsumePerTick = DEFAULT_MAX_CONSUME_PER_TICK;
        private QueueScope scope = QueueScope.BOTH;
        private @Nullable Codec<T> codec;

        private Builder(Class<T> messageClass) {
            this.messageClass = Objects.requireNonNull(messageClass, "messageClass");
        }

        /**
         * 设置单个分区的最大消息容量，{@code 0} 表示无限制。
         */
        public Builder<T> maxCapacity(int maxCapacity) {
            if (maxCapacity < 0) {
                throw new IllegalArgumentException("maxCapacity must be >= 0, got: " + maxCapacity);
            }
            this.maxCapacity = maxCapacity;
            return this;
        }

        /**
         * 取消单分区容量限制。
         */
        public Builder<T> unboundedCapacity() {
            this.maxCapacity = UNBOUNDED;
            return this;
        }

        /**
         * 设置最大活跃分区数量，{@code 0} 表示无限制；达到上限时拒绝创建新分区。
         */
        public Builder<T> maxPartitions(int maxPartitions) {
            if (maxPartitions < 0) {
                throw new IllegalArgumentException("maxPartitions must be >= 0, got: " + maxPartitions);
            }
            this.maxPartitions = maxPartitions;
            return this;
        }

        /**
         * 设置单分区队满时的溢出策略。
         */
        public Builder<T> overflowPolicy(OverflowPolicy overflowPolicy) {
            this.overflowPolicy = Objects.requireNonNull(overflowPolicy, "overflowPolicy");
            return this;
        }

        /**
         * 设置未显式指定模式时 {@code subscribe} 使用的默认投递模式。
         */
        public Builder<T> defaultDeliveryMode(DeliveryMode defaultDeliveryMode) {
            this.defaultDeliveryMode = Objects.requireNonNull(defaultDeliveryMode, "defaultDeliveryMode");
            return this;
        }

        /**
         * 设置 {@link DeliveryMode#TICK} 模式下单次 Tick 最大消费条数，{@code 0} 表示不限。
         */
        public Builder<T> maxConsumePerTick(int maxConsumePerTick) {
            if (maxConsumePerTick < 0) {
                throw new IllegalArgumentException("maxConsumePerTick must be >= 0, got: " + maxConsumePerTick);
            }
            this.maxConsumePerTick = maxConsumePerTick;
            return this;
        }

        /**
         * 设置允许运行的逻辑端范围。
         */
        public Builder<T> scope(QueueScope scope) {
            this.scope = Objects.requireNonNull(scope, "scope");
            return this;
        }

        /**
         * 为服务端队列启用存档持久化（基于主世界 {@code SavedData}）。
         *
         * @param codec 消息编解码器
         */
        public Builder<T> persistent(Codec<T> codec) {
            this.codec = Objects.requireNonNull(codec, "codec");
            return this;
        }

        public MessageQueueType<T> build() {
            if (codec != null && !scope.supportsServer()) {
                throw new IllegalStateException("CLIENT_ONLY message queue cannot enable server persistence");
            }
            return new MessageQueueType<>(this);
        }
    }
}
