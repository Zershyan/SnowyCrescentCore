package io.zershyan.sccore.mixin.playeranimator.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.zershyan.sccore.util.mixin.playeranimator.client.IMixinPlayerRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(PlayerRenderer.class)
public abstract class MixinPlayerRenderer implements IMixinPlayerRenderer {
    @Shadow
    protected abstract void setupRotations(AbstractClientPlayer player, PoseStack poses, float age, float bodyYaw, float partialTick, float scale);

    @Shadow
    protected abstract void scale(AbstractClientPlayer player, PoseStack poses, float partialTick);

    @Override
    public void sccore$setupRotations(AbstractClientPlayer player, PoseStack poses, float age, float bodyYaw, float partialTick, float scale) {
        setupRotations(player, poses, age, bodyYaw, partialTick, scale);
    }

    @Override
    public void sccore$scale(AbstractClientPlayer player, PoseStack poses, float partialTick) {
        scale(player, poses, partialTick);
    }
}
