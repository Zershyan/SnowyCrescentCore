package io.zershyan.sccore.handler.common;

import io.zershyan.sccore.features.hitbox.MeleeInput;
import io.zershyan.sccore.features.hitbox.PlayerBody;
import io.zershyan.sccore.features.hitbox.PlayerContacts;
import io.zershyan.sccore.registry.SCCAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

public final class PlayerBodyHandler {
    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener((AttackEntityEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer attacker && event.getTarget() instanceof Player target
                    && PlayerBody.active(target) && !PlayerContacts.canAttack(attacker, target)) event.setCanceled(true);
        });
        gameBus.addListener((PlayerTickEvent.Post event) -> {
            if (event.getEntity() instanceof ServerPlayer player) MeleeInput.expire(player);
        });
        gameBus.addListener((EntityLeaveLevelEvent event) -> {
            if (event.getEntity() instanceof Player player) player.removeData(SCCAttachments.BODY);
        });
        gameBus.addListener((EntityTeleportEvent event) -> {
            if (event.getEntity() instanceof Player player) PlayerBody.onTeleport(player);
        });
    }
}
