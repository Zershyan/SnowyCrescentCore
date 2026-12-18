package io.zershyan.sccore.registry;

import io.zershyan.sccore.features.cinematics.client.CinematicCompositor;
import net.neoforged.bus.api.IEventBus;

public final class SCCoreShaders {
    public static void doRegister(IEventBus modBus) {
        modBus.addListener(CinematicCompositor::registerShaders);
    }
}
