package io.zershyan.sccore.registry;

import io.zershyan.sccore.compat.SCCCompatFactory;
import io.zershyan.sccore.features.animation.AnimationGameTests;
import io.zershyan.sccore.features.cinematics.server.CinematicEditorGameTests;
import io.zershyan.sccore.features.cinematics.server.CinematicGameTests;
import io.zershyan.sccore.features.hitbox.HitboxGameTests;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHooks;

public final class SCCGameTests {
    public static void doRegister(IEventBus modBus, IEventBus gameBus) {
        boolean gameTestServer = GameTestHooks.isGametestServer();
        modBus.addListener((RegisterGameTestsEvent event) -> {
            event.register(CinematicGameTests.class);
            event.register(CinematicEditorGameTests.class);
            if (gameTestServer) {
                event.register(AnimationGameTests.class);
                event.register(HitboxGameTests.class);
                SCCCompatFactory.YSM.registerTests(event);
            }
        });
        if (gameTestServer) {
            gameBus.addListener(AnimationGameTests::registerMovements);
            gameBus.addListener(HitboxGameTests::registerPoses);
        }
    }
}
