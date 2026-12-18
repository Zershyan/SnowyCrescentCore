package io.zershyan.sccore.registry.packet.cinematics;

import io.netty.handler.codec.DecoderException;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.features.cinematics.server.CinematicEditorServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class CinematicEditorPackets {
    public static final int PAGE_SIZE = 64;
    public static final int MAX_ID = 160;
    public static final int MAX_DETAIL = 240;
    public static final int LEASE_TICKS = 1_200;
    private static final String PROTOCOL_VERSION = "2";
    private static final String CHANNEL_PREFIX = "cg/editor/v" + PROTOCOL_VERSION + "/";
    private static Consumer<Reply> client = ignored -> {};

    private CinematicEditorPackets() {
    }

    public static void doRegister(PayloadRegistrar registrar) {
        var editor = registrar.versioned(PROTOCOL_VERSION).optional();
        editor.playToServer(Request.TYPE, Request.CODEC, Request::handle);
        editor.playToClient(Reply.TYPE, Reply.CODEC, Reply::handle);
    }

    public static void installClient(Consumer<Reply> receiver) {
        client = receiver;
    }

    public static boolean available(ServerPlayer player) {
        return player.connection != null && player.connection.hasChannel(Request.TYPE) && player.connection.hasChannel(Reply.TYPE);
    }

    public record Request(UUID session, int number, Operation operation) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(SCCore.id(CHANNEL_PREFIX + "request"));
        public static final StreamCodec<FriendlyByteBuf, Request> CODEC = StreamCodec.of(Request::write, Request::read);

        @Override
        public Type<Request> type() { return TYPE; }

        public void handle(IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) CinematicEditorServer.receive(player, this);
        }

        private static void write(FriendlyByteBuf buf, Request request) {
            buf.writeUUID(request.session);
            buf.writeVarInt(request.number);
            switch (request.operation) {
                case ListScenes page -> {
                    buf.writeByte(0);
                    buf.writeVarInt(page.offset);
                    buf.writeVarLong(page.generation);
                }
                case ReadScene read -> {
                    buf.writeByte(1);
                    writeId(buf, read.id);
                }
                case Upload upload -> {
                    buf.writeByte(2);
                    writeId(buf, upload.id);
                    buf.writeUtf(upload.base, 64);
                    buf.writeBoolean(upload.enablePack);
                    buf.writeVarInt(upload.length);
                }
                case UploadPart part -> {
                    buf.writeByte(3);
                    buf.writeVarInt(part.index);
                    buf.writeByteArray(part.bytes);
                }
                case KeepAlive ignored -> buf.writeByte(4);
                case Close ignored -> buf.writeByte(5);
            }
        }

        private static Request read(FriendlyByteBuf buf) {
            var session = buf.readUUID();
            int number = buf.readVarInt();
            if (number <= 0) throw new DecoderException("无效的编辑请求号");
            Operation operation = switch (buf.readUnsignedByte()) {
                case 0 -> new ListScenes(buf.readVarInt(), buf.readVarLong());
                case 1 -> new ReadScene(readId(buf));
                case 2 -> new Upload(readId(buf), buf.readUtf(64), buf.readBoolean(), buf.readVarInt());
                case 3 -> new UploadPart(buf.readVarInt(), buf.readByteArray(CinematicEditorTransfer.PART_BYTES));
                case 4 -> new KeepAlive();
                case 5 -> new Close();
                default -> throw new DecoderException("未知的编辑操作");
            };
            return new Request(session, number, operation);
        }
    }

    public sealed interface Operation permits ListScenes, ReadScene, Upload, UploadPart, KeepAlive, Close {
    }

    public record ListScenes(int offset, long generation) implements Operation {}
    public record ReadScene(ResourceLocation id) implements Operation {}
    public record Upload(ResourceLocation id, String base, boolean enablePack, int length) implements Operation {}
    public record UploadPart(int index, byte[] bytes) implements Operation {}
    public record KeepAlive() implements Operation {}
    public record Close() implements Operation {}

    public record Reply(UUID session, int number, Message message) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(SCCore.id(CHANNEL_PREFIX + "reply"));
        public static final StreamCodec<FriendlyByteBuf, Reply> CODEC = StreamCodec.of(Reply::write, Reply::read);

        @Override
        public Type<Reply> type() { return TYPE; }

        public void handle(IPayloadContext context) {
            client.accept(this);
        }

        private static void write(FriendlyByteBuf buf, Reply reply) {
            buf.writeUUID(reply.session);
            buf.writeVarInt(reply.number);
            switch (reply.message) {
                case Open ignored -> buf.writeByte(0);
                case Revoked ignored -> buf.writeByte(1);
                case Page page -> {
                    buf.writeByte(2);
                    buf.writeVarLong(page.generation);
                    buf.writeVarInt(page.next);
                    buf.writeVarInt(page.ids.size());
                    page.ids.forEach(id -> writeId(buf, id));
                }
                case Document document -> {
                    buf.writeByte(3);
                    buf.writeVarLong(document.generation);
                    writeId(buf, document.id);
                    buf.writeUtf(document.source, MAX_DETAIL);
                    buf.writeUtf(document.base, 64);
                    buf.writeVarInt(document.length);
                }
                case DocumentPart part -> {
                    buf.writeByte(4);
                    buf.writeVarInt(part.index);
                    buf.writeByteArray(part.bytes);
                }
                case Result result -> {
                    buf.writeByte(5);
                    buf.writeEnum(result.code);
                    buf.writeUtf(result.detail, MAX_DETAIL);
                }
            }
        }

        private static Reply read(FriendlyByteBuf buf) {
            var session = buf.readUUID();
            int number = buf.readVarInt();
            if (number < 0) throw new DecoderException("无效的编辑响应号");
            Message message = switch (buf.readUnsignedByte()) {
                case 0 -> new Open();
                case 1 -> new Revoked();
                case 2 -> {
                    long generation = buf.readVarLong();
                    int next = buf.readVarInt();
                    int size = buf.readVarInt();
                    if (size < 0 || size > PAGE_SIZE || next < -1 || generation < 0) throw new DecoderException("无效的场景列表");
                    var ids = new ArrayList<ResourceLocation>(size);
                    for (int i = 0; i < size; i++) ids.add(readId(buf));
                    yield new Page(generation, next, ids);
                }
                case 3 -> new Document(buf.readVarLong(), readId(buf), buf.readUtf(MAX_DETAIL), buf.readUtf(64), buf.readVarInt());
                case 4 -> new DocumentPart(buf.readVarInt(), buf.readByteArray(CinematicEditorTransfer.PART_BYTES));
                case 5 -> new Result(buf.readEnum(Code.class), buf.readUtf(MAX_DETAIL));
                default -> throw new DecoderException("未知的编辑响应");
            };
            return new Reply(session, number, message);
        }
    }

    public sealed interface Message permits Open, Revoked, Page, Document, DocumentPart, Result {
    }

    public record Open() implements Message {}
    public record Revoked() implements Message {}
    public record Page(long generation, int next, List<ResourceLocation> ids) implements Message {
        public Page { ids = List.copyOf(ids); }
    }
    public record Document(long generation, ResourceLocation id, String source, String base, int length) implements Message {}
    public record DocumentPart(int index, byte[] bytes) implements Message {}
    public record Result(Code code, String detail) implements Message {}

    public enum Code {
        OK, UPLOAD_READY, DENIED, INVALID, NOT_FOUND, CONFLICT, TOO_LARGE, BUSY, ENABLE_REQUIRED, RELOAD_FAILED, IO_FAILED
    }

    private static ResourceLocation readId(FriendlyByteBuf buf) {
        return ResourceLocation.parse(buf.readUtf(MAX_ID));
    }

    private static void writeId(FriendlyByteBuf buf, ResourceLocation id) {
        buf.writeUtf(id.toString(), MAX_ID);
    }
}
