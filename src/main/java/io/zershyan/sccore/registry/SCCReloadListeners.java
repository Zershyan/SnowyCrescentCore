package io.zershyan.sccore.registry;

import io.zershyan.sccore.features.cinematics.server.CinematicServer;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

public final class SCCReloadListeners {
    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener((AddReloadListenerEvent event) -> {
            event.addListener(CinematicServer.reloadListener());
            event.addListener(AnimationMovementHandler.reloadListener());
        });
    }
}
