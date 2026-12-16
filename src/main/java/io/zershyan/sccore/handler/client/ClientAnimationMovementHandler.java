package io.zershyan.sccore.handler.client;

import io.zershyan.sccore.registry.SCCAttachments;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

public final class ClientAnimationMovementHandler {
    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener(ClientAnimationMovementHandler::applyMovement);
    }

    private static void applyMovement(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || player != Minecraft.getInstance().player) return;
        var frame = player.getExistingDataOrNull(SCCAttachments.MOVEMENT);
        if (frame == null || !player.isAlive() || CinematicClientHandler.locked()) return;
        frame.apply(player);
        if (player.getX() != player.xo || player.getZ() != player.zo) player.calculateEntityAnimation(false);
    }
}
