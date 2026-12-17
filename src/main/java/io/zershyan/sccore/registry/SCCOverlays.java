package io.zershyan.sccore.registry;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.features.cinematics.client.CinematicVisualRenderer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;

public final class SCCOverlays {
    public static void doRegister(IEventBus modBus) {
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(SCCore.id("cinematic"), CinematicVisualRenderer::render));
    }
}
