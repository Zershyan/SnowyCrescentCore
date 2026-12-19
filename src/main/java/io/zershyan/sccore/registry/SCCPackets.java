package io.zershyan.sccore.registry;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.features.hitbox.InteractionRay;
import io.zershyan.sccore.registry.packet.cinematics.CinematicEditorPackets;
import io.zershyan.sccore.registry.packet.cinematics.CinematicPackets;
import io.zershyan.sccore.compat.SCCCompatFactory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforgespi.language.IModInfo;
import org.jetbrains.annotations.NotNull;

public class SCCPackets {
    @NotNull
    private static final String PROTOCOL_VERSION = ModList.get()
            .getModContainerById(SCCore.MODID)
            .map(ModContainer::getModInfo)
            .map(IModInfo::getVersion)
            .map(Object::toString)
            .orElse("unknown");

    private static void payloadRegister(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        CinematicPackets.doRegister(registrar);
        CinematicEditorPackets.doRegister(registrar);
        InteractionRay.doRegister(registrar);
        SCCCompatFactory.registerNetwork(registrar);
    }

    public static void doRegister(IEventBus modEventBus) {
        modEventBus.addListener(SCCPackets::payloadRegister);
    }
}
