package io.zershyan.sccore.registry.packet.cinematics;

import io.netty.handler.codec.DecoderException;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.events.CinematicLifecycleEvent.EndReason;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.SkipMode;
import io.zershyan.sccore.features.cinematics.CinematicCodecs;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Pose;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.UUID;
import java.util.function.Consumer;

public final class CinematicPackets {
    public static final int SYNC_INTERVAL = 20;
    public static final int PREPARE_TIMEOUT = 100;
    public static final int SILENCE_TIMEOUT = 90;
    // 不兼容的可选通道须同时更换 ID，避免同名异版导致整条连接协商失败。
    private static final String PROTOCOL_VERSION = "3";
    private static final String CHANNEL_PREFIX = "cg/v" + PROTOCOL_VERSION + "/";
    private static Consumer<ToClient> client = packet -> {};

    private CinematicPackets() {
    }

    public static void doRegister(PayloadRegistrar registrar) {
        var cg = registrar.versioned(PROTOCOL_VERSION).optional();
        cg.playToClient(ToClient.TYPE, ToClient.CODEC, ToClient::handle);
        cg.playToServer(Response.TYPE, Response.CODEC, Response::handle);
    }

    public static boolean available(ServerPlayer player) {
        return player.connection != null && player.connection.hasChannel(ToClient.TYPE) && player.connection.hasChannel(Response.TYPE);
    }

    public static void installClient(Consumer<ToClient> receiver) {
        client = receiver;
    }

    public enum Reply { READY, UNAVAILABLE, SKIP }

    public record Response(UUID session, Reply reply) implements CustomPacketPayload {
        public static final Type<Response> TYPE = new Type<>(SCCore.id(CHANNEL_PREFIX + "response"));
        static final StreamCodec<FriendlyByteBuf, Response> CODEC = StreamCodec.of((buf, packet) -> {
            buf.writeUUID(packet.session);
            buf.writeEnum(packet.reply);
        }, buf -> new Response(buf.readUUID(), buf.readEnum(Reply.class)));

        @Override
        public Type<Response> type() { return TYPE; }

        public void handle(IPayloadContext context) {
            if (context.player() instanceof ServerPlayer player) CinematicServer.reply(player, this);
        }
    }

    public sealed interface Message permits Prepare, Clock, End, ActorPose, ActorAnimation, VoteState, LeaveAudience {
    }

    public record Prepare(ResourceLocation dimension, CinematicAnchor anchor, int duration, SkipMode skipMode, byte[] presentation) implements Message {
    }

    public record Clock(int revision, int seekEpoch, double position, double rate, boolean paused, int latencyMillis) implements Message {
    }

    public record End(EndReason reason) implements Message {
    }

    public record ActorPose(Pose pose, boolean onGround, int interpolationTicks) implements Message {
    }

    public record ActorAnimation(int entityId, UUID actor, ResourceLocation animation, int revision, double position,
                                 int duration, double rate, int latencyMillis) implements Message {
    }

    public record VoteState(int votes, int required) implements Message {
    }

    public record LeaveAudience() implements Message {
    }

    public record ToClient(UUID session, int sequence, Message message) implements CustomPacketPayload {
        public static final Type<ToClient> TYPE = new Type<>(SCCore.id(CHANNEL_PREFIX + "state"));
        public static final StreamCodec<FriendlyByteBuf, ToClient> CODEC = StreamCodec.of(ToClient::write, ToClient::read);

        @Override
        public Type<ToClient> type() { return TYPE; }

        public void handle(IPayloadContext context) {
            client.accept(this);
        }

        private static void write(FriendlyByteBuf buf, ToClient packet) {
            buf.writeUUID(packet.session);
            buf.writeVarInt(packet.sequence);
            switch (packet.message) {
                case Prepare prepare -> {
                    buf.writeByte(0);
                    buf.writeResourceLocation(prepare.dimension);
                    buf.writeVec3(prepare.anchor.origin());
                    buf.writeFloat(prepare.anchor.yaw());
                    buf.writeVarInt(prepare.duration);
                    buf.writeEnum(prepare.skipMode);
                    buf.writeByteArray(prepare.presentation);
                }
                case Clock clock -> {
                    buf.writeByte(1);
                    buf.writeVarInt(clock.revision);
                    buf.writeVarInt(clock.seekEpoch);
                    buf.writeDouble(clock.position);
                    buf.writeDouble(clock.rate);
                    buf.writeBoolean(clock.paused);
                    buf.writeVarInt(clock.latencyMillis);
                }
                case End end -> {
                    buf.writeByte(2);
                    buf.writeEnum(end.reason);
                }
                case ActorPose motion -> {
                    buf.writeByte(3);
                    buf.writeVec3(motion.pose.position());
                    buf.writeFloat(motion.pose.yaw());
                    buf.writeFloat(motion.pose.pitch());
                    buf.writeBoolean(motion.onGround);
                    buf.writeByte(motion.interpolationTicks);
                }
                case ActorAnimation motion -> {
                    buf.writeByte(4);
                    buf.writeVarInt(motion.entityId);
                    buf.writeUUID(motion.actor);
                    buf.writeResourceLocation(motion.animation);
                    buf.writeVarInt(motion.revision);
                    buf.writeDouble(motion.position);
                    buf.writeVarInt(motion.duration);
                    buf.writeDouble(motion.rate);
                    buf.writeVarInt(motion.latencyMillis);
                }
                case VoteState vote -> {
                    buf.writeByte(5);
                    buf.writeVarInt(vote.votes);
                    buf.writeVarInt(vote.required);
                }
                case LeaveAudience ignored -> buf.writeByte(6);
            }
        }

        private static ToClient read(FriendlyByteBuf buf) {
            UUID session = buf.readUUID();
            int sequence = buf.readVarInt();
            Message message = switch (buf.readUnsignedByte()) {
                case 0 -> new Prepare(ResourceLocation.parse(buf.readUtf(128)), new CinematicAnchor(buf.readVec3(), buf.readFloat()),
                        buf.readVarInt(), buf.readEnum(SkipMode.class), buf.readByteArray(CinematicCodecs.MAX_PRESENTATION_BYTES));
                case 1 -> new Clock(buf.readVarInt(), buf.readVarInt(), buf.readDouble(), buf.readDouble(), buf.readBoolean(), buf.readVarInt());
                case 2 -> new End(buf.readEnum(EndReason.class));
                case 3 -> new ActorPose(new Pose(buf.readVec3(), buf.readFloat(), buf.readFloat()), buf.readBoolean(), buf.readUnsignedByte());
                case 4 -> new ActorAnimation(buf.readVarInt(), buf.readUUID(), ResourceLocation.parse(buf.readUtf(128)), buf.readVarInt(),
                        buf.readDouble(), buf.readVarInt(), buf.readDouble(), buf.readVarInt());
                case 5 -> new VoteState(buf.readVarInt(), buf.readVarInt());
                case 6 -> new LeaveAudience();
                default -> throw new DecoderException("未知的过场消息类型");
            };
            if (sequence < 1 || !valid(message)) throw new DecoderException("无效的过场消息内容");
            return new ToClient(session, sequence, message);
        }

        private static boolean valid(Message message) {
            return switch (message) {
                case Prepare prepare -> prepare.duration > 0 && prepare.duration <= CinematicValidation.MAX_DURATION
                        && CinematicValidation.validPosition(prepare.anchor.origin()) && CinematicValidation.validAngle(prepare.anchor.yaw());
                case Clock clock -> clock.revision >= 0 && clock.seekEpoch >= 0 && clock.seekEpoch <= clock.revision
                        && clock.position >= -26 && clock.position <= CinematicValidation.MAX_DURATION
                        && validRate(clock.rate) && clock.latencyMillis >= 0 && (!clock.paused || clock.position >= 0);
                case ActorPose motion -> CinematicValidation.validPosition(motion.pose.position()) && CinematicValidation.validAngle(motion.pose.yaw())
                        && Math.abs(motion.pose.pitch()) <= 90 && motion.interpolationTicks <= 10;
                case ActorAnimation motion -> motion.revision >= 0 && motion.position >= 0 && motion.position <= motion.duration
                        && motion.duration <= CinematicValidation.MAX_DURATION && (motion.rate == 0 || validRate(motion.rate)) && motion.latencyMillis >= 0;
                case VoteState vote -> vote.votes >= 0 && vote.votes <= CinematicValidation.MAX_VIEWERS
                        && vote.required > 0 && vote.required <= CinematicValidation.MAX_VIEWERS;
                case End ignored -> true;
                case LeaveAudience ignored -> true;
            };
        }
    }

    public static boolean validRate(double rate) {
        return rate >= .25 && rate <= 4;
    }
}
