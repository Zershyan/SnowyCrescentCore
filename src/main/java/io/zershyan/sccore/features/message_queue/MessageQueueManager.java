package io.zershyan.sccore.features.message_queue;

import io.zershyan.sccore.api.message_queue.MessageQueue;
import io.zershyan.sccore.registry.message_queue.MessageQueueType;
import net.minecraft.server.MinecraftServer;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 双端隔离的消息队列运行时管理器。
 *
 * <p>服务端队列按 {@link MinecraftServer} 实例隔离，客户端队列独立存放，
 * 单人集成服同进程下两端互不干扰。本类不引用任何客户端专属类以保证专用服务器安全。</p>
 */
public final class MessageQueueManager {
    private static final Map<MinecraftServer, MessageQueueRuntime> SERVER_RUNTIMES =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private static final MessageQueueRuntime CLIENT_RUNTIME = new MessageQueueRuntime(false);

    public static <T> MessageQueue<T> getServerQueue(MinecraftServer server, MessageQueueType<T> type) {
        Objects.requireNonNull(server, "server");
        MessageQueueRuntime runtime = getOrCreateServerRuntime(server);
        runtime.ensurePersistenceLoaded(server);
        return runtime.getOrCreateQueue(type);
    }

    public static <T> MessageQueue<T> getClientQueue(MessageQueueType<T> type) {
        return CLIENT_RUNTIME.getOrCreateQueue(type);
    }

    public static void onServerStarted(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        MessageQueueRuntime runtime = getOrCreateServerRuntime(server);
        runtime.ensurePersistenceLoaded(server);
    }

    public static void onServerTick(MinecraftServer server) {
        MessageQueueRuntime runtime = SERVER_RUNTIMES.get(server);
        if (runtime != null) {
            runtime.tick();
        }
    }

    public static void onServerStopped(MinecraftServer server) {
        MessageQueueRuntime runtime = SERVER_RUNTIMES.get(server);
        if (runtime != null) {
            runtime.clear();
            SERVER_RUNTIMES.remove(server, runtime);
        }
    }

    public static void onClientTick() {
        CLIENT_RUNTIME.tick();
    }

    public static void onClientLogout() {
        CLIENT_RUNTIME.clear();
    }

    private static MessageQueueRuntime getOrCreateServerRuntime(MinecraftServer server) {
        synchronized (SERVER_RUNTIMES) {
            if (server.isStopped()) {
                throw new IllegalStateException("Message queues are unavailable for a stopped server");
            }
            return SERVER_RUNTIMES.computeIfAbsent(server, ignored -> new MessageQueueRuntime(true));
        }
    }
}
