package io.zershyan.sccore.compat.yes_steve_model;

import io.zershyan.sccore.compat.ICompatUtils;
import io.zershyan.sccore.compat.yes_steve_model.client.YsmRig;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;

public final class YsmCompat implements ICompatUtils {
    public static final String MOD_ID = "yes_steve_model";
    public static final String VERSION = "3.0-dev-neoforge+mc1.21.1";

    @Override
    public boolean isModLoaded() {
        return ModList.get().getModContainerById(MOD_ID)
                .filter(mod -> VERSION.equals(mod.getModInfo().getVersion().toString())).isPresent();
    }

    @Override
    public void addClientListener(IEventBus gameBus, IEventBus modBus) {
        YsmRig.doRegister(gameBus);
    }
}
