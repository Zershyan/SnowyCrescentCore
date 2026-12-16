package io.zershyan.sccore.compat.yes_steve_model.event;

import io.zershyan.sccore.compat.yes_steve_model.client.YsmRig;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

public final class YsmClientHandler {
    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> YsmRig.clear());
    }
}
