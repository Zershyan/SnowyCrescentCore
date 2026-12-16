package io.zershyan.sccore.example.patchouli;

import io.zershyan.sccore.example.patchouli.datagen.SCCPatchouliDataGen;
import net.neoforged.bus.api.IEventBus;

public final class ExamplePatchouli {
    public static void doRegister(IEventBus modBus) {
        modBus.addListener(SCCPatchouliDataGen::gatherData);
    }
}
