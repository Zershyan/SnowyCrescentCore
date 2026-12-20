package io.zershyan.sccore.mixin.sccore.common;

import io.zershyan.sccore.features.hitbox.InteractionRay;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Item.class)
public abstract class MixinItem {
    @Inject(method = "getPlayerPOVHitResult", at = @At("HEAD"), cancellable = true)
    private static void sccore$itemRay(Level level, Player player, ClipContext.Fluid fluid, CallbackInfoReturnable<BlockHitResult> ci) {
        if (level != player.level()) return;
        var hit = InteractionRay.itemHit(player, fluid);
        if (hit != null) ci.setReturnValue(hit);
    }
}
