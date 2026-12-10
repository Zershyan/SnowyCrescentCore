package io.zershyan.sccore.util.mixin.playeranimator.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;

public interface IMixinPlayerRenderer {
    void sccore$setupRotations(AbstractClientPlayer player, PoseStack poses, float age, float bodyYaw, float partialTick, float scale);

    void sccore$scale(AbstractClientPlayer player, PoseStack poses, float partialTick);
}
