package io.zershyan.sccore.mixin.sccore.common;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.zershyan.sccore.util.mixin.sccore.common.IMixinServerInteractionHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

// handleInteract 每包创建独立的 Handler；在原版结算处读取结果，保留事件、进度与挥手。
@Mixin(targets = "net.minecraft.server.network.ServerGamePacketListenerImpl$1")
public abstract class MixinServerInteractionHandler implements IMixinServerInteractionHandler {
    @Unique
    private boolean sccore$consumed;

    @ModifyExpressionValue(method = "performInteraction", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/InteractionResult;consumesAction()Z"))
    private boolean sccore$captureResult(boolean consumed) {
        sccore$consumed = consumed;
        return consumed;
    }

    @Override
    public boolean sccore$consumedAction() {
        return sccore$consumed;
    }
}
