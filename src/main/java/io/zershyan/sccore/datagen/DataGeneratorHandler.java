package io.zershyan.sccore.datagen;

import io.zershyan.sccore.datagen.provider.SCCCinematicProvider;
import io.zershyan.sccore.datagen.provider.SCCLangProvider;
import io.zershyan.sccore.datagen.provider.SCCPackMetadataProvider;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.data.event.GatherDataEvent;

public final class DataGeneratorHandler {
    private DataGeneratorHandler() {
    }

    public static void doRegister(IEventBus modBus) {
        modBus.addListener(DataGeneratorHandler::gatherData);
    }

    private static void gatherData(GatherDataEvent event) {
        event.createProvider(SCCPackMetadataProvider::new);
        event.createProvider(SCCLangProvider::runEnUs);
        event.createProvider(SCCLangProvider::runZhCn);
        event.createProvider(SCCCinematicProvider::new);
    }
}
