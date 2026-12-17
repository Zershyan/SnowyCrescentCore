package io.zershyan.sccore.handler.common;

import io.zershyan.sccore.api.cinematics.events.CinematicRegistrationEvent;
import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class CinematicServerHandler {
    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener((ServerAboutToStartEvent event) ->
                CinematicServer.start(event.getServer(), gameBus.post(new CinematicRegistrationEvent())));
        gameBus.addListener((OnDatapackSyncEvent event) -> {
            if (event.getPlayer() == null) CinematicServer.reload(event.getPlayerList().getServer());
        });
        gameBus.addListener((ServerTickEvent.Post event) -> CinematicServer.tick(event.getServer()));
        gameBus.addListener((ServerStoppingEvent event) -> CinematicServer.stop(event.getServer()));
        gameBus.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> playerLost(event.getEntity()));
        gameBus.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> playerLost(event.getEntity()));
        gameBus.addListener(EventPriority.LOWEST, CinematicServerHandler::death);
        gameBus.addListener(CinematicServerHandler::tracking);
        gameBus.addListener((EntityLeaveLevelEvent event) -> {
            if (event.getEntity() instanceof Mob mob && event.getLevel() instanceof ServerLevel level) CinematicServer.removeNpc(mob, level);
        });
        gameBus.addListener(EventPriority.LOWEST, (EntityTeleportEvent event) -> {
            if (!event.isCanceled()) npcLost(event.getEntity());
        });
    }

    private static void death(LivingDeathEvent event) {
        if (event.isCanceled()) return;
        playerLost(event.getEntity());
        npcLost(event.getEntity());
    }

    private static void playerLost(Entity entity) {
        if (entity instanceof ServerPlayer player) CinematicServer.participantLost(player);
    }

    private static void npcLost(Entity entity) {
        if (entity instanceof Mob mob && mob.level() instanceof ServerLevel level) CinematicServer.removeNpc(mob, level);
    }

    private static void tracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer observer && event.getTarget() instanceof ServerPlayer actor) {
            CinematicServer.track(observer, actor);
        }
    }
}
