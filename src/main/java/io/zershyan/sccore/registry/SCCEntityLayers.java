package io.zershyan.sccore.registry;

import io.zershyan.sccore.handler.client.FirstPersonHandler;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

public final class SCCEntityLayers {
    public static void doRegister(IEventBus modBus) {
        modBus.addListener((EntityRenderersEvent.AddLayers event) -> FirstPersonHandler.rebuildRenderers(event.getContext()));
    }
}
