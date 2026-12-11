package io.zershyan.sccore.cinematics.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.cinematics.CinematicEditorDraft;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets.*;
import io.zershyan.sccore.cinematics.network.CinematicEditorTransfer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class CinematicEditorClient {
    private static final KeyMapping RETURN = new KeyMapping("key.sccore.cg.editor_return", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F8, "key.categories.misc");
    private static @Nullable CinematicEditorClient active;
    private final UUID session;
    private final ClientPacketListener connection;
    private final ClientLevel level;
    private final LocalPlayer player;
    private final CinematicEditorScreen screen;
    private int counter;
    private int age;
    private int lastRequestAt;
    private int pending;
    private long generation;
    private @Nullable Incoming incoming;
    private byte @Nullable [] upload;
    private @Nullable ResourceLocation published;
    private boolean openingPublished;
    private @Nullable Screen child;
    private boolean suspended;
    private boolean framing;

    private CinematicEditorClient(UUID session, ClientPacketListener connection, ClientLevel level, LocalPlayer player) {
        this.session = session;
        this.connection = connection;
        this.level = level;
        this.player = player;
        screen = new CinematicEditorScreen(this);
    }

    static void doRegister(IEventBus modBus, IEventBus gameBus) {
        modBus.addListener((RegisterKeyMappingsEvent event) -> event.register(RETURN));
        CinematicEditorPackets.installClient(CinematicEditorClient::receive);
        gameBus.addListener(CinematicEditorClient::tick);
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut ignored) -> terminate(false));
        gameBus.addListener((ClientPlayerNetworkEvent.Clone ignored) -> terminate(false));
    }

    private static void receive(Reply reply) {
        if (reply.message() instanceof Open && reply.number() == 0) {
            var mc = Minecraft.getInstance();
            var connection = mc.getConnection();
            var level = mc.level;
            var player = mc.player;
            if (connection == null || level == null || player == null) return;
            terminate(false);
            var editor = new CinematicEditorClient(reply.session(), connection, level, player);
            active = editor;
            if (CinematicController.INSTANCE.hasPlayback()) { editor.close(); return; }
            mc.setScreen(editor.screen);
            editor.page(0);
            SCCore.LOGGER.debug("过场编辑器已打开");
        } else {
            var editor = active;
            if (editor != null && editor.session.equals(reply.session())) editor.handle(reply);
        }
    }

    private void handle(Reply reply) {
        if (reply.message() instanceof Revoked && reply.number() == 0) {
            terminate(false);
            SCCore.LOGGER.debug("过场编辑器会话已被服务端撤销");
            player.displayClientMessage(text("result.denied"), false);
            return;
        }
        if (reply.number() != pending || pending == 0) return;
        switch (reply.message()) {
            case Page page -> {
                pending = 0;
                if (page.generation() < generation) return;
                generation = page.generation();
                screen.list(page.ids(), page.next());
            }
            case Document header -> {
                if (header.generation() < generation || !CinematicEditorTransfer.validLength(header.length())) {
                    invalid();
                    return;
                }
                incoming = new Incoming(header, new CinematicEditorTransfer(header.length()));
            }
            case DocumentPart part -> {
                var document = incoming;
                if (document == null || !document.data.append(part.index(), part.bytes())) {
                    invalid();
                    return;
                }
                if (!document.data.complete()) return;
                pending = 0;
                incoming = null;
                var header = document.header;
                generation = header.generation();
                try {
                    var scene = CinematicEditorDraft.decode(document.data.contents());
                    if (openingPublished && header.id().equals(published)) screen.published(header.id(), header.source(), header.base(), scene);
                    else screen.setDraft(new CinematicEditorDraft(header.id(), header.source(), header.base(), scene));
                    openingPublished = false;
                    published = null;
                } catch (IOException | RuntimeException exception) {
                    invalid();
                }
            }
            case Result result -> result(result);
            case Open ignored -> { }
            case Revoked ignored -> { }
        }
    }

    private void result(Result result) {
        var data = upload;
        if (result.code() == Code.UPLOAD_READY && data != null) {
            upload = null;
            lastRequestAt = age;
            int number = pending;
            CinematicEditorTransfer.split(data, (index, bytes) -> send(number, new UploadPart(index, bytes)));
            return;
        }
        pending = 0;
        upload = null;
        incoming = null;
        screen.status(text("result." + result.code().name().toLowerCase(Locale.ROOT), result.detail()));
        if (result.code() == Code.OK && published != null) {
            openingPublished = true;
            read(published);
        } else {
            openingPublished = false;
            published = null;
        }
    }

    private void invalid() {
        pending = 0;
        incoming = null;
        upload = null;
        published = null;
        openingPublished = false;
        screen.status(text("result.invalid"));
    }

    boolean busy() { return pending != 0; }
    boolean live() { return active == this && connected(); }

    private boolean connected() {
        var mc = Minecraft.getInstance();
        return mc.getConnection() == connection && mc.level == level && mc.player == player && player.isAlive();
    }

    void show(Screen next) {
        if (!live()) return;
        child = next == screen ? null : next;
        Minecraft.getInstance().setScreen(next);
    }

    private boolean owns(@Nullable Screen current) {
        return current != null && (current == screen || current == child);
    }

    void frame() {
        if (!live() || busy()) return;
        framing = true;
        Minecraft.getInstance().setScreen(null);
        player.displayClientMessage(text("capture.hint", RETURN.getTranslatedKeyMessage()), true);
    }

    static void yieldToPlayback() {
        var editor = active;
        if (editor == null || !editor.live()) return;
        var mc = Minecraft.getInstance();
        if (!editor.owns(mc.screen) && !editor.framing) return;
        editor.framing = false;
        var preview = CinematicController.INSTANCE.preview();
        if (preview != null) editor.screen.returnAt(preview.position());
        editor.suspended = true;
        editor.child = null;
        mc.setScreen(null);
    }

    static void previewLost(int position) {
        var editor = active;
        var mc = Minecraft.getInstance();
        if (editor == null || !editor.live() || !(mc.screen instanceof CinematicPreviewScreen) || CinematicController.INSTANCE.hasPlayback()) return;
        editor.screen.returnAt(position);
        editor.screen.status(text("preview.unavailable"));
        editor.show(editor.screen);
    }
    void page(int offset) { request(new ListScenes(offset, generation)); }
    void read(ResourceLocation id) { request(new ReadScene(id)); }

    void publish(ResourceLocation id, String revision, byte[] bytes) {
        if (pending != 0 || !CinematicEditorTransfer.validLength(bytes.length)) return;
        published = id;
        upload = bytes;
        request(new Upload(id, revision, true, bytes.length));
    }

    private void request(Operation operation) {
        if (pending != 0 || !live()) return;
        int number = ++counter;
        if (!send(number, operation)) { invalid(); return; }
        lastRequestAt = age;
        pending = number;
    }

    private boolean send(int number, Operation operation) {
        var current = Minecraft.getInstance().getConnection();
        if (current != connection || !connection.hasChannel(Request.TYPE)) return false;
        PacketDistributor.sendToServer(new Request(session, number, operation));
        return true;
    }

    void close() {
        if (live()) terminate(true);
    }

    private static void terminate(boolean notify) {
        var editor = active;
        active = null;
        if (editor == null) return;
        if (notify) editor.send(++editor.counter, new Close());
        CinematicController.INSTANCE.stopPreview();
        var mc = Minecraft.getInstance();
        if (editor.owns(mc.screen)) mc.setScreen(null);
    }

    private static void tick(ClientTickEvent.Post ignored) {
        var editor = active;
        if (editor == null) return;
        var mc = Minecraft.getInstance();
        if (!editor.connected()) {
            terminate(false);
            return;
        }
        while (RETURN.consumeClick()) {
            if (editor.framing && mc.screen == null && !CinematicController.INSTANCE.hasPlayback()) {
                editor.framing = false;
                editor.show(editor.screen);
            }
        }
        if (editor.suspended && !CinematicController.INSTANCE.hasPlayback() && mc.screen == null) {
            editor.suspended = false;
            editor.show(editor.screen);
        }
        if (++editor.age % 100 == 0) editor.send(++editor.counter, new KeepAlive());
        if (editor.pending != 0 && editor.age - editor.lastRequestAt > 600) editor.invalid();
    }

    static Component text(String key, Object... arguments) {
        return Component.translatable("cinematic.sccore.editor." + key, arguments);
    }

    private record Incoming(Document header, CinematicEditorTransfer data) {}
}
