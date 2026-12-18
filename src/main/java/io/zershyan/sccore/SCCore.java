package io.zershyan.sccore;

import io.zershyan.sccore.client.SCCoreClient;
import io.zershyan.sccore.compat.SCCCompatFactory;
import io.zershyan.sccore.datagen.DataGeneratorHandler;
import io.zershyan.sccore.example.SCCoreExamples;
import io.zershyan.sccore.handler.common.AnimationMovementHandler;
import io.zershyan.sccore.handler.common.CinematicServerHandler;
import io.zershyan.sccore.handler.common.PlayerBodyHandler;
import io.zershyan.sccore.registry.SCCAttachments;
import io.zershyan.sccore.registry.SCCCommands;
import io.zershyan.sccore.registry.SCCConfigs;
import io.zershyan.sccore.registry.SCCGameTests;
import io.zershyan.sccore.registry.SCCPackets;
import io.zershyan.sccore.registry.SCCRegistries;
import io.zershyan.sccore.registry.SCCReloadListeners;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(SCCore.MODID)
public class SCCore {
    public static final String MODID = "sccore";
    public static final Logger LOGGER = LoggerFactory.getLogger(SCCore.class);
    public static final String NAME = "Snowy Crescent Core";

    public SCCore(IEventBus modEventBus, Dist dist, ModContainer modContainer) {
        IEventBus neoEventBus = NeoForge.EVENT_BUS;

        SCCPackets.doRegister(modEventBus);
        SCCRegistries.doRegister(modEventBus);
        SCCAttachments.doRegister(modEventBus);
        SCCConfigs.doRegister(modContainer, dist);
        PlayerBodyHandler.doRegister(neoEventBus);
        SCCReloadListeners.doRegister(neoEventBus);
        DataGeneratorHandler.doRegister(modEventBus);
        CinematicServerHandler.doRegister(neoEventBus);
        AnimationMovementHandler.doRegister(neoEventBus);
        SCCCommands.doRegister(modEventBus, neoEventBus);
        SCCGameTests.doRegister(modEventBus, neoEventBus);
        SCCCompatFactory.register(neoEventBus, modEventBus);

        if (dist.isClient()) SCCoreClient.doRegister(modEventBus, neoEventBus);
        SCCoreExamples.doRegister(modEventBus, neoEventBus, dist);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
