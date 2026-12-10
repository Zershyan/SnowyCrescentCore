package io.zershyan.sccore.api;

import io.zershyan.sccore.api.cinematics.CinematicApi;
import io.zershyan.sccore.cinematics.server.CinematicServer;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

public class SCCoreApi {
    public static CinematicApi cinematics(MinecraftServer server) {
        return CinematicServer.api(server);
    }

    public static float tryGetPartialTick(Level level) {
        if (level.isClientSide()) {
            return clientGetPartialTick();
        } else return 0;
    }

    @OnlyIn(Dist.CLIENT)
    public static float clientGetPartialTick() {
        return Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
    }
}
