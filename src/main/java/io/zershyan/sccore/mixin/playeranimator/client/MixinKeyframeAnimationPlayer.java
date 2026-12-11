package io.zershyan.sccore.mixin.playeranimator.client;

import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import io.zershyan.sccore.util.mixin.playeranimator.IMixinKeyframeAnimationPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(KeyframeAnimationPlayer.class)
public class MixinKeyframeAnimationPlayer implements IMixinKeyframeAnimationPlayer {
    @Shadow(remap = false)
    private int currentTick;

    @Shadow(remap = false)
    private boolean isLoopStarted;

    @Unique
    @Override
    public void sccore$setCurrentTick(int tick) {
        this.currentTick = tick;
    }

    @Unique
    @Override
    public void sccore$setLoopStarted(boolean started) {
        this.isLoopStarted = started;
    }
}
