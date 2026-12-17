package io.zershyan.sccore.api.cinematics.npc;

import net.minecraft.world.entity.Mob;

/** 服务端 NPC 动作扩展；实现只应管理自身拥有的状态。 */
@FunctionalInterface
public interface CinematicNpcAction {
    Playback start(Mob actor);

    interface Playback {
        /** 在进入动作、自然推进及定位时采样，暂停时速率为 0。 */
        void sample(double position, double rate);

        void stop();
    }
}
