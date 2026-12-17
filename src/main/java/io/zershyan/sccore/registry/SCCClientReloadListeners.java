package io.zershyan.sccore.registry;

import io.zershyan.sccore.features.animation.AnimationLibrary;
import io.zershyan.sccore.features.animation.client.AnimationClient;
import io.zershyan.sccore.api.animation.events.RegisterAnimationsEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModLoader;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

public final class SCCClientReloadListeners {
    public static void doRegister(IEventBus modBus) {
        modBus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener(new AnimationLibrary((manager, resources) -> {
            var registration = new RegisterAnimationsEvent();
            ModLoader.postEvent(registration);
            AnimationClient.reload(AnimationLibrary.merge(registration.entries(), resources));
        })));
    }
}
