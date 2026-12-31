package com.mars.serversidehorror;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventCommands.*;
import static com.mars.serversidehorror.EventId.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Personal commands for the issuer or one selected viewer. Recovery and cancellation remain usable even when new events are disabled. */
public final class ManualCommands {
    private static final String HELP = """
            Night Signals · /horror <event>
            One online player · /horror target <player> <event> [arguments] or /horror target <player> stop
            Watchers: watcher [step|pass|peek|door|random|cancel], passing
            One attempt: starer [name [mode]], copy [mode]
            Hauntings: bedsign (real sign), chest (private lid), reopen (real door), stare [watcher] (nearby mobs)
            TAB: join [name] [seconds] [silent|normal], leave <name>, visitor
            Private sequences · chain <void|dimension|other_you|last_message> [name], chain stop
            Sound & vision: door, knock [door|window], steps, sprint, mimic, mining, sound [splash], jumpscare, lightning, night
            Jumpscare: jumpscare [peripheral|distant] [1|3|4|6|7]. Customize with jumpscare pool.
            Return after an absence · away [shift|shuffle|chest|cave], back (position only)
            Hazards: dungeon, bedrock, attack, archer, mimicdeath (low health, disconnects)
            Backrooms: backrooms [0-5|boiler], next (level), room (same level), leave (return), spawn (emergency exit)
            Controls: explain [event ID], back, stop (personal), stop all (server-wide)""";

    private static final String HELP_RU = """
            Night Signals · /horror <событие>
            Один игрок онлайн · /horror target <игрок> <событие> [аргументы] или /horror target <игрок> stop
            Наблюдатель · watcher [step|pass|peek|door|random|cancel], passing
            Одна попытка · starer [имя [режим]], copy [режим]
            Странности · bedsign (настоящая табличка), chest (крышка сундука), reopen (открыть дверь), stare [watcher] (взгляд мобов)
            Список TAB · join [имя] [секунды] [silent|normal], leave <имя>, visitor
            Личные события · chain <void|dimension|other_you|last_message> [имя], chain stop
            Звуки и эффекты · door, knock [door|window], steps, sprint, mimic, mining, sound [splash], jumpscare, lightning, night
            Скример · jumpscare [peripheral|distant] [1|3|4|6|7]. Выбор набора · jumpscare pool
            Возвращение после перерыва · away [shift|shuffle|chest|cave], back (только позиция)
            Опасности · dungeon, bedrock, attack, archer, mimicdeath (мало здоровья, отключает от сервера)
            Закулисье · backrooms [0-5|boiler], next (дальше), room (другая комната), leave (назад), spawn (аварийный выход)
            Управление · explain [ID события], back, stop (для себя), stop all (для всех)""";

    @FunctionalInterface
    private interface RevealCommand {
        int run(CommandContext<CommandSourceStack> ctx, WatcherReveal.Kind requested) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
    }

    private static <T extends ArgumentBuilder<CommandSourceStack,T>> T withReveals(T node, RevealCommand command) {
        node.executes(ctx -> command.run(ctx, null));
        node.then(literal("random").executes(ctx -> command.run(ctx, null)));
        for (var kind : WatcherReveal.Kind.values()) node.then(literal(kind.command()).executes(ctx -> command.run(ctx, kind)));
        return node;
    }

    static boolean canUse(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            if (server == null) return false;
            var owner = server.getSingleplayerProfile();
            if (!server.isDedicatedServer() && owner != null && owner.id().equals(player.getUUID())) return true;
            if (!server.getPlayerList().isOp(new net.minecraft.server.players.NameAndId(player.getGameProfile()))) return false;
        }
        return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(source);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("horror").requires(ManualCommands::canUse).executes(c -> help(c.getSource()));
        root.then(literal("help").executes(c -> help(c.getSource())));
        root.then(explain());
        root.then(literal("stop").executes(c -> stop(c.getSource(), c.getSource().getPlayer() == null))
                .then(literal("all").executes(c -> stop(c.getSource(), true))));
        personal(root, SELF);
        var target = argument("player", EntityArgument.player());
        personal(target, TARGET);
        target.then(literal("stop").executes(c -> {
            var player = TARGET.player(c);
            PlayerEvents.stop(player);
            return TARGET.reply(c, player, Text.pick("Cleared personal scares.", "Личные события остановлены."), true);
        }));
        root.then(literal("target").then(target));
        dispatcher.register(root);
    }

    private static void personal(ArgumentBuilder<CommandSourceStack, ?> root, EventCommands route) {
        root.then(literal("back").executes(c -> {
            var player = route.player(c);
            var failure = ManualTravel.back(player);
            return route.reply(c, player, failure, failure == null);
        }));
        root.then(literal("leave").then(argument("name", StringArgumentType.word()).executes(c -> {
            var player = route.player(c);
            var visits = Visitors.KEY.find(player);
            if (visits != null && visits.visitor(StringArgumentType.getString(c, "name")).map(visits::dismiss).orElse(false))
                return 1;
            return route.reply(c, player, "No such fake visitor in your TAB list.", false);
        })));
        var away = literal("away").executes(route::away);
        var chain = literal("chain").then(literal("stop").executes(c -> {
            var viewer = route.player(c);
            var tab = Visitors.KEY.find(viewer);
            if (tab != null && tab.stopStory(true)) return 1;
            return route.reply(c, viewer, Text.pick("No active visitor sequence.", "Сейчас нет цепочки событий с гостем."), false);
        }));
        for (var id : ALL) if (id.command != null && (route == SELF || id.personal())) {
            if (id.chain()) chain.then(literal(id.command.substring(6))
                    .executes(c -> route.start(c, EventCatalog.action(id)))
                    .then(argument("name", StringArgumentType.word()).executes(c ->
                            route.start(c, EventCatalog.chain(id, StringArgumentType.getString(c, "name"))))));
            else if (id.requiresAbsence()) away.then(literal(id.command.substring("away ".length()))
                    .executes(c -> route.start(c, EventCatalog.action(id))));
            else root.then(event(id, route));
        }
        root.then(away);
        root.then(chain);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> event(EventId id, EventCommands route) {
        var node = literal(id.command).executes(c -> route.start(c, EventCatalog.action(id)));
        switch (id) {
            case BACKROOMS -> { return BackroomsCommands.command(route); }
            case WATCHER -> withReveals(node, (c, mode) -> watch(c, route, id, null, mode))
                    .then(literal("cancel").executes(c -> {
                        var p = route.player(c);
                        var state = WatcherSession.KEY.find(p);
                        boolean cancelled = state != null && state.cancelRequest(c.getSource().getPlayer());
                        return route.reply(c, p, cancelled ? "Pending watcher request cancelled." :
                                "You have no pending watcher request.", cancelled);
                    }));
            case COPY -> withReveals(node, (c, mode) -> watch(c, route, id, null, mode));
            // The first argument is a name, including "step" or "peek".
            case STARER -> node.then(withReveals(argument("name", StringArgumentType.word()), (c, mode) ->
                    watch(c, route, id, StringArgumentType.getString(c, "name"), mode)));
            case STARE -> node.then(literal("watcher").executes(c -> route.start(c,
                    EventCatalog.testStare(c.getSource()))));
            case KNOCKING -> node.then(literal("door").executes(c -> route.start(c, EventCatalog.knock(Knocking.Source.DOOR))))
                    .then(literal("window").executes(c -> route.start(c, EventCatalog.knock(Knocking.Source.WINDOW))));
            case SPLASH -> node.then(literal("splash").executes(c -> route.start(c, EventCatalog.action(id))));
            case JUMPSCARE -> {
                for (var mode : Jumpscares.Mode.values()) {
                    var branch = mode == Jumpscares.Mode.RANDOM ? node :
                            literal(mode.name().toLowerCase(java.util.Locale.ROOT))
                                    .executes(c -> route.start(c, EventCatalog.scare(0, mode)));
                    for (int number : Jumpscares.ids()) branch.then(literal(Integer.toString(number))
                            .executes(c -> route.start(c, EventCatalog.scare(number, mode))));
                    if (branch != node) node.then(branch);
                }
                if (route == SELF) node.then(literal("pool").then(argument("designs", StringArgumentType.greedyString())
                        .executes(c -> Jumpscares.setPool(route.player(c),
                                StringArgumentType.getString(c, "designs")))));
            }
            case TAB_JOIN -> {
                var duration = argument("seconds", IntegerArgumentType.integer(1, 3600)).executes(c ->
                        route.start(c, EventCatalog.join(
                                StringArgumentType.getString(c, "name"), IntegerArgumentType.getInteger(c, "seconds"))));
                for (var mode : java.util.List.of(VisitorChat.Mode.SILENT, VisitorChat.Mode.NORMAL))
                    duration.then(literal(mode.name().toLowerCase(java.util.Locale.ROOT)).executes(c ->
                            route.start(c, EventCatalog.join(StringArgumentType.getString(c, "name"),
                                    IntegerArgumentType.getInteger(c, "seconds"), mode))));
                node.then(argument("name", StringArgumentType.word()).executes(c ->
                        route.start(c, EventCatalog.join(StringArgumentType.getString(c, "name"), 0)))
                        .then(duration));
            }
            default -> {} // Simple commands come directly from the catalog.
        }
        return node;
    }

    private static int watch(CommandContext<CommandSourceStack> c, EventCommands route, EventId id, String name, WatcherReveal.Kind mode)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        return route.start(c, EventCatalog.watch(id, c.getSource(), name, id.options(WatcherOptions.class).radius(), mode));
    }

    private static int help(CommandSourceStack s) {
        s.sendSystemMessage(Component.literal(Text.pick(HELP, HELP_RU)));
        return 1;
    }

    private static int stop(CommandSourceStack source, boolean all) {
        if (all) {
            PlayerEvents.stopAll();
            NightClock.release(source.getServer().overworld());
            source.sendSystemMessage(Text.component("Cleared all active scares and released long night. World edits remain."));
        } else {
            PlayerEvents.stop(source.getPlayer());
            source.sendSystemMessage(Text.component("Cleared your scares. Use /horror stop all to end a shared long night."));
        }
        return 1;
    }

}
