package io.zershyan.sccore.api;

import io.zershyan.sccore.features.animation.client.PlayerPoseFrames;
import io.zershyan.sccore.api.animation.AnimationPlayer;
import io.zershyan.sccore.api.animation.client.PlayerPose;
import io.zershyan.sccore.api.cinematics.CinematicApi;
import io.zershyan.sccore.api.message_queue.MessageQueue;
import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import io.zershyan.sccore.features.message_queue.MessageQueueManager;
import io.zershyan.sccore.registry.SCCRegistries;
import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * SnowyCrescentCore 对外核心 API 门面。
 */
public class SCCoreApi {
    /** 获取玩家动画入口。写操作须在该玩家所属游戏线程执行。 */
    public static AnimationPlayer animations(Player player) {
        return new AnimationPlayer(player);
    }

    /** 仅在客户端世界绘制期间查询；本帧尚未画出的玩家返回空。 */
    @OnlyIn(Dist.CLIENT)
    public static Optional<PlayerPose> playerPose(Player player) {
        return PlayerPoseFrames.current(player);
    }

    /** 获取所属服务器的过场入口，服务器未就绪时返回不可用的实现。 */
    public static CinematicApi cinematics(MinecraftServer server) {
        return CinematicServer.api(server);
    }

    /** 客户端返回当前渲染插值，逻辑服务端返回 0。 */
    public static float tryGetPartialTick(Level level) {
        if (level.isClientSide()) {
            return clientGetPartialTick();
        } else return 0;
    }

    @OnlyIn(Dist.CLIENT)
    public static float clientGetPartialTick() {
        return Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
    }

    /**
     * 获取指定服务端实例下的运行时消息队列。
     *
     * @param server 目标服务端实例
     * @param type   已注册到 {@link SCCRegistries#MESSAGE_QUEUE} 的队列类型
     * @param <T>    消息类型
     * @return 绑定到该服务端生命周期的消息队列
     */
    public static <T> MessageQueue<T> serverQueue(MinecraftServer server, MessageQueueType<T> type) {
        return MessageQueueManager.getServerQueue(server, type);
    }

    /**
     * 获取指定服务端实例下的运行时消息队列（适配 {@code DeferredHolder} 等延迟提供器）。
     *
     * @param server       目标服务端实例
     * @param typeSupplier 队列类型提供器
     * @param <T>          消息类型
     * @return 绑定到该服务端生命周期的消息队列
     */
    public static <T> MessageQueue<T> serverQueue(MinecraftServer server, Supplier<MessageQueueType<T>> typeSupplier) {
        Objects.requireNonNull(typeSupplier, "typeSupplier");
        return serverQueue(server, typeSupplier.get());
    }

    /**
     * 获取客户端运行时消息队列（仅客户端调用，与服务端数据完全隔离）。
     *
     * @param type 已注册到 {@link SCCRegistries#MESSAGE_QUEUE} 的队列类型
     * @param <T>  消息类型
     * @return 客户端消息队列
     */
    @OnlyIn(Dist.CLIENT)
    public static <T> MessageQueue<T> clientQueue(MessageQueueType<T> type) {
        return MessageQueueManager.getClientQueue(type);
    }

    /**
     * 获取客户端运行时消息队列（适配 {@code DeferredHolder} 等延迟提供器，仅客户端调用）。
     *
     * @param typeSupplier 队列类型提供器
     * @param <T>          消息类型
     * @return 客户端消息队列
     */
    @OnlyIn(Dist.CLIENT)
    public static <T> MessageQueue<T> clientQueue(Supplier<MessageQueueType<T>> typeSupplier) {
        Objects.requireNonNull(typeSupplier, "typeSupplier");
        return clientQueue(typeSupplier.get());
    }

    /**
     * 按 {@link Level} 所属逻辑端自动路由获取对应端侧的运行时消息队列。
     *
     * @param level 当前世界实例
     * @param type  已注册的队列类型
     * @param <T>   消息类型
     * @return 对应逻辑端的消息队列
     */
    public static <T> MessageQueue<T> queue(Level level, MessageQueueType<T> type) {
        Objects.requireNonNull(level, "level");
        if (level.isClientSide()) {
            return MessageQueueManager.getClientQueue(type);
        }
        MinecraftServer server = level.getServer();
        if (server == null) {
            throw new IllegalStateException("Logical server level has no MinecraftServer instance");
        }
        return serverQueue(server, type);
    }

    /**
     * 按 {@link Level} 所属逻辑端自动路由获取对应端侧的运行时消息队列。
     *
     * @param level        当前世界实例
     * @param typeSupplier 队列类型提供器
     * @param <T>          消息类型
     * @return 对应逻辑端的消息队列
     */
    public static <T> MessageQueue<T> queue(Level level, Supplier<MessageQueueType<T>> typeSupplier) {
        Objects.requireNonNull(typeSupplier, "typeSupplier");
        return queue(level, typeSupplier.get());
    }

    /**
     * 按注册表 ID 查询已注册的消息队列类型定义。
     *
     * @param id 队列注册 ID
     * @return 对应的队列类型定义
     */
    public static Optional<MessageQueueType<?>> getMessageQueueType(ResourceLocation id) {
        Objects.requireNonNull(id, "id");
        return Optional.ofNullable(SCCRegistries.MESSAGE_QUEUE.get(id));
    }
}
