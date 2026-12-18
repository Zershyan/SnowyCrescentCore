package io.zershyan.sccore.example.registry.animation;

import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.SCCoreApi;
import io.zershyan.sccore.api.animation.clip.AnimationClip;
import io.zershyan.sccore.api.animation.clip.AnimationClip.CameraChannel;
import io.zershyan.sccore.api.animation.clip.AnimationClip.MovementChannel;
import io.zershyan.sccore.api.animation.events.RegisterAnimationMovementsEvent;
import io.zershyan.sccore.api.animation.events.RegisterAnimationsEvent;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import static io.zershyan.sccore.api.animation.clip.AnimationClip.Channel.*;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Easing.QUAD_IN_OUT;
import static io.zershyan.sccore.api.animation.clip.AnimationClip.Joint.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class ExampleAnimations {
    private static final ResourceLocation LAYER = SCCore.id("example");
    private static final ResourceLocation STRETCH = SCCore.id("stretch");
    private static final ResourceLocation STRIDE = SCCore.id("stride");
    private static final AnimationClip STEP_FORWARD = AnimationClip.builder(60)
            .key(RIGHT_ARM, PITCH, 0, 0).key(RIGHT_ARM, PITCH, 24, -80, QUAD_IN_OUT).key(RIGHT_ARM, PITCH, 60, 0, QUAD_IN_OUT)
            .key(RIGHT_FOREARM, PITCH, 0, 0).key(RIGHT_FOREARM, PITCH, 24, -55).key(RIGHT_FOREARM, PITCH, 60, 0)
            .movement(MovementChannel.Z, 0, 0).movement(MovementChannel.Z, 40, 3, QUAD_IN_OUT)
            .movement(MovementChannel.YAW, 0, 0).movement(MovementChannel.YAW, 60, 45, QUAD_IN_OUT)
            .camera(CameraChannel.X, 0, 0).camera(CameraChannel.X, 30, -3, QUAD_IN_OUT).camera(CameraChannel.X, 60, 0, QUAD_IN_OUT)
            .camera(CameraChannel.Y, 0, 1.6f).camera(CameraChannel.Y, 60, 2.4f)
            .camera(CameraChannel.Z, 0, -4).camera(CameraChannel.Z, 30, -2).camera(CameraChannel.Z, 60, -4)
            .camera(CameraChannel.ROLL, 0, 0).camera(CameraChannel.ROLL, 30, -6).camera(CameraChannel.ROLL, 60, 0)
            .camera(CameraChannel.FOV, 0, 70).camera(CameraChannel.FOV, 30, 50).camera(CameraChannel.FOV, 60, 70)
            .build();

    public static void doRegister(IEventBus gameBus, IEventBus modBus) {
        modBus.addListener(ExampleAnimations::register);
        gameBus.addListener((RegisterAnimationMovementsEvent event) -> {
            event.register(STRIDE, STEP_FORWARD);
            event.registerPose(STRETCH, stretch());
        });
        gameBus.addListener(ExampleAnimations::commands);
    }

    private static void register(RegisterAnimationsEvent event) {
        event.register(STRIDE, STEP_FORWARD);
        event.register(STRETCH, stretch());
    }

    private static AnimationClip stretch() {
        return AnimationClip.builder(40).loopFrom(0)
                .key(CHEST, YAW, 0, 0).key(CHEST, YAW, 20, 25).key(CHEST, YAW, 40, 0)
                .key(RIGHT_FOREARM, PITCH, 0, 0).key(RIGHT_FOREARM, PITCH, 20, -90).key(RIGHT_FOREARM, PITCH, 40, 0)
                .key(RIGHT_HAND, ROLL, 0, 0).key(RIGHT_HAND, ROLL, 20, 35).key(RIGHT_HAND, ROLL, 40, 0)
                .key(LEFT_SHIN, PITCH, 0, 0).key(LEFT_SHIN, PITCH, 20, 70).key(LEFT_SHIN, PITCH, 40, 0)
                .key(LEFT_FOOT, PITCH, 0, 0).key(LEFT_FOOT, PITCH, 20, -25).key(LEFT_FOOT, PITCH, 40, 0)
                .build();
    }

    private static void commands(RegisterCommandsEvent event) {
        var player = argument("player", EntityArgument.player());
        for (String name : new String[]{"stretch", "stride", "waltz_lady", "waltz_gentleman", "am_stand_to_lying", "am_lying_to_right_lying", "stop"}) {
            player.then(literal(name).executes(context -> {
                var animations = SCCoreApi.animations(EntityArgument.getPlayer(context, "player"));
                if (name.equals("stop")) animations.stop(LAYER);
                else if (name.equals(STRIDE.getPath())) animations.play(LAYER, STRIDE, STEP_FORWARD.duration());
                else animations.play(LAYER, SCCore.id(name), 200);
                return 1;
            }));
        }
        event.getDispatcher().register(literal("scc_animation").requires(source -> source.hasPermission(2)).then(player));
    }
}
