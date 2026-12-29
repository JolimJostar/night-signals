package com.mars.serversidehorror;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import static net.minecraft.commands.Commands.literal;

/** Authorize travel through the normal event gate. Exits only recover an existing trip. */
final class BackroomsCommands {
    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = literal("backrooms")
                .executes(c -> route(c.getSource().getPlayerOrException(), BackroomsLevel.LOBBY, false))
                .then(literal("boiler").executes(c -> route(c.getSource().getPlayerOrException(), BackroomsLevel.HOTEL, true)))
                .then(literal("next").executes(c -> dispatch(c.getSource().getPlayerOrException(), EventCatalog.NEXT_LEVEL)))
                .then(literal("room").executes(c -> dispatch(c.getSource().getPlayerOrException(), EventCatalog.NEXT_ROOM)))
                .then(literal("leave").executes(c -> Backrooms.leave(c.getSource().getPlayerOrException())))
                .then(literal("spawn").executes(c -> Backrooms.escape(c.getSource().getPlayerOrException())));
        var selector = literal("level");
        for (var level : BackroomsLevel.values()) {
            var child = literal(level.command).executes(c -> route(c.getSource().getPlayerOrException(), level, false));
            root.then(child);
            selector.then(child);
        }
        selector.then(literal("boiler").executes(c -> route(c.getSource().getPlayerOrException(), BackroomsLevel.HOTEL, true)));
        return root.then(selector);
    }

    private static int dispatch(ServerPlayer player, EventCatalog.Binding travel) {
        return EventCommands.self(player, travel);
    }

    private static int route(ServerPlayer player, BackroomsLevel level, boolean boiler) {
        return dispatch(player, EventCatalog.trip(level, boiler));
    }
}
