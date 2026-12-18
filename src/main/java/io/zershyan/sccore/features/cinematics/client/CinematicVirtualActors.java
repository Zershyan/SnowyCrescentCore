package io.zershyan.sccore.features.cinematics.client;

import com.mojang.authlib.GameProfile;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.scene.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.Clip;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.VirtualModel;
import io.zershyan.sccore.api.cinematics.scene.CinematicScene.VirtualTrack;
import io.zershyan.sccore.api.cinematics.events.CinematicVirtualAnimationEvent;
import io.zershyan.sccore.features.cinematics.CinematicSampler;
import io.zershyan.sccore.features.cinematics.CinematicSampler.Target;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.DoubleFunction;

final class CinematicVirtualActors {
    private final Map<String, Actor> actors = new LinkedHashMap<>();
    private boolean loggedRender;

    CinematicVirtualActors(CinematicAnchor anchor, List<VirtualTrack> tracks) {
        for (VirtualTrack track : tracks) {
            boolean player = track.model() == VirtualModel.PLAYER;
            add(track.role(), time -> Frame.standing(CinematicSampler.pose(track.keys(), track.space(), time, anchor)),
                    player ? (level, viewer) -> player(level, viewer.getSkin()) : (level, viewer) -> EntityType.VILLAGER.create(level),
                    player ? EntityType.PLAYER : EntityType.VILLAGER, track.clips());
        }
    }

    void add(String role, DoubleFunction<@Nullable Frame> sample, BiFunction<ClientLevel, LocalPlayer, @Nullable Entity> factory,
             EntityType<?> model, List<Clip> clips) {
        actors.put(role, new Actor(role, sample, factory, model, clips));
    }

    @Nullable Target target(String role, double time) {
        Actor actor = actors.get(role);
        if (actor == null) return null;
        Frame frame = actor.sample.apply(time);
        if (frame == null) return null;
        var pose = frame.pose;
        Entity entity = actor.entity;
        double eye = (entity == null ? actor.model.getDimensions() : entity.getDimensions(frame.stance)).eyeHeight();
        return new Target(new CinematicAnchor(pose.position(), pose.yaw()), pose.position().add(0, eye, 0), frame.headYaw, pose.pitch());
    }

    void render(UUID session, RenderLevelStageEvent event, ClientLevel level, LocalPlayer viewer, double time, float partial) {
        if (actors.isEmpty()) return;
        var mc = Minecraft.getInstance();
        var dispatcher = mc.getEntityRenderDispatcher();
        var buffers = mc.renderBuffers().bufferSource();
        var camera = event.getCamera().getPosition();
        boolean rendered = false;
        for (Actor actor : actors.values()) {
            Frame frame = actor.sample.apply(time);
            if (frame == null || !CinematicController.loaded(level, frame.pose.position())) continue;
            if (actor.entity == null) actor.entity = actor.factory.apply(level, viewer);
            Entity entity = actor.entity;
            if (entity == null) continue;
            actor.animate(time);
            if (actor.role.equals(CinematicController.INSTANCE.eyeRole())) continue;
            place(entity, frame);
            if (!dispatcher.shouldRender(entity, event.getFrustum(), camera.x, camera.y, camera.z)) continue;
            var relative = frame.pose.position().subtract(camera);
            dispatcher.render(entity, relative.x, relative.y, relative.z, frame.pose.yaw(), partial, event.getPoseStack(), buffers,
                    dispatcher.getPackedLightCoords(entity, partial));
            rendered = true;
        }
        if (rendered) {
            buffers.endBatch();
            if (!loggedRender) {
                loggedRender = true;
                SCCore.LOGGER.debug("过场 {} 已绘制客户端虚拟替身", session);
            }
        }
    }

    boolean owns(Entity entity) {
        return actors.values().stream().anyMatch(actor -> actor.entity == entity);
    }

    void close() {
        actors.values().forEach(Actor::close);
        actors.clear();
    }

    private static void place(Entity entity, Frame frame) {
        var pose = frame.pose;
        entity.setPose(frame.stance);
        entity.setPos(pose.position());
        entity.setOldPosAndRot();
        entity.setYRot(pose.yaw());
        entity.setXRot(pose.pitch());
        entity.yRotO = pose.yaw();
        entity.xRotO = pose.pitch();
        if (entity instanceof LivingEntity living) {
            living.setYBodyRot(pose.yaw());
            living.setYHeadRot(frame.headYaw);
            living.yBodyRotO = pose.yaw();
            living.yHeadRotO = frame.headYaw;
        }
    }

    record Frame(CinematicSampler.Pose pose, float headYaw, Pose stance) {
        static @Nullable Frame standing(@Nullable CinematicSampler.Pose pose) {
            return pose == null ? null : new Frame(pose, pose.yaw(), Pose.STANDING);
        }
    }

    private static final class Actor {
        final String role;
        final DoubleFunction<@Nullable Frame> sample;
        final BiFunction<ClientLevel, LocalPlayer, @Nullable Entity> factory;
        final EntityType<?> model;
        final List<Clip> clips;
        @Nullable Entity entity;
        @Nullable Clip clip;
        List<Runnable> cleanup = List.of();
        double time;

        Actor(String role, DoubleFunction<@Nullable Frame> sample, BiFunction<ClientLevel, LocalPlayer, @Nullable Entity> factory,
              EntityType<?> model, List<Clip> clips) {
            this.role = role;
            this.sample = sample;
            this.factory = factory;
            this.model = model;
            this.clips = clips;
        }

        void animate(double time) {
            this.time = time;
            if (!(entity instanceof RemotePlayer player)) return;
            Clip next = CinematicSampler.clip(clips, time);
            if (next == clip) return;
            close();
            clip = next;
            if (next != null) {
                var event = new CinematicVirtualAnimationEvent(player, next, partial -> this.time - next.start());
                try {
                    NeoForge.EVENT_BUS.post(event);
                } catch (RuntimeException exception) {
                    SCCore.LOGGER.warn("无法为替身 {} 装载动作 {}", role, next.animation(), exception);
                } finally {
                    cleanup = event.cleanup();
                }
            }
        }

        void close() {
            for (Runnable action : cleanup) {
                try {
                    action.run();
                } catch (RuntimeException exception) {
                    SCCore.LOGGER.warn("无法释放替身 {} 的动作层", role, exception);
                }
            }
            cleanup = List.of();
            clip = null;
        }
    }

    static RemotePlayer player(ClientLevel level, PlayerSkin skin) {
        return new PuppetPlayer(level, skin);
    }

    private static final class PuppetPlayer extends RemotePlayer {
        private final PlayerSkin skin;

        PuppetPlayer(ClientLevel level, PlayerSkin skin) {
            super(level, new GameProfile(UUID.randomUUID(), "SCCorePuppet"));
            this.skin = skin;
        }

        @Override
        public PlayerSkin getSkin() {
            return skin;
        }
    }
}
