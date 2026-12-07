package io.zershyan.sccore.registry.message_queue;

/**
 * 消息队列允许运行的逻辑端范围。
 */
public enum QueueScope {
    /**
     * 双端均可独立运行（服务端与客户端状态完全隔离）。
     */
    BOTH(true, true),
    /**
     * 仅允许在逻辑服务端访问与运行。
     */
    SERVER_ONLY(true, false),
    /**
     * 仅允许在逻辑客户端访问与运行。
     */
    CLIENT_ONLY(false, true);

    private final boolean server;
    private final boolean client;

    QueueScope(boolean server, boolean client) {
        this.server = server;
        this.client = client;
    }

    public boolean supportsServer() {
        return server;
    }

    public boolean supportsClient() {
        return client;
    }
}
