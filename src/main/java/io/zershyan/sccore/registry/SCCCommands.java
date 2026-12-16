package io.zershyan.sccore.registry;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.registry.command.CinematicCommands;
import net.minecraft.commands.synchronization.ArgumentTypeInfo;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

public class SCCCommands {
    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        Arguments.doRegister(modBus);
        gameBus.addListener(CinematicCommands::doRegister);
    }

    public static class Arguments {
        public static final DeferredRegister<ArgumentTypeInfo<?, ?>> REGISTRY = DeferredRegister.create(
                Registries.COMMAND_ARGUMENT_TYPE, SCCore.MODID
        );

        public static void doRegister(IEventBus eventBus) {
            REGISTRY.register(eventBus);
        }
    }
}
