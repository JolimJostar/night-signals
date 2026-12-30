package com.mars.serversidehorror;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;

import static net.minecraft.commands.Commands.literal;

/** Authorize travel through the normal event gate. Exits only recover an existing trip. */
final class BackroomsCommands {
    static LiteralArgumentBuilder<CommandSourceStack> command(EventCommands route) {
        var root = literal("backrooms")
                .executes(c -> route.start(c, EventCatalog.action(EventId.BACKROOMS)))
                .then(literal("boiler").executes(c -> route.start(c, EventCatalog.trip(BackroomsLevel.HOTEL, true))))
                .then(literal("next").executes(c -> route.start(c, EventCatalog.NEXT_LEVEL)))
                .then(literal("room").executes(c -> route.start(c, EventCatalog.NEXT_ROOM)))
                .then(literal("leave").executes(c -> exit(c, route, false)))
                .then(literal("spawn").executes(c -> exit(c, route, true)));
        var selector = literal("level");
        for (var level : BackroomsLevel.values()) {
            var child = literal(level.command).executes(c -> route.start(c, EventCatalog.trip(level, false)));
            root.then(child);
            selector.then(child);
        }
        selector.then(literal("boiler").executes(c -> route.start(c, EventCatalog.trip(BackroomsLevel.HOTEL, true))));
        return root.then(selector);
    }

    private static int exit(CommandContext<CommandSourceStack> c, EventCommands route, boolean spawn)
            throws CommandSyntaxException {
        var viewer = route.player(c);
        String error = spawn ? Backrooms.escape(viewer) : Backrooms.leave(viewer);
        String success = spawn ? "Left the Backrooms for world spawn." : "Returned from the Backrooms.";
        return route.reply(c, viewer, error == null ? success : error, error == null);
    }
}
