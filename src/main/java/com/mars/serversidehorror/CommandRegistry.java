package com.mars.serversidehorror;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Collection;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventCommands.targets;
import static com.mars.serversidehorror.EventId.*;
import static com.mojang.brigadier.arguments.IntegerArgumentType.getInteger;
import static com.mojang.brigadier.arguments.StringArgumentType.getString;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Compatibility adapters for the original operator commands. Preserve the old argument order. */
public final class CommandRegistry {
    private static Collection<ServerPlayer> audience(CommandSourceStack source) {
        return source.getPlayer() == null ? source.getServer().getPlayerList().getPlayers() : List.of(source.getPlayer());
    }

    @FunctionalInterface
    interface RevealCommand {
        int run(CommandContext<CommandSourceStack> ctx, WatcherReveal.Kind requested) throws CommandSyntaxException;
    }

    static <T extends ArgumentBuilder<CommandSourceStack,T>> T withReveals(T node, RevealCommand command) {
        node.executes(ctx -> command.run(ctx, null));
        node.then(literal("random").executes(ctx -> command.run(ctx, null)));
        for (var kind : WatcherReveal.Kind.values()) node.then(literal(kind.command()).executes(ctx -> command.run(ctx, kind)));
        return node;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> operator(String name) {
        return literal(name).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
    }

    private static int selected(CommandContext<CommandSourceStack> c, EventCatalog.Binding binding)
            throws CommandSyntaxException {
        return targets(c.getSource(), EntityArgument.getPlayers(c, "targets"), binding);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> simple(EventId id) {
        return operator(id.operator).then(argument("targets", EntityArgument.players())
                .executes(c -> selected(c, EventCatalog.action(id))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> radial(EventId id) {
        return operator(id.operator).then(argument("targets", EntityArgument.players())
                .then(argument("radius", IntegerArgumentType.integer(0)).executes(c ->
                        selected(c, EventCatalog.radial(id, getInteger(c, "radius"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> ranged(EventId id, boolean minFirst) {
        var range = argument(minFirst ? "minRadius" : "maxRadius", IntegerArgumentType.integer(0))
                .then(argument(minFirst ? "maxRadius" : "minRadius", IntegerArgumentType.integer(0))
                        .executes(c -> {
                            int min = getInteger(c, "minRadius"), max = getInteger(c, "maxRadius");
                            String name = id == HEAD ? getString(c, "name") : null;
                            return selected(c, EventCatalog.ranged(id, min, max, name));
                        }));
        var selector = argument("targets", EntityArgument.players());
        if (id == HEAD) selector.then(argument("name", StringArgumentType.word()).then(range));
        else selector.then(range);
        return operator(id.operator).then(selector);
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(simple(LIGHTNING));
        dispatcher.register(simple(JUMPSCARE));
        dispatcher.register(simple(MINING));
        dispatcher.register(simple(STEPS));
        dispatcher.register(simple(TRAP));
        dispatcher.register(radial(FIRE));
        dispatcher.register(radial(LEGACY_SOUND));
        dispatcher.register(ranged(BREAK_TORCHES, true));
        dispatcher.register(ranged(REPLACE_TORCHES, true));
        dispatcher.register(ranged(LEAVES, false));
        dispatcher.register(ranged(SIGN, false));
        dispatcher.register(ranged(HEAD, false));

        dispatcher.register(operator(LONG_NIGHT.operator).executes(c -> {
            if (!NightClock.freeze(c.getSource().getServer().overworld(), EventCause.OPERATOR)) {
                c.getSource().sendFailure(Text.component("Long night is unavailable."));
                return 0;
            }
            c.getSource().sendSystemMessage(Text.component("Set Long Night"));
            return 1;
        }));

        var hide = withReveals(argument("hideNametag", BoolArgumentType.bool()), (c, mode) -> {
            var id = BoolArgumentType.getBool(c, "hideNametag") ? WATCHER : STARER;
            return selected(c, EventCatalog.watch(id, c.getSource(), getString(c, "fakesName"),
                    getInteger(c, "radius"), mode));
        });
        dispatcher.register(operator(WATCHER.operator)
                .executes(c -> targets(c.getSource(), c.getSource().getServer().getPlayerList().getPlayers(),
                        EventCatalog.watch(WATCHER, c.getSource(), null, WATCHER.options(WatcherOptions.class).radius(), null)))
                .then(argument("targets", EntityArgument.players()).then(argument("fakesName", StringArgumentType.word())
                        .then(argument("radius", IntegerArgumentType.integer(0)).then(hide)))));
        dispatcher.register(operator(TAB_JOIN.operator).then(argument("fakesName", StringArgumentType.word()).executes(c ->
                targets(c.getSource(), audience(c.getSource()), EventCatalog.join(getString(c, "fakesName"), 0)))));

        dispatcher.register(operator("listFakeJoiner").executes(c -> list(c.getSource())));
        dispatcher.register(operator("removeFakeJoiner").then(argument("fakesUUID", StringArgumentType.word())
                .executes(c -> remove(c.getSource(), getString(c, "fakesUUID")))));
        dispatcher.register(operator("resetMessages").executes(c -> {
            PlayerMemory.clearMessages(c.getSource().getServer());
            c.getSource().getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE)
                    .setPlayerMessages(List.of());
            c.getSource().sendSystemMessage(Text.component("Cleared saved messages."));
            return 1;
        }));
    }

    private static int list(CommandSourceStack source) {
        int count = 0;
        for (var viewer : audience(source)) {
            var visitors = Visitors.KEY.find(viewer);
            if (visitors == null) continue;
            for (var fake : visitors.entries()) {
                var entry = Component.literal(++count + ". " + viewer.getScoreboardName() + " · "
                        + fake.getScoreboardName() + " · " + fake.getStringUUID() + " ")
                        .append(Text.component("[REMOVE]").withStyle(ChatFormatting.RED).withStyle(style -> style
                                .withClickEvent(new ClickEvent.RunCommand("/removeFakeJoiner " + fake.getStringUUID()))
                                .withHoverEvent(new HoverEvent.ShowText(Text.component("Make this fake player leave")))));
                source.sendSystemMessage(entry);
            }
        }
        source.sendSystemMessage(Component.literal(Text.pick(count + " fake players found", "Найдено гостей: " + count)));
        return 1;
    }

    private static int remove(CommandSourceStack source, String id) {
        for (var viewer : audience(source)) {
            var visitors = Visitors.KEY.find(viewer);
            if (visitors == null) continue;
            for (var fake : visitors.entries()) if (fake.getStringUUID().equals(id)) {
                visitors.dismiss(fake);
                source.sendSystemMessage(Text.component(Text.pick("Removed fake joiner ", "Удалён гость ") + id));
                return 1;
            }
        }
        source.sendFailure(Text.component(Text.pick("No visitor with UUID ", "Нет гостя с UUID ") + id));
        return 0;
    }
}
