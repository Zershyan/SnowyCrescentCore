package io.zershyan.sccore.cinematics.server;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.zershyan.sccore.SCCore;
import io.zershyan.sccore.api.cinematics.CinematicAnchor;
import io.zershyan.sccore.api.cinematics.CinematicApi;
import io.zershyan.sccore.api.cinematics.CinematicApi.Control;
import io.zershyan.sccore.api.cinematics.CinematicApi.ControlResult;
import io.zershyan.sccore.cinematics.CinematicValidation;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.CompoundTagArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class CinematicCommands {
    private CinematicCommands() {
    }

    public static void doRegister(IEventBus gameBus) {
        gameBus.addListener(CinematicCommands::register);
    }

    private static void register(RegisterCommandsEvent event) {
        var play = admin("play").then(Commands.argument("scene", ResourceLocationArgument.id())
                .suggests((context, builder) -> {
                    var server = CinematicServer.get(context.getSource().getServer());
                    return SharedSuggestionProvider.suggestResource(server == null ? Set.of() : server.catalog().ids(), builder);
                }).then(Commands.argument("viewers", EntityArgument.players())
                        .executes(context -> play(context, Map.of()))
                        .then(Commands.literal("bind").then(Commands.argument("roles", CompoundTagArgument.compoundTag())
                                .executes(CinematicCommands::playBound)))
                        .then(Commands.argument("lead", EntityArgument.player())
                                .executes(context -> play(context, Map.of("lead", EntityArgument.getPlayer(context, "lead").getUUID()))))));
        event.getDispatcher().register(Commands.literal(SCCore.MODID).then(Commands.literal("cg")
                .then(play)
                .then(admin("editor").executes(context -> CinematicEditorServer.open(context.getSource(), context.getSource().getPlayerOrException())))
                .then(admin("stop").then(session().executes(CinematicCommands::stop)))
                .then(admin("status").then(session().executes(CinematicCommands::status)))
                .then(admin("pause").then(session().executes(context -> control(context, new CinematicApi.Pause()))))
                .then(admin("resume").then(session().executes(context -> control(context, new CinematicApi.Resume()))))
                .then(admin("rate").then(session().then(Commands.argument("value", DoubleArgumentType.doubleArg(.25, 4))
                        .executes(context -> control(context, new CinematicApi.Rate(DoubleArgumentType.getDouble(context, "value")))))))
                .then(admin("seek").then(session().then(Commands.argument("tick", DoubleArgumentType.doubleArg(0))
                        .executes(context -> control(context, new CinematicApi.Seek(DoubleArgumentType.getDouble(context, "tick")))))))
                .then(Commands.literal("skip").executes(CinematicCommands::skip))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> admin(String name) {
        return Commands.literal(name).requires(source -> source.hasPermission(2));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, UUID> session() {
        return Commands.argument("session", UuidArgument.uuid()).suggests((context, builder) -> {
            var server = CinematicServer.get(context.getSource().getServer());
            return SharedSuggestionProvider.suggest(server == null ? Stream.empty() : server.sessionIds().stream().map(UUID::toString), builder);
        });
    }

    private static int playBound(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var roles = CompoundTagArgument.getCompoundTag(context, "roles");
        if (roles.size() > CinematicValidation.MAX_ROLES) {
            source.sendFailure(text("failed.invalid_request", "roles"));
            return 0;
        }
        Map<String, UUID> bindings = new HashMap<>();
        for (String role : roles.getAllKeys()) {
            try {
                if (!CinematicValidation.validRole(role) || !(roles.get(role) instanceof StringTag value)
                        || value.getAsString().length() != 36) throw new IllegalArgumentException();
                bindings.put(role, UUID.fromString(value.getAsString()));
            } catch (IllegalArgumentException exception) {
                source.sendFailure(text("failed.invalid_request", role));
                return 0;
            }
        }
        return play(context, bindings);
    }

    private static int play(CommandContext<CommandSourceStack> context, Map<String, UUID> bindings) throws CommandSyntaxException {
        var source = context.getSource();
        var viewers = EntityArgument.getPlayers(context, "viewers").stream().map(ServerPlayer::getUUID).collect(Collectors.toUnmodifiableSet());
        var request = new CinematicApi.PlayRequest(ResourceLocationArgument.getId(context, "scene"), viewers, source.getLevel().dimension(),
                new CinematicAnchor(source.getPosition(), source.getRotation().y), bindings);
        return switch (CinematicServer.api(source.getServer()).play(request)) {
            case CinematicApi.Started started -> {
                source.sendSuccess(() -> text("prepared", started.sessionId().toString()), true);
                yield 1;
            }
            case CinematicApi.Rejected rejected -> {
                source.sendFailure(text("failed." + key(rejected.reason()), rejected.detail()));
                yield 0;
            }
        };
    }

    private static int stop(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        var id = UuidArgument.getUuid(context, "session");
        if (!CinematicServer.api(source.getServer()).stop(id)) {
            source.sendFailure(text("not_playing", id.toString()));
            return 0;
        }
        source.sendSuccess(() -> text("stopped", id.toString()), true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        var source = context.getSource();
        UUID id = UuidArgument.getUuid(context, "session");
        var status = CinematicServer.api(source.getServer()).playbackStatus(id).orElse(null);
        if (status == null) {
            source.sendFailure(text("not_playing", id.toString()));
            return 0;
        }
        var phase = text("phase." + (status.paused() ? "paused" : key(status.status().phase())));
        source.sendSuccess(() -> text("status", id.toString(), phase, String.format(Locale.ROOT, "%.2f", status.position()),
                String.format(Locale.ROOT, "%.2f", status.rate()), status.status().viewers()), false);
        return 1;
    }

    private static int control(CommandContext<CommandSourceStack> context, Control control) {
        var source = context.getSource();
        var id = UuidArgument.getUuid(context, "session");
        ControlResult result = CinematicServer.api(source.getServer()).control(id, control);
        if (result == ControlResult.APPLIED) {
            source.sendSuccess(() -> text("control.applied", id.toString()), true);
            return 1;
        }
        source.sendFailure(text("control." + key(result), id.toString()));
        return 0;
    }

    private static int skip(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var source = context.getSource();
        var server = CinematicServer.get(source.getServer());
        if (server != null && server.skip(source.getPlayerOrException())) return 1;
        source.sendFailure(text("skip.unavailable"));
        return 0;
    }

    private static String key(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static Component text(String key, Object... arguments) {
        return Component.translatable("command.sccore.cg." + key, arguments);
    }
}
