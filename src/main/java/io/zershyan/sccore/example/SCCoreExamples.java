package io.zershyan.sccore.example;

import io.zershyan.sccore.example.handler.client.ClientExampleMessageQueueHandler;
import io.zershyan.sccore.example.handler.client.ExampleAttachmentHandler;
import io.zershyan.sccore.example.handler.common.ExampleMessageQueueHandler;
import io.zershyan.sccore.example.patchouli.ExamplePatchouli;
import io.zershyan.sccore.example.registry.animation.ExampleAnimations;
import io.zershyan.sccore.example.registry.message_queue.ExampleMessageQueues;
import io.zershyan.sccore.registry.config.StartupConfig;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;

public final class SCCoreExamples {
    public static void doRegister(IEventBus modBus, IEventBus gameBus, Dist dist) {
        if (FMLEnvironment.production || !StartupConfig.enableExample.get()) return;
        ExamplePatchouli.doRegister(modBus);
        ExampleMessageQueues.doRegister(modBus);
        ExampleAnimations.doRegister(gameBus, modBus);
        ExampleMessageQueueHandler.doRegister(gameBus);
        if (dist.isClient()) {
            ExampleAttachmentHandler.doRegister(gameBus);
            ClientExampleMessageQueueHandler.doRegister(gameBus);
        }
    }
}
