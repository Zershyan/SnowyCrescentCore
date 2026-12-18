package io.zershyan.sccore.features.cinematics.server;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicSceneJson;
import io.zershyan.sccore.registry.packet.cinematics.CinematicEditorPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicEditorPackets.*;
import io.zershyan.sccore.registry.packet.cinematics.CinematicEditorTransfer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CinematicEditorServer {
    private static final int MAX_SESSIONS = 8;
    private static final int UPLOAD_TIMEOUT = 200;
    private static final int REQUEST_WINDOW = 20;
    private static final int MAX_REQUESTS = 24;
    private final CinematicServer cinematics;
    private final MinecraftServer server;
    private final Map<UUID, Lease> leases = new HashMap<>();
    private final CinematicEditorPublisher publisher;

    CinematicEditorServer(CinematicServer cinematics, MinecraftServer server) {
        this.cinematics = cinematics;
        this.server = server;
        publisher = new CinematicEditorPublisher(server, cinematics.catalog(), cinematics::editorPlayable, server::reloadResources);
    }

    public static int open(CommandSourceStack source, ServerPlayer player) {
        var cinematics = CinematicServer.get(source.getServer());
        if (cinematics == null || !canEdit(player)) {
            source.sendFailure(Component.translatable("cinematic.sccore.editor.result.denied"));
            return 0;
        }
        if (!CinematicEditorPackets.available(player)) {
            source.sendFailure(Component.translatableWithFallback("cinematic.sccore.editor.result.protocol",
                    "The cinematic editor requires matching client and server versions."));
            return 0;
        }
        if (CinematicServer.locked(player)) {
            source.sendFailure(Component.translatable("cinematic.sccore.editor.result.busy"));
            return 0;
        }
        return cinematics.editor().open(player) ? 1 : 0;
    }

    private boolean open(ServerPlayer player) {
        UUID playerId = player.getUUID();
        var current = leases.get(playerId);
        if (current != null) revoke(current);
        if (leases.size() >= MAX_SESSIONS) {
            player.sendSystemMessage(Component.translatable("cinematic.sccore.editor.result.busy"));
            return false;
        }
        var lease = new Lease(player, server.getTickCount());
        leases.put(playerId, lease);
        return send(lease, 0, new Open());
    }

    public static void receive(ServerPlayer player, Request packet) {
        var cinematics = CinematicServer.get(player.server);
        if (cinematics != null && player.server.isSameThread()) cinematics.editor().handle(player, packet);
    }

    private void handle(ServerPlayer player, Request packet) {
        var lease = leases.get(player.getUUID());
        if (lease == null || lease.player != player || !lease.id.equals(packet.session())) return;
        int now = server.getTickCount();
        if (!valid(lease, now)) {
            revoke(lease);
            return;
        }
        if (!lease.accept(now)) {
            revoke(lease);
            return;
        }
        lease.touched = now;
        int number = packet.number();
        Operation operation = packet.operation();
        if (operation instanceof UploadPart part) {
            part(lease, number, part, now);
            return;
        }
        if (number <= lease.lastRequest) return;
        lease.lastRequest = number;
        switch (operation) {
            case ListScenes page -> list(lease, number, page);
            case ReadScene read -> read(lease, number, read.id());
            case Upload upload -> begin(lease, number, upload, now);
            case KeepAlive ignored -> { }
            case Close ignored -> {
                leases.remove(lease.player.getUUID(), lease);
                lease.upload = null;
            }
            case UploadPart ignored -> throw new IllegalStateException("上传片段已处理");
        }
    }

    private void list(Lease lease, int number, ListScenes page) {
        var catalog = cinematics.catalog();
        var ids = catalog.orderedIds();
        int offset = page.offset();
        long generation = catalog.generation();
        if (offset < 0 || offset > ids.size() || page.generation() < 0 || offset != 0 && page.generation() != generation) {
            send(lease, number, new Result(Code.CONFLICT, ""));
            return;
        }
        var selected = new ArrayList<ResourceLocation>(CinematicEditorPackets.PAGE_SIZE);
        int next = offset;
        while (next < ids.size() && selected.size() < CinematicEditorPackets.PAGE_SIZE) {
            var id = ids.get(next++);
            if (id.toString().length() <= CinematicEditorPackets.MAX_ID) selected.add(id);
        }
        send(lease, number, new Page(generation, next == ids.size() ? -1 : next, selected));
    }

    private void read(Lease lease, int number, ResourceLocation id) {
        var catalog = cinematics.catalog();
        byte[] bytes;
        try {
            var document = catalog.document(id);
            if (document == null) {
                send(lease, number, new Result(Code.NOT_FOUND, id.toString()));
                return;
            }
            bytes = CinematicSceneJson.write(document);
        } catch (IllegalArgumentException exception) {
            send(lease, number, new Result(Code.TOO_LARGE, id.toString()));
            return;
        }
        if (!CinematicEditorTransfer.validLength(bytes.length)) {
            send(lease, number, new Result(Code.TOO_LARGE, id.toString()));
            return;
        }
        String source = catalog.source(id);
        if (source.length() > CinematicEditorPackets.MAX_DETAIL) source = source.substring(0, CinematicEditorPackets.MAX_DETAIL);
        if (send(lease, number, new Document(catalog.generation(), id, source, catalog.revision(id), bytes.length))) {
            CinematicEditorTransfer.split(bytes, (index, part) -> send(lease, number, new DocumentPart(index, part)));
        }
    }

    private void begin(Lease lease, int number, Upload upload, int now) {
        Code rejection;
        if (!CinematicEditorTransfer.validLength(upload.length()) || !validRevision(upload.base())) rejection = Code.INVALID;
        else if (lease.upload != null) rejection = Code.BUSY;
        else rejection = publisher.rejection(upload);
        if (rejection != null) {
            send(lease, number, new Result(rejection, upload.id().toString()));
            return;
        }
        lease.upload = new Incoming(number, upload, new CinematicEditorTransfer(upload.length()), now);
        send(lease, number, new Result(Code.UPLOAD_READY, upload.id().toString()));
    }

    static boolean validRevision(String value) {
        return value.isEmpty() || value.length() == 64 && value.codePoints().allMatch(c -> c >= '0' && c <= '9' || c >= 'a' && c <= 'f');
    }

    private void part(Lease lease, int number, UploadPart part, int now) {
        var upload = lease.upload;
        if (upload == null || upload.number != number) return;
        if (now - upload.started >= UPLOAD_TIMEOUT || !upload.data.append(part.index(), part.bytes())) {
            lease.upload = null;
            send(lease, number, new Result(Code.INVALID, upload.header.id().toString()));
            return;
        }
        if (!upload.data.complete()) return;
        lease.upload = null;
        publisher.publish(upload.header, upload.data.contents(), () -> valid(lease, server.getTickCount()), result -> {
            if (valid(lease, server.getTickCount())) send(lease, number, result);
            else revoke(lease);
        });
    }

    void tick(int now) {
        for (Lease lease : List.copyOf(leases.values())) {
            if (!valid(lease, now)) revoke(lease);
            else if (lease.upload != null && now - lease.upload.started >= UPLOAD_TIMEOUT) {
                var upload = lease.upload;
                lease.upload = null;
                send(lease, upload.number, new Result(Code.INVALID, upload.header.id().toString()));
            }
        }
    }

    void leave(ServerPlayer player) {
        var lease = leases.get(player.getUUID());
        if (lease != null && lease.player == player) revoke(lease);
    }

    void close() {
        for (Lease lease : List.copyOf(leases.values())) revoke(lease);
        publisher.close();
    }

    static boolean canEdit(ServerPlayer player) {
        return player.hasPermissions(2) && player.isAlive() && !player.hasDisconnected()
                && player.server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private boolean valid(Lease lease, int now) {
        return leases.get(lease.player.getUUID()) == lease && lease.player.serverLevel() == lease.level
                && now - lease.touched < CinematicEditorPackets.LEASE_TICKS && canEdit(lease.player);
    }

    private void revoke(Lease lease) {
        if (!leases.remove(lease.player.getUUID(), lease)) return;
        lease.upload = null;
        send(lease, 0, new Revoked());
    }

    private static boolean send(Lease lease, int number, Message message) {
        if (lease.player.hasDisconnected() || !CinematicEditorPackets.available(lease.player)) return false;
        try {
            PacketDistributor.sendToPlayer(lease.player, new Reply(lease.id, number, message));
            return true;
        } catch (RuntimeException exception) {
            SCCore.LOGGER.debug("无法发送过场编辑响应", exception);
            return false;
        }
    }

    private static final class Lease {
        final UUID id = UUID.randomUUID();
        final ServerPlayer player;
        final ServerLevel level;
        int touched;
        int window;
        int requests;
        int lastRequest;
        @Nullable Incoming upload;

        Lease(ServerPlayer player, int now) {
            this.player = player;
            level = player.serverLevel();
            touched = window = now;
        }

        boolean accept(int now) {
            if (now - window >= REQUEST_WINDOW) {
                window = now;
                requests = 0;
            }
            return ++requests <= MAX_REQUESTS;
        }
    }

    private record Incoming(int number, Upload header, CinematicEditorTransfer data, int started) {}
}
