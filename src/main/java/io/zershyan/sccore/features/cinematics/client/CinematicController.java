package io.zershyan.sccore.features.cinematics.client;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.events.CinematicAnimationEvent;
import io.zershyan.sccore.api.cinematics.events.CinematicLifecycleEvent.EndReason;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.SkipMode;
import io.zershyan.sccore.api.cinematics.scene.CinematicVisualTrack;
import io.zershyan.sccore.features.cinematics.CinematicClock;
import io.zershyan.sccore.features.cinematics.CinematicJson;
import io.zershyan.sccore.features.cinematics.CinematicPoseBuffer;
import io.zershyan.sccore.features.cinematics.CinematicPresentation;
import io.zershyan.sccore.features.cinematics.CinematicPresentation.TargetRef;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicSampler.CameraFrame;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Pose;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Target;
import io.zershyan.sccore.features.cinematics.CinematicSampler.View;
import io.zershyan.sccore.features.cinematics.CinematicValidation;
import io.zershyan.sccore.features.cinematics.CinematicVisuals;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets.*;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

public final class CinematicController {
    public static final CinematicController INSTANCE = new CinematicController();
    private static final int MISSING_GRACE = 12;
    private @Nullable Playback current;
    private @Nullable CinematicLocalPreview preview;
    private @Nullable UUID rejected;
    private @Nullable View rendered;
    private double renderedAt;
    private final CinematicSampler.CameraBlend blend = new CinematicSampler.CameraBlend();
    private @Nullable ReturnShot returning;
    private @Nullable PreviewSource previewSource;
    private int tick;

    private CinematicController() {
    }

    public void receive(ToClient packet) {
        switch (packet.message()) {
            case Prepare prepare -> prepare(packet, prepare);
            case Clock clock -> {
                Playback playback = accept(packet);
                if (playback == null) return;
                playback.lastSync = tick;
                if (playback.clock.revision() > clock.revision() || playback.seekEpoch > clock.seekEpoch()) return;
                boolean sought = clock.seekEpoch() != playback.seekEpoch;
                if (playback.effects != null) {
                    if (sought) playback.effects.seek(clock.position());
                    else if (clock.paused() && !playback.paused) playback.effects.stop();
                }
                playback.seekEpoch = clock.seekEpoch();
                playback.paused = clock.paused();
                if (playback.clock.synchronize(clock.revision(), clock.position(), clock.paused() ? 0 : clock.rate(), clock.latencyMillis())) {
                    playback.targets.clear();
                    playback.missingTicks = 0;
                    playback.move = null;
                    if (sought) {
                        playback.lastView = null;
                        resetView();
                    }
                }
            }
            case End end -> {
                Playback playback = accept(packet);
                if (playback != null) {
                    var exit = end.reason() == EndReason.COMPLETE ? returnShot(playback.presentation, playback.player, playback.level) : null;
                    clear();
                    returning = exit;
                }
                if (playback != null || packet.session().equals(rejected)) {
                    rejected = null;
                    showEnd(end.reason());
                }
            }
            case ActorPose motion -> {
                Playback playback = accept(packet);
                if (playback == null) return;
                Pose pose = motion.pose();
                if (!CinematicValidation.validPosition(pose.position()) || !CinematicValidation.validAngle(pose.yaw())
                        || !(Math.abs(pose.pitch()) <= 90) || motion.interpolationTicks() > 10) return;
                LocalPlayer player = playback.player;
                var origin = new Pose(player.position(), player.getYRot(), player.getXRot());
                if (playback.move == null) playback.move = new CinematicPoseBuffer(origin, motion);
                else playback.move.receive(origin, motion);
            }
            case ActorAnimation motion -> NeoForge.EVENT_BUS.post(new CinematicAnimationEvent(new CinematicAnimationEvent.Cue(
                    packet.session(), motion.actor(), motion.entityId(), motion.animation(), motion.revision(), motion.position(),
                    motion.duration(), motion.rate(), motion.latencyMillis())));
            case LeaveAudience ignored -> {
                Playback playback = accept(packet);
                if (playback != null) {
                    playback.virtualActors.close();
                    playback.stopEffects();
                    resetView();
                    playback.presentation = null;
                    playback.skipMode = SkipMode.DISABLED;
                    playback.votes = null;
                    playback.targets.clear();
                    playback.lastView = null;
                    showEnd(EndReason.SKIPPED);
                }
            }
            case VoteState votes -> {
                Playback playback = accept(packet);
                if (playback != null && playback.presentation != null) playback.votes = votes;
            }
        }
    }

    private void prepare(ToClient packet, Prepare prepare) {
        if (packet.session().equals(rejected)) return;
        if (current != null) {
            if (!current.id.equals(packet.session())) refuse(packet.session());
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || !player.isAlive() || mc.getCameraEntity() != player
                || !level.dimension().location().equals(prepare.dimension()) || prepare.duration() < 1
                || prepare.duration() > CinematicValidation.MAX_DURATION || !CinematicValidation.validPosition(prepare.anchor().origin())
                || !CinematicValidation.validAngle(prepare.anchor().yaw())) {
            refuse(packet.session());
            return;
        }
        try {
            CinematicPresentation presentation = prepare.presentation().length == 0 ? null : CinematicJson.read(CinematicPresentation.CODEC, prepare.presentation());
            if (presentation != null && presentation.duration() != prepare.duration()) {
                refuse(packet.session());
                return;
            }
            CinematicEditorClient.yieldToPlayback();
            stopPreview();
            resetView();
            current = new Playback(packet.session(), player, level, prepare.anchor(), prepare.duration(), presentation,
                    prepare.skipMode(), packet.sequence(), tick);
        } catch (IOException | RuntimeException e) {
            SCCore.LOGGER.warn("无法解码过场镜头：{}", e.getMessage());
            refuse(packet.session());
        }
    }

    public void advance() {
        tick++;
        Minecraft mc = Minecraft.getInstance();
        var local = preview;
        var exit = returning;
        if (exit != null && (mc.level != exit.level || mc.player != exit.player || !exit.player.isAlive()
                || mc.getCameraEntity() != exit.player || local == null && tick - exit.start >= exit.presentation.framing().exit().ticks())) {
            resetView();
        }
        boolean previewPlaying = local != null && local.playing();
        if (local != null && (mc.player != local.player || mc.level != local.level || !local.player.isAlive()
                || mc.getCameraEntity() != local.player || !local.advance())) {
            stopPreview();
            CinematicEditorClient.previewLost(local.position());
        } else if (previewPlaying && !local.playing()) {
            returning = returnShot(local.presentation, local.player, local.level);
        }
        Playback playback = current;
        if (playback == null) return;
        if (mc.player != playback.player || mc.level != playback.level || !playback.player.isAlive()
                || mc.getCameraEntity() != playback.player) {
            lose(playback);
            return;
        }
        if (!playback.clock.started()) {
            if (tick - playback.created >= CinematicPackets.PREPARE_TIMEOUT + 20) {
                lose(playback);
                return;
            }
            CinematicPresentation presentation = playback.presentation;
            if (!playback.ready && (presentation == null || firstViewReady(playback, presentation))) {
                playback.ready = true;
                reply(playback.id, Reply.READY);
            }
            return;
        }
        if (tick - playback.lastSync >= CinematicPackets.SILENCE_TIMEOUT) {
            lose(playback);
            return;
        }
        playback.clock.advance();
        double elapsed = playback.clock.elapsed(0);
        if (elapsed >= 0 && !playback.started) {
            playback.started = true;
            KeyMapping.releaseAll();
            var mode = mc.gameMode;
            if (mode != null) mode.stopDestroyBlock();
            playback.player.setSprinting(false);
        }
        if (playback.started && playback.presentation != null && !playback.paused && playback.effects != null) {
            playback.effects.advance(Math.min(elapsed, playback.duration));
        }
        if (elapsed >= playback.duration + CinematicPackets.SYNC_INTERVAL) {
            lose(playback);
            return;
        }
        CinematicPresentation presentation = playback.presentation;
        if (playback.started && presentation != null) {
            var frame = frame(playback, presentation, Math.min(elapsed, playback.duration), 0);
            View view = frame == null ? null : frame.sample();
            if (view == null || !loaded(playback.level, view.position())) {
                if (++playback.missingTicks >= MISSING_GRACE) lose(playback);
            } else {
                playback.missingTicks = 0;
                playback.lastView = view;
            }
        }
    }

    public void advanceActor() {
        Playback playback = current;
        if (playback == null || !playback.started) return;
        var movement = playback.move;
        if (movement == null) return;
        var pose = movement.advance();
        if (!loaded(playback.level, pose.position())) return;
        LocalPlayer player = playback.player;
        player.setPos(pose.position());
        player.setYRot(pose.yaw());
        player.setXRot(pose.pitch());
        player.setYHeadRot(player.getYRot());
        player.setYBodyRot(player.getYRot());
        player.setDeltaMovement(Vec3.ZERO);
        player.setOnGround(movement.onGround());
    }

    public void skip() {
        Playback playback = current;
        if (playback != null && playback.started && playback.presentation != null && playback.skipMode != SkipMode.DISABLED) {
            reply(playback.id, Reply.SKIP);
        }
    }
    public boolean locked() {
        var playback = current;
        return preview != null || playback != null && playback.started;
    }

    public boolean controlsCamera() {
        return presentation() != null;
    }

    @Nullable CinematicPresentation presentation() {
        var exit = returning;
        if (exit != null) return exit.presentation;
        var local = preview;
        if (local != null) return local.presentation;
        var playback = current;
        return playback == null || !playback.started ? null : playback.presentation;
    }

    @Nullable String eyeRole() {
        var view = previewSource == null ? rendered : previewSource.view;
        return view == null ? null : view.eyeRole();
    }

    public boolean capturingTransitionSource() { return previewSource != null; }

    void capturePreviewSource(double time, float partial, Runnable capture) {
        var local = preview;
        if (local == null || returning() || previewSource != null) return;
        var frame = local.frameAt(time, partial);
        if (frame == null) return;
        previewSource = new PreviewSource(time, frame.to(), local.presentation.visuals());
        try {
            capture.run();
        } finally {
            previewSource = null;
        }
    }

    public boolean localEyes() {
        return isLocalEye(eyeRole());
    }

    private boolean isLocalEye(@Nullable String role) {
        if (role == null) return false;
        if (role.isEmpty()) return true;
        var presentation = presentation();
        var ref = presentation == null ? null : presentation.targets().get(role);
        var player = Minecraft.getInstance().player;
        return ref != null && player != null && ref.uuid().equals(player.getUUID());
    }

    public void hideEyeActor(RenderLivingEvent.Pre<?, ?> event) {
        String role = eyeRole();
        if (role == null || role.isEmpty()) return;
        var presentation = presentation();
        var ref = presentation == null ? null : presentation.targets().get(role);
        if (ref != null && ref.uuid().equals(event.getEntity().getUUID())) event.setCanceled(true);
    }

    private @Nullable ReturnShot returnShot(@Nullable CinematicPresentation presentation, LocalPlayer player, ClientLevel level) {
        if (presentation == null || rendered == null) return null;
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        if (camera.getEntity() != player) return null;
        var from = new View(rendered.shotStart(), camera.getPosition(), camera.getYRot(), camera.getXRot(),
                camera.getRoll(), rendered.fov(), rendered.eyeRole());
        // 结束包可能在两次渲染之间跨刻到达，不能把上一帧已走完的小数刻再算一遍。
        var focus = from.focusOn(player.getEyePosition(camera.getPartialTickTime()));
        return new ReturnShot(player, level, presentation, from, Math.max(tick, renderedAt), focus);
    }

    void resetView() {
        returning = null;
        rendered = null;
        CinematicCompositor.reset();
    }

    public boolean returning() { return returning != null; }

    double returnProgress(float partial) {
        var exit = returning;
        return exit == null ? 0 : exit.presentation.framing().exit().progress(tick - exit.start + partial);
    }

    public double fov(Camera camera, double original, float partial) {
        if (camera != Minecraft.getInstance().gameRenderer.getMainCamera()) return original;
        if (previewSource != null) return previewSource.view.fov();
        if (rendered == null) return original;
        var exit = returning;
        return exit == null ? rendered.fov() : Mth.lerp(returnProgress(partial), exit.from.fov(), original);
    }

    public boolean hideHand() {
        var presentation = presentation();
        return presentation != null && !returning() && presentation.hideHand();
    }

    public @Nullable View view(Camera camera, float partial, UnaryOperator<View> prepareEyes) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null || camera != mc.gameRenderer.getMainCamera() || camera.getEntity() != player) return null;
        var source = previewSource;
        if (source != null) {
            var view = isLocalEye(source.view.eyeRole()) ? prepareEyes.apply(source.view) : source.view;
            return CinematicVisuals.shake(source.visuals, view, source.time);
        }
        var exit = returning;
        if (exit != null && camera.getEntity() == exit.player) {
            // 原版 setup 已处理原人称的碰撞距离和反向视角，真实第一人称也要在混合前采样。
            var original = new View(-1, camera.getPosition(), camera.getYRot(), camera.getXRot(), camera.getRoll(),
                    exit.from.fov(), camera.isDetached() ? null : "");
            var target = camera.isDetached() ? original : prepareEyes.apply(original);
            var frame = CameraFrame.returning(exit.from, target, returnProgress(partial), exit.focus, player.getEyePosition(partial));
            rendered = blend.compose(frame, rendered, target);
            return rendered;
        }
        var presentation = presentation();
        if (presentation == null) return null;
        double time = visualTime(partial);
        var frame = sceneFrame(presentation, time, partial);
        if (frame == null) return rendered;
        var to = frame.to();
        boolean toEyes = isLocalEye(to.eyeRole());
        var target = toEyes ? prepareEyes.apply(to) : to;
        var view = blend.compose(frame, rendered, target);
        if (!loaded(level, view.position())) return rendered;
        rendered = view;
        renderedAt = tick + (double) partial;
        if (!toEyes && frame.from() != null && localEyes()) prepareEyes.apply(frame.from());
        return CinematicVisuals.shake(presentation.visuals(), view, time);
    }

    private @Nullable CameraFrame sceneFrame(CinematicPresentation presentation, double elapsed, float partial) {
        var local = preview;
        if (local != null) return local.frame(partial);
        Playback playback = current;
        if (playback == null) return null;
        var frame = frame(playback, presentation, elapsed, partial);
        if (frame == null) return rendered == null && playback.lastView != null ? new CameraFrame(playback.lastView) : null;
        if (playback.renderedShot != frame.to().shotStart()) {
            playback.renderedShot = frame.to().shotStart();
            SCCore.LOGGER.debug("过场 {} 进入分镜 {}，时间轴 {}", playback.id, playback.renderedShot, elapsed);
        }
        return frame;
    }

    public void clear() {
        resetView();
        stopPreview();
        Playback playback = current;
        current = null;
        if (playback == null) return;
        playback.virtualActors.close();
        playback.stopEffects();
        if (playback.started) {
            KeyMapping.releaseAll();
            SCCore.LOGGER.debug("过场 {} 已释放本地控制", playback.id);
        }
    }

    @Nullable CinematicVisualTrack visuals() {
        var local = preview;
        if (local != null) return local.presentation.visuals();
        var playback = current;
        var presentation = playback == null ? null : playback.presentation;
        return presentation == null || !playback.started ? null : presentation.visuals();
    }

    @Nullable VoteState votes() {
        var playback = current;
        return playback == null || !playback.started ? null : playback.votes;
    }

    public void noteVisual(String category) {
        var local = preview;
        if (local != null) {
            if (local.reportedVisuals.add(category)) SCCore.LOGGER.debug("私有预览 {} 已绘制{}", local.id, category);
            return;
        }
        var playback = current;
        if (playback != null && playback.reportedVisuals.add(category)) SCCore.LOGGER.debug("过场 {} 已绘制{}", playback.id, category);
    }

    double visualTime(float partial) {
        if (previewSource != null) return previewSource.time;
        var local = preview;
        if (local != null) return local.time(partial);
        var playback = current;
        return playback == null ? 0 : Math.clamp(playback.clock.elapsed(partial), 0, playback.duration);
    }

    public @Nullable CinematicVisualTrack.EnvironmentKey environment(ClientLevel level, float partial) {
        var local = preview;
        var playback = current;
        if (local != null ? local.level != level : playback == null || playback.level != level) return null;
        var visuals = visuals();
        return visuals == null ? null : CinematicVisuals.environment(visuals, visualTime(partial));
    }

    public void renderVirtual(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var local = preview;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        if (local != null) {
            if (event.getCamera().getEntity() == local.player) local.actors.render(local.id, event, local.level, local.player, visualTime(partial), partial);
            return;
        }
        var playback = current;
        if (playback == null || !playback.started || playback.presentation == null || event.getCamera().getEntity() != playback.player) return;
        playback.virtualActors.render(playback.id, event, playback.level, playback.player, visualTime(partial), partial);
    }

    public void hideVirtualName(RenderNameTagEvent event) {
        var local = preview;
        var playback = current;
        if (local != null && local.actors.owns(event.getEntity()) || playback != null && playback.virtualActors.owns(event.getEntity())) event.setCanRender(TriState.FALSE);
    }

    public void resetConnection() {
        clear();
        rejected = null;
        tick = 0;
    }

    boolean hasPlayback() { return current != null; }

    @Nullable CinematicLocalPreview preview() { return preview; }

    boolean startPreview(CinematicScene scene, CinematicPreviewStage stage, int position, boolean play) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var level = mc.level;
        if (current != null || preview != null || level == null || player == null || !player.isAlive() || mc.getCameraEntity() != player) return false;
        var local = new CinematicLocalPreview(scene, stage, player, level, position, play);
        if (!local.ready()) {
            local.close();
            return false;
        }
        resetView();
        preview = local;
        KeyMapping.releaseAll();
        SCCore.LOGGER.debug("过场编辑器已开始私有预览 {}", local.id);
        return true;
    }

    void stopPreview() {
        var local = preview;
        if (local == null) return;
        resetView();
        preview = null;
        local.close();
        KeyMapping.releaseAll();
    }

    private static boolean firstViewReady(Playback playback, CinematicPresentation presentation) {
        var view = frame(playback, presentation, 0, 0);
        return view != null && loaded(playback.level, view.sample().position());
    }

    private static @Nullable CameraFrame frame(Playback playback, CinematicPresentation presentation, double elapsed, float partial) {
        return CinematicSampler.frame(presentation.camera(), elapsed, playback.anchor, role -> {
            Target virtual = playback.virtualActors.target(role, elapsed);
            if (virtual != null) return virtual;
            TargetRef reference = presentation.targets().get(role);
            if (reference == null) return null;
            var entity = CinematicPreviewStage.entity(playback.level, reference);
            if (entity != null) {
                Target target = CinematicPreviewStage.target(entity, partial);
                playback.targets.put(role, new SeenTarget(target, playback.clock.elapsed(0)));
                return target;
            }
            SeenTarget previous = playback.targets.get(role);
            return previous != null && playback.clock.elapsed(0) - previous.tick() < MISSING_GRACE ? previous.target() : null;
        }, CinematicPreviewStage.target(playback.player, partial));
    }

    static boolean loaded(ClientLevel level, Vec3 position) {
        if (!CinematicValidation.validPosition(position)) return false;
        BlockPos block = BlockPos.containing(position);
        return !level.isOutsideBuildHeight(block)
                && level.getChunkSource().getChunk(block.getX() >> 4, block.getZ() >> 4, ChunkStatus.FULL, false) != null;
    }

    private @Nullable Playback accept(ToClient packet) {
        Playback playback = current;
        if (playback == null || !playback.id.equals(packet.session()) || packet.sequence() <= playback.sequence) return null;
        playback.sequence = packet.sequence();
        return playback;
    }

    private void lose(Playback playback) {
        clear();
        refuse(playback.id);
    }

    private void refuse(UUID id) {
        rejected = id;
        reply(id, Reply.UNAVAILABLE);
    }

    private static void showEnd(EndReason reason) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || reason == EndReason.COMPLETE || reason == EndReason.STOPPED) return;
        SCCore.LOGGER.debug("本地过场结束原因：{}", reason);
        player.displayClientMessage(Component.translatable("command.sccore.cg.end." + reason.name().toLowerCase(Locale.ROOT)), true);
    }

    private static void reply(UUID id, Reply reply) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null && connection.hasChannel(Response.TYPE)) PacketDistributor.sendToServer(new Response(id, reply));
    }

    private record PreviewSource(double time, View view, CinematicVisualTrack visuals) {}

    private record ReturnShot(LocalPlayer player, ClientLevel level, CinematicPresentation presentation, View from,
                              double start, @Nullable Vec3 focus) {}

    private record SeenTarget(Target target, double tick) {
    }

    private static final class Playback {
        final UUID id;
        final LocalPlayer player;
        final ClientLevel level;
        final CinematicAnchor anchor;
        final int duration;
        @Nullable CinematicPresentation presentation;
        SkipMode skipMode;
        @Nullable VoteState votes;
        final CinematicClock clock = new CinematicClock();
        final CinematicVirtualActors virtualActors;
        final @Nullable CinematicEffects effects;
        int seekEpoch;
        boolean paused;
        final Map<String, SeenTarget> targets = new HashMap<>();
        final Set<String> reportedVisuals = new HashSet<>();
        final int created;
        int sequence;
        int lastSync;
        int missingTicks;
        int renderedShot = -1;
        boolean ready;
        boolean started;
        @Nullable View lastView;
        @Nullable CinematicPoseBuffer move;

        void stopEffects() {
            if (effects != null) effects.stop();
        }
        Playback(UUID id, LocalPlayer player, ClientLevel level, CinematicAnchor anchor, int duration,
                 @Nullable CinematicPresentation presentation, SkipMode skipMode, int sequence, int created) {
            this.id = id;
            this.player = player;
            this.level = level;
            this.anchor = anchor;
            this.duration = duration;
            this.presentation = presentation;
            virtualActors = new CinematicVirtualActors(anchor, presentation == null ? java.util.List.of() : presentation.virtualActors());
            effects = presentation == null ? null : new CinematicEffects(id, level, anchor, presentation.visuals());
            this.skipMode = skipMode;
            this.sequence = sequence;
            this.created = created;
        }
    }
}
