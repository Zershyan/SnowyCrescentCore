package io.zershyan.sccore.cinematics.server;

import io.netty.buffer.Unpooled;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.CinematicAnchor;
import io.zershyan.sccore.cinematics.CinematicCodecs;
import io.zershyan.sccore.cinematics.CinematicEditorDraft;
import io.zershyan.sccore.cinematics.CinematicEditorFields.Kind;
import io.zershyan.sccore.cinematics.CinematicEditorIds;
import io.zershyan.sccore.cinematics.CinematicEditorTimeline;
import io.zershyan.sccore.cinematics.CinematicEditorTimeline.Lane;
import io.zershyan.sccore.cinematics.CinematicEditorTimeline.Ref;
import io.zershyan.sccore.cinematics.CinematicSample;
import io.zershyan.sccore.cinematics.CinematicSampler;
import io.zershyan.sccore.cinematics.CinematicVisuals;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets.Code;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets.Result;
import io.zershyan.sccore.cinematics.network.CinematicEditorPackets.Upload;
import io.zershyan.sccore.cinematics.network.CinematicEditorTransfer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@PrefixGameTestTemplate(false)
public final class CinematicEditorGameTests {
    private static final String TEMPLATE = "cinematics_test";

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void editorDocuments(GameTestHelper test) throws IOException {
        for (var scene : List.of(CinematicSample.hall(), CinematicSample.stage())) {
            var draft = new CinematicEditorDraft(SCCore.id("roundtrip"), "", "", scene);
            test.assertValueEqual(CinematicEditorDraft.decode(draft.export()), scene, "标准 JSON 保留原版格式与全场轨道");
        }
        rejectsDocument(test, "{\"duration_ticks\":}".getBytes(StandardCharsets.UTF_8));
        rejectsDocument(test, new byte[]{(byte) 0xc3, 0x28});
        rejectsDocument(test, new byte[CinematicCodecs.MAX_JSON_BYTES + 1]);
        rejectsDocument(test, ("[".repeat(60) + "0" + "]".repeat(60)).getBytes(StandardCharsets.UTF_8));
        for (String id : List.of("sccore:a/../b", "sccore:/a", "sccore:aux/path", "con:shot", "sccore:a//b", "sccore:nested/fail.json")) {
            test.assertFalse(CinematicEditorIds.writable(ResourceLocation.parse(id)), "不应允许发布到该目标：" + id);
        }
        test.assertTrue(CinematicEditorIds.writable(SCCore.id("nested/shot")), "允许合法的命名空间子目录");
        test.succeed();
    }

    private static void rejectsDocument(GameTestHelper test, byte[] data) {
        try {
            CinematicEditorDraft.decode(data);
        } catch (IOException | RuntimeException rejected) {
            return;
        }
        test.fail("无效文档被接受");
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void editorFragments(GameTestHelper test) {
        byte[] bytes = new byte[CinematicEditorTransfer.PART_BYTES * 2 + 18];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) i;
        var data = new CinematicEditorTransfer(bytes.length);
        test.assertFalse(data.append(1, new byte[CinematicEditorTransfer.PART_BYTES]), "首片不能跳号");
        test.assertFalse(data.append(0, new byte[16]), "中间片不能截断");
        var session = UUID.randomUUID();
        CinematicEditorTransfer.split(bytes, (index, chunk) -> {
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                CinematicEditorPackets.Request.CODEC.encode(buffer, new CinematicEditorPackets.Request(session, 7,
                        new CinematicEditorPackets.UploadPart(index, chunk)));
                test.assertTrue(buffer.readableBytes() < 32_767, "分片必须适配服务器方向的载荷限额");
                var decoded = CinematicEditorPackets.Request.CODEC.decode(buffer);
                var part = (CinematicEditorPackets.UploadPart) decoded.operation();
                test.assertTrue(decoded.session().equals(session) && decoded.number() == 7 && data.append(part.index(), part.bytes()), "上传分片协议往返");
                test.assertFalse(data.append(part.index(), part.bytes()), "同一片不能重复接收");
            } finally {
                buffer.release();
            }
        });
        test.assertTrue(data.complete() && Arrays.equals(data.contents(), bytes), "分片必须按声明长度无损重组");
        test.succeed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    public static void editorTimeline(GameTestHelper test) {
        var legacy = CinematicSample.hall();
        var draft = new CinematicEditorDraft(SCCore.id("edit"), "", "", legacy);
        var target = new CinematicSampler.Target(CinematicAnchor.WORLD, Vec3.ZERO);
        var atSplit = CinematicSampler.view(CinematicSampler.camera(legacy), 60, CinematicAnchor.WORLD, role -> target);
        var cut = draft.edit(doc -> CinematicEditorTimeline.add(doc, lane(draft, Lane.SHOTS), 60, null));
        var afterSplit = CinematicSampler.view(CinematicSampler.camera(draft.scene()), 60, CinematicAnchor.WORLD, role -> target);
        test.assertTrue(atSplit != null && afterSplit != null && atSplit.position().distanceToSqr(afterSplit.position()) < 1.0e-10
                && atSplit.fov() == afterSplit.fov(), "分割边界应继承真实采样姿态，不能跳回上一关键帧");
        var shots = CinematicSampler.camera(draft.scene()).shots();
        test.assertTrue(shots.size() == 3 && shots.get(0).end() == 60 && shots.get(1).start() == 60 && shots.get(1).keys().getFirst().tick() == 60,
                "分割须维持分镜连续及首帧约束");
        draft.edit(doc -> CinematicEditorTimeline.move(doc, cut, 64));
        shots = CinematicSampler.camera(draft.scene()).shots();
        test.assertTrue(shots.get(0).end() == 64 && shots.get(1).keys().getFirst().tick() == 64 && draft.scene().formatVersion() == 1,
                "移动边界需同时移动前镜终点和本镜首帧，旧功能仍用 v1");
        var previous = draft.scene();
        try {
            draft.edit(doc -> CinematicEditorTimeline.apply(doc, Ref.SCENE, Map.of("duration_ticks", "50")));
            test.fail("缩短时长不得静默丢掉越界条目");
        } catch (IllegalStateException expected) {
            test.assertTrue(draft.scene() == previous, "无效事务不应提交");
        }
        test.assertTrue(draft.undo() && draft.redo() && draft.scene() == previous, "拖动应是单个可撤销事务");
        draft.edit(doc -> CinematicEditorTimeline.addTrack(doc, Kind.VISUALS));
        test.assertTrue(draft.scene().formatVersion() == 2 && draft.undo() && draft.scene().formatVersion() == 1, "新增 v2 轨道升级，撤销还原旧版本");

        var stage = new CinematicEditorDraft(SCCore.id("stage_edit"), "", "", CinematicSample.stage());
        var firstSubtitle = lane(stage, Lane.SUBTITLES).spans().getFirst().ref();
        stage.edit(doc -> CinematicEditorTimeline.apply(doc, firstSubtitle, Map.of("text", "离线预览字幕", "translate", "false")));
        stage.edit(doc -> CinematicEditorTimeline.capture(doc, 0, 0, Map.of("fov", "91")));
        var sample = CinematicSampler.view(CinematicSampler.camera(stage.scene()), 0, CinematicAnchor.WORLD, role -> null);
        var visuals = io.zershyan.sccore.cinematics.CinematicPresentation.withTargetRefs(stage.scene(), Map.of()).visuals();
        test.assertTrue(sample != null && sample.fov() == 91 && Objects.requireNonNull(CinematicVisuals.subtitle(visuals, 12)).text().equals("离线预览字幕")
                && CinematicVisuals.subtitle(visuals, 95) == null, "编辑后的镜头和字幕按游标时刻采样");
        test.succeed();
    }

    private static CinematicEditorTimeline.Row lane(CinematicEditorDraft draft, Lane lane) {
        return CinematicEditorTimeline.rows(draft.document()).stream().filter(row -> row.lane() == lane).findFirst().orElseThrow();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE)
    @SuppressWarnings("removal")
    public static void editorPermissions(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var player = test.makeMockServerPlayerInLevel();
        var players = server.getPlayerList();
        try {
            test.assertFalse(CinematicEditorServer.canEdit(player), "在线普通玩家不得获得编辑权限");
            players.getOps().add(new ServerOpListEntry(player.getGameProfile(), 2, false));
            test.assertTrue(CinematicEditorServer.canEdit(player), "在线等级 2 及以上玩家具备编辑权限");
            players.deop(player.getGameProfile());
            test.assertFalse(CinematicEditorServer.canEdit(player), "已读取的身份不能在降权后继续写入");
            test.succeed();
        } finally {
            if (players.isOp(player.getGameProfile())) players.deop(player.getGameProfile());
            players.remove(player);
        }
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE, timeoutTicks = 280)
    public static void editorPublishesAndRollsBack(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var cinematics = Objects.requireNonNull(CinematicServer.get(server));
        var catalog = cinematics.catalog();
        var id = SCCore.id("gametest/scene_" + UUID.randomUUID());
        var oldScene = CinematicSample.hall();
        var newScene = CinematicSample.stage();
        var rollbackNext = new AtomicBoolean();
        var publisher = new CinematicEditorPublisher(server, catalog, cinematics::editorPlayable, selection -> rollbackNext.getAndSet(false)
                ? CompletableFuture.failedFuture(new IOException("GameTest 注入一次重载失败")) : server.reloadResources(selection));
        var response = new AtomicReference<Result>();
        var path = sceneFile(server, id);
        byte[] legacy = new CinematicEditorDraft(id, "", "", oldScene).export();
        byte[] current = new CinematicEditorDraft(id, "", "", newScene).export();
        var first = new Upload(id, "", true, legacy.length);
        test.assertValueEqual(publisher.rejection(new Upload(SCCore.id(CinematicSample.ID), "", true, legacy.length)), Code.CONFLICT, "内置场景不能被覆盖");
        publisher.publish(first, legacy, () -> true, response::set);
        var sequence = test.startSequence();
        sequence.thenWaitUntil(() -> successfulReply(test, response, Code.OK)).thenExecute(() -> {
            test.assertValueEqual(catalog.find(id), oldScene, "首次发布须通过实际数据包重载");
            var revision = catalog.revision(id);
            test.assertTrue(revision.equals(CinematicEditorStorage.digest(legacy)) && Files.isRegularFile(path), "目录须保留托管来源和磁盘版本");
            test.assertValueEqual(publisher.rejection(first), Code.CONFLICT, "禁止覆盖陈旧版本");
            response.set(null);
            rollbackNext.set(true);
            publisher.publish(new Upload(id, revision, true, current.length), current, () -> true, response::set);
        }).thenWaitUntil(() -> successfulReply(test, response, Code.RELOAD_FAILED)).thenExecute(() -> {
            test.assertValueEqual(catalog.find(id), oldScene, "失败后恢复旧场景");
            test.assertTrue(Arrays.equals(read(path), legacy), "失败后恢复原文件字节");
            response.set(null);
            publisher.publish(new Upload(id, catalog.revision(id), true, current.length), current, () -> true, response::set);
        }).thenWaitUntil(() -> successfulReply(test, response, Code.OK)).thenExecute(() -> {
            test.assertValueEqual(catalog.find(id), newScene, "恢复后可正常再次发布");
            publisher.close();
            test.assertTrue(Arrays.equals(read(path), current), "停服不能回滚已经确认的场景");
        });
        var overwriteReload = new CompletableFuture<Void>();
        var overwrites = new AtomicInteger();
        var stopped = new AtomicBoolean();
        var overwriteReply = new AtomicReference<Result>();
        var overwrite = new CinematicEditorPublisher(server, catalog, cinematics::editorPlayable, selection -> {
            overwrites.incrementAndGet();
            return overwriteReload;
        });
        sequence.thenExecute(() -> overwrite.publish(new Upload(id, catalog.revision(id), true, legacy.length),
                legacy, () -> true, overwriteReply::set))
                .thenWaitUntil(() -> test.assertTrue(overwrites.get() == 1, "覆盖已进入待确认重载"))
                .thenExecute(() -> {
                    test.assertTrue(Arrays.equals(read(path), legacy), "停服前覆盖文件确已写入");
                    server.tell(new TickTask(server.getTickCount(), () -> {
                        overwriteReload.completeExceptionally(new IOException("GameTest 注入迟到的重载失败"));
                        overwrite.close();
                        stopped.set(true);
                    }));
                }).thenWaitUntil(() -> test.assertTrue(stopped.get(), "已关闭覆盖发布"))
                .thenExecuteAfter(2, () -> {
                    try {
                        test.assertTrue(Arrays.equals(read(path), current), "停服须恢复覆盖前的原始字节");
                        test.assertTrue(overwriteReply.get() == null && overwrites.get() == 1, "已排队的重载回调不能回复或再次重载");
                    } finally {
                        deleteScene(path);
                    }
                }).thenSucceed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE, batch = "cinematic_shutdown", timeoutTicks = 280)
    public static void editorRestoresUnconfirmedSceneOnStop(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var cinematics = Objects.requireNonNull(CinematicServer.get(server));
        var catalog = cinematics.catalog();
        var id = SCCore.id("gametest/scene_" + UUID.randomUUID());
        var path = sceneFile(server, id);
        var sample = CinematicSample.hall();
        byte[] scene = new CinematicEditorDraft(id, "", "", sample).export();
        var repository = server.getPackRepository();
        var originalSelection = List.copyOf(repository.getSelectedIds());
        String pack = CinematicEditorStorage.PACK_ID;
        repository.removePack(pack);
        var confirmation = new CompletableFuture<Void>();
        var reloads = new AtomicInteger();
        var response = new AtomicReference<Result>();
        var publisher = new CinematicEditorPublisher(server, catalog, cinematics::editorPlayable, selection -> {
            reloads.incrementAndGet();
            return server.reloadResources(selection).thenCompose(ignored -> confirmation);
        });
        publisher.publish(new Upload(id, "", true, scene.length), scene, () -> true, response::set);
        test.startSequence().thenWaitUntil(() -> test.assertTrue(sample.equals(catalog.find(id)), "重载已应用但编辑器尚未确认"))
                .thenExecute(() -> {
                    try {
                        test.assertTrue(Arrays.equals(read(path), scene) && response.get() == null, "停服前新文件确已写入且未确认");
                        test.assertTrue(repository.getSelectedIds().contains(pack), "重载确已启用托管包");
                        publisher.close();
                        test.assertTrue(Files.notExists(path), "停服返回前必须撤销未确认的新场景");
                        var packs = server.getWorldData().getDataConfiguration().dataPacks();
                        test.assertFalse(repository.getSelectedIds().contains(pack) || packs.getEnabled().contains(pack), "停服须撤销托管包启用");
                        test.assertTrue(packs.getDisabled().contains(pack), "未确认的托管包不能在下次启动时被自动启用");
                        confirmation.complete(null);
                    } finally {
                        publisher.close();
                        deleteScene(path);
                        server.reloadResources(originalSelection).join();
                    }
                }).thenExecuteAfter(2, () -> {
                    test.assertTrue(response.get() == null && reloads.get() == 1, "停服后的重载完成不能回复或再次重载");
                    test.assertTrue(Files.notExists(path) && catalog.find(id) == null, "重新加载不能读到已撤销的场景");
                }).thenSucceed();
    }

    @GameTest(templateNamespace = SCCore.MODID, template = TEMPLATE, batch = "cinematic_shutdown_recovery", timeoutTicks = 280)
    public static void editorIgnoresRecoveryCompletionAfterStop(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var cinematics = Objects.requireNonNull(CinematicServer.get(server));
        var id = SCCore.id("gametest/scene_" + UUID.randomUUID());
        var path = sceneFile(server, id);
        byte[] scene = new CinematicEditorDraft(id, "", "", CinematicSample.hall()).export();
        var recovery = new CompletableFuture<Void>();
        var reloads = new AtomicInteger();
        var response = new AtomicReference<Result>();
        var publisher = new CinematicEditorPublisher(server, cinematics.catalog(), cinematics::editorPlayable, selection ->
                reloads.incrementAndGet() == 1 ? CompletableFuture.failedFuture(new IOException("GameTest 注入发布重载失败")) : recovery);
        publisher.publish(new Upload(id, "", true, scene.length), scene, () -> true, response::set);
        test.startSequence().thenWaitUntil(() -> test.assertTrue(reloads.get() == 2, "文件已回滚，恢复重载尚未完成"))
                .thenExecute(() -> {
                    try {
                        test.assertTrue(Files.notExists(path) && response.get() == null, "停服前磁盘已回滚，但恢复结果尚未确认");
                        publisher.close();
                        recovery.complete(null);
                    } finally {
                        publisher.close();
                        deleteScene(path);
                    }
                }).thenExecuteAfter(2, () -> {
                    test.assertTrue(response.get() == null && reloads.get() == 2, "已关闭的恢复回调不能回复或再次重载");
                }).thenSucceed();
    }

    private static Path sceneFile(MinecraftServer server, ResourceLocation id) {
        return server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(CinematicEditorStorage.PACK_DIRECTORY)
                .resolve("data").resolve(id.getNamespace()).resolve("cinematics").resolve(id.getPath() + ".json");
    }

    private static void deleteScene(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void successfulReply(GameTestHelper test, AtomicReference<Result> response, Code expected) {
        var received = response.get();
        test.assertTrue(received != null && received.code() == expected, "发布结果预期 " + expected + "，实际 " + received);
    }

    private static byte[] read(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
