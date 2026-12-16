package io.zershyan.sccore;


import io.zershyan.sccore.animation.AnimationGameTests;
import io.zershyan.sccore.cinematics.server.CinematicCommands;
import io.zershyan.sccore.cinematics.server.CinematicGameTests;
import io.zershyan.sccore.cinematics.server.CinematicServer;
import io.zershyan.sccore.compat.SCCCompatFactory;
import io.zershyan.sccore.datagen.DataGeneratorHandler;
import io.zershyan.sccore.example.animation.ExampleAnimations;
import io.zershyan.sccore.example.animation.ExampleAttachmentHandler;
import io.zershyan.sccore.example.message_queue.ExampleMessageQueues;
import io.zershyan.sccore.example.patchouli.ExamplePatchouli;
import io.zershyan.sccore.registry.AnimationAttachments;
import io.zershyan.sccore.registry.SCCCommands;
import io.zershyan.sccore.registry.SCCConfigs;
import io.zershyan.sccore.registry.SCCPackets;
import io.zershyan.sccore.registry.SCCRegistries;
import io.zershyan.sccore.registry.config.StartupConfig;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(SCCore.MODID)
public class SCCore {
    public static final Logger LOGGER = LoggerFactory.getLogger(SCCore.class);
    public static final String MODID = "sccore";
    public static final String NAME = "Snowy Crescent Core";

    public SCCore(IEventBus modEventBus, Dist dist, ModContainer modContainer) {
        IEventBus neoEventBus = NeoForge.EVENT_BUS;

        SCCPackets.doRegister(modEventBus);
        SCCConfigs.doRegister(modContainer);
        SCCCommands.doRegister(modEventBus);
        SCCRegistries.doRegister(modEventBus);
        CinematicServer.doRegister(neoEventBus);
        CinematicCommands.doRegister(neoEventBus);
        CinematicGameTests.doRegister(modEventBus);
        DataGeneratorHandler.doRegister(modEventBus);
        AnimationGameTests.doRegister(modEventBus, neoEventBus);
        AnimationAttachments.doRegister(modEventBus, neoEventBus);
        SCCCompatFactory.register(neoEventBus, modEventBus);

        boolean needExample = !FMLEnvironment.production && StartupConfig.enableExample.get();
        if (needExample) {
            ExamplePatchouli.doRegister(neoEventBus, modEventBus);
            ExampleAnimations.doRegister(neoEventBus, modEventBus);
            ExampleMessageQueues.doRegister(neoEventBus, modEventBus);
            if (dist.isClient()) {
                ExampleAttachmentHandler.doRegister(neoEventBus);
                ExampleMessageQueues.doRegisterClient(neoEventBus);
            }
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
