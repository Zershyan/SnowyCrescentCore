package io.zershyan.sccore.cinematics.client;

import io.zershyan.sccore.SCCore;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = SCCore.MODID, dist = Dist.CLIENT)
public final class SCCoreCinematicClient {
    public SCCoreCinematicClient(IEventBus modBus) {
        CinematicClientHandler.doRegister(modBus, NeoForge.EVENT_BUS);
    }
}
