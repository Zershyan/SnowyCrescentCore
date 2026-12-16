package io.zershyan.sccore.example.animation;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.AnimationClip;
import io.zershyan.sccore.api.animation.RegisterAnimationsEvent;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import static io.zershyan.sccore.api.animation.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.AnimationClip.Joint.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class ExampleAnimations {
    private static final ResourceLocation LAYER = SCCore.id("example");
    private static final ResourceLocation STRETCH = SCCore.id("stretch");

    public static void doRegister(IEventBus gameBus, IEventBus modBus) {
        modBus.addListener(ExampleAnimations::register);
        gameBus.addListener(ExampleAnimations::commands);
    }

    private static void register(RegisterAnimationsEvent event) {
        event.register(STRETCH, AnimationClip.builder(40).loopFrom(0)
                .key(CHEST, YAW, 0, 0).key(CHEST, YAW, 20, 25).key(CHEST, YAW, 40, 0)
                .key(RIGHT_FOREARM, PITCH, 0, 0).key(RIGHT_FOREARM, PITCH, 20, -90).key(RIGHT_FOREARM, PITCH, 40, 0)
                .key(RIGHT_HAND, ROLL, 0, 0).key(RIGHT_HAND, ROLL, 20, 35).key(RIGHT_HAND, ROLL, 40, 0)
                .key(LEFT_SHIN, PITCH, 0, 0).key(LEFT_SHIN, PITCH, 20, 70).key(LEFT_SHIN, PITCH, 40, 0)
                .key(LEFT_FOOT, PITCH, 0, 0).key(LEFT_FOOT, PITCH, 20, -25).key(LEFT_FOOT, PITCH, 40, 0)
                .build());
    }

    private static void commands(RegisterCommandsEvent event) {
        var player = argument("player", EntityArgument.player());
        for (String name : new String[]{"stretch", "waltz_lady", "waltz_gentleman", "am_stand_to_lying", "am_lying_to_right_lying", "stop"}) {
            player.then(literal(name).executes(context -> {
                var animations = SCCoreApi.animations(EntityArgument.getPlayer(context, "player"));
                if (name.equals("stop")) animations.stop(LAYER);
                else animations.play(LAYER, SCCore.id(name), 200);
                return 1;
            }));
        }
        event.getDispatcher().register(literal("scc_animation").requires(source -> source.hasPermission(2)).then(player));
    }
}
