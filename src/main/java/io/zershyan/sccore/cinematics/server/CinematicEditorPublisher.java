package io.zershyan.sccore.cinematics.server;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.CinematicScene;
import io.zershyan.sccore.cinematics.CinematicCodecs;
import io.zershyan.sccore.cinematics.CinematicEditorIds;
import io.zershyan.sccore.cinematics.CinematicJson;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets.Code;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets.Result;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets.Upload;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

final class CinematicEditorPublisher {
    private final MinecraftServer server;
    private final CinematicCatalog catalog;
    private final CinematicEditorStorage storage;
    private final Predicate<CinematicScene> playable;
    private final Function<List<String>, CompletableFuture<Void>> reloadResources;
    private final ExecutorService io = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("sccore-cg-editor").factory());
    private boolean busy;
    private boolean broken;
    private volatile boolean stopped;

    CinematicEditorPublisher(MinecraftServer server, CinematicCatalog catalog, Predicate<CinematicScene> playable,
                             Function<List<String>, CompletableFuture<Void>> reloadResources) {
        this.server = server;
        this.catalog = catalog;
        this.playable = playable;
        this.reloadResources = reloadResources;
        storage = new CinematicEditorStorage(server.getWorldPath(LevelResource.DATAPACK_DIR),
                SharedConstants.getCurrentVersion().getPackVersion(PackType.SERVER_DATA));
    }

    @Nullable Code rejection(Upload upload) {
        if (broken) return Code.IO_FAILED;
        if (busy) return Code.BUSY;
        if (!CinematicEditorIds.writable(upload.id())) return Code.INVALID;
        if (catalog.hasExternal(upload.id()) || !catalog.revision(upload.id()).equals(upload.base())) return Code.CONFLICT;
        if (!server.getPackRepository().getSelectedIds().contains(CinematicEditorStorage.PACK_ID) && !upload.enablePack()) return Code.ENABLE_REQUIRED;
        return null;
    }

    void publish(Upload upload, byte[] bytes, BooleanSupplier authorized, Consumer<Result> reply) {
        ResourceLocation id = upload.id();
        Code rejection = rejection(upload);
        if (rejection != null) {
            reply.accept(new Result(rejection, id.toString()));
            return;
        }
        busy = true;
        long generation = catalog.generation();
        var selection = List.copyOf(server.getPackRepository().getSelectedIds());
        io.execute(() -> {
            var staged = stage(upload, bytes);
            if (stopped) {
                if (staged.file != null) discard(staged.file);
                return;
            }
            server.execute(() -> apply(upload, staged, generation, selection, authorized, reply));
        });
    }

    private Stage stage(Upload upload, byte[] bytes) {
        CinematicScene scene;
        byte[] canonical;
        try {
            scene = CinematicJson.read(CinematicCodecs.SCENE, bytes);
            canonical = CinematicJson.write(CinematicCodecs.SCENE, scene);
        } catch (IOException | RuntimeException exception) {
            return new Stage(null, null, Code.INVALID);
        }
        if (canonical.length > CinematicCodecs.MAX_JSON_BYTES) return new Stage(null, null, Code.TOO_LARGE);
        try {
            return new Stage(scene, storage.prepare(upload.id(), upload.base(), canonical), null);
        } catch (CinematicEditorStorage.Conflict conflict) {
            return new Stage(null, null, Code.CONFLICT);
        } catch (IOException | RuntimeException exception) {
            SCCore.LOGGER.warn("暂存过场 {} 失败", upload.id(), exception);
            return new Stage(null, null, Code.IO_FAILED);
        }
    }

    private void apply(Upload upload, Stage staged, long generation, List<String> selection, BooleanSupplier authorized, Consumer<Result> reply) {
        var file = staged.file;
        var scene = staged.scene;
        var id = upload.id();
        if (file == null || scene == null) {
            finish(reply, id, staged.error == null ? Code.IO_FAILED : staged.error);
            return;
        }
        Code rejection = null;
        if (stopped || !authorized.getAsBoolean()) rejection = Code.DENIED;
        else if (catalog.generation() != generation || catalog.hasExternal(id) || !catalog.revision(id).equals(upload.base())
                || !List.copyOf(server.getPackRepository().getSelectedIds()).equals(selection)) rejection = Code.CONFLICT;
        else if (!playable.test(scene)) rejection = Code.INVALID;
        if (rejection != null) {
            discard(file);
            finish(reply, id, rejection);
            return;
        }
        try {
            CinematicEditorStorage.commit(file);
        } catch (CinematicEditorStorage.Conflict conflict) {
            discard(file);
            finish(reply, id, Code.CONFLICT);
            return;
        } catch (IOException | RuntimeException exception) {
            discard(file);
            SCCore.LOGGER.warn("提交过场 {} 失败", id, exception);
            finish(reply, id, Code.IO_FAILED);
            return;
        }
        var selected = new ArrayList<>(selection);
        if (!selected.contains(CinematicEditorStorage.PACK_ID)) selected.add(CinematicEditorStorage.PACK_ID);
        reload(selected).whenComplete((ignored, error) -> server.execute(() -> {
            if (error == null && !catalog.hasExternal(id) && scene.equals(catalog.find(id))
                    && CinematicEditorStorage.PACK_ID.equals(catalog.source(id)) && file.digest().equals(catalog.revision(id))) {
                finish(reply, id, Code.OK);
            } else {
                if (error != null) SCCore.LOGGER.warn("重载过场 {} 失败，正在恢复托管文件", id, error);
                rollback(reply, id, file, selection);
            }
        }));
    }

    private CompletableFuture<Void> reload(List<String> selection) {
        try {
            var repository = server.getPackRepository();
            repository.reload();
            if (!repository.getAvailableIds().containsAll(selection)) {
                return CompletableFuture.failedFuture(new IOException("选中的数据包已不可用"));
            }
            return reloadResources.apply(selection);
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    private void rollback(Consumer<Result> reply, ResourceLocation id, CinematicEditorStorage.Prepared file, List<String> oldSelection) {
        try {
            CinematicEditorStorage.rollback(file);
        } catch (IOException | RuntimeException exception) {
            broken = true;
            SCCore.LOGGER.error("无法恢复过场 {} 的托管文件，已关闭编辑发布", id, exception);
            finish(reply, id, Code.IO_FAILED);
            return;
        }
        var selection = new ArrayList<>(server.getPackRepository().getSelectedIds());
        if (!oldSelection.contains(CinematicEditorStorage.PACK_ID)) selection.remove(CinematicEditorStorage.PACK_ID);
        else if (!selection.contains(CinematicEditorStorage.PACK_ID)) selection.add(CinematicEditorStorage.PACK_ID);
        reload(selection).whenComplete((ignored, error) -> server.execute(() -> {
            if (error != null) {
                broken = true;
                SCCore.LOGGER.error("无法重载恢复后的过场数据包，已关闭编辑发布", error);
            }
            finish(reply, id, error == null ? Code.RELOAD_FAILED : Code.IO_FAILED);
        }));
    }

    private static void discard(CinematicEditorStorage.Prepared file) {
        try {
            CinematicEditorStorage.discard(file);
        } catch (IOException exception) {
            SCCore.LOGGER.warn("无法移除过场暂存文件", exception);
        }
    }

    private void finish(Consumer<Result> reply, ResourceLocation id, Code code) {
        busy = false;
        reply.accept(new Result(code, id.toString()));
    }

    void close() {
        stopped = true;
        io.shutdown();
    }

    private record Stage(@Nullable CinematicScene scene, @Nullable CinematicEditorStorage.Prepared file, @Nullable Code error) {}
}
