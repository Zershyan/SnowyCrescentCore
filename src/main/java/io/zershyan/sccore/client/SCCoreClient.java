package io.zershyan.sccore.client;

import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.client.ClientBody;
import io.zershyan.sccore.handler.client.CinematicClientHandler;
import io.zershyan.sccore.handler.client.CinematicMotionHandler;
import io.zershyan.sccore.handler.client.ClientAnimationMovementHandler;
import io.zershyan.sccore.handler.client.FirstPersonHandler;
import io.zershyan.sccore.registry.SCCClientReloadListeners;
import io.zershyan.sccore.registry.SCCEntityLayers;
import io.zershyan.sccore.registry.SCCKeyMappings;
import io.zershyan.sccore.registry.SCCOverlays;
import io.zershyan.sccore.registry.SCCoreShaders;
import net.neoforged.bus.api.IEventBus;

public final class SCCoreClient {
    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        SCCOverlays.doRegister(modBus);
        SCCoreShaders.doRegister(modBus);
        SCCKeyMappings.doRegister(modBus);
        SCCEntityLayers.doRegister(modBus);
        SCCClientReloadListeners.doRegister(modBus);

        PlayerBody.installClient(ClientBody::sample);
        FirstPersonHandler.doRegister(gameBus);
        CinematicMotionHandler.doRegister(gameBus);
        CinematicClientHandler.doRegister(gameBus);
        ClientAnimationMovementHandler.doRegister(gameBus);
    }
}
