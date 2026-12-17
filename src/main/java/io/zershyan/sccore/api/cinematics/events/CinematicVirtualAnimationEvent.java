package io.zershyan.sccore.api.cinematics.events;

import io.zershyan.sccore.api.cinematics.scene.CinematicScene;
import net.minecraft.client.player.AbstractClientPlayer;
import net.neoforged.bus.api.Event;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/** 仅在客户端发布；替身不在世界实体表中，监听器通过清理回调释放动画层。 */
public final class CinematicVirtualAnimationEvent extends Event {
    private final AbstractClientPlayer actor;
    private final CinematicScene.Clip clip;
    private final DoubleUnaryOperator time;
    private final List<Runnable> cleanup = new ArrayList<>();

    public CinematicVirtualAnimationEvent(AbstractClientPlayer actor, CinematicScene.Clip clip, DoubleUnaryOperator time) {
        this.actor = actor;
        this.clip = clip;
        this.time = time;
    }

    public AbstractClientPlayer actor() { return actor; }
    public CinematicScene.Clip clip() { return clip; }
    public DoubleUnaryOperator time() { return time; }

    public void onClose(Runnable action) {
        cleanup.add(action);
    }

    public List<Runnable> cleanup() {
        return List.copyOf(cleanup);
    }
}
