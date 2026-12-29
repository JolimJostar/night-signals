package com.mars.serversidehorror;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.CommandRegistry.withReveals;
import static com.mars.serversidehorror.EventCommands.*;
import static com.mars.serversidehorror.EventId.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Self commands. Recovery and cancellation remain usable even when new events are disabled. */
public final class ManualCommands {
    private static final String HELP = """
            Night Signals · /horror <event>
            Watchers: watcher [step|pass|peek|door|random|cancel]
            One attempt: starer [name [mode]], copy [mode]
            Hauntings: chest (private lid), reopen (real door), stare [watcher] (nearby mobs)
            TAB: join [name] [seconds] [silent|normal], leave <name>, visitor
            Private sequences · chain <void|dimension|reconnect|other_you|last_message> [name], chain stop
            Sound & vision: door, steps, mimic, escalation, mining, sound [splash], jumpscare, lightning, night
            Jumpscare: shuffle or choose jumpscare [1|3|4|6|7]. Customize with jumpscare pool.
            Private visions: sign, head, myhead, check [sign|head|stop]
            Hazards: dungeon, bedrock
            Backrooms: backrooms [0-5|boiler], next (level), room (same level), leave (return), spawn (emergency exit)
            Controls: explain [event ID], back, stop (personal), stop all (server-wide)""";

    private static final String HELP_RU = """
            Night Signals · /horror <событие>
            Наблюдатель · watcher [step|pass|peek|door|random|cancel]
            Одна попытка · starer [имя [режим]], copy [режим]
            Странности · chest (крышка сундука), reopen (открыть дверь), stare [watcher] (взгляд мобов)
            Список TAB · join [имя] [секунды] [silent|normal], leave <имя>, visitor
            Личные события · chain <void|dimension|reconnect|other_you|last_message> [имя], chain stop
            Звуки и эффекты · door, steps, mimic, escalation, mining, sound [splash], jumpscare, lightning, night
            Скример · jumpscare [1|3|4|6|7]. Выбор набора · jumpscare pool
            Личные видения · sign, head, myhead, check [sign|head|stop]
            Опасности · dungeon, bedrock
            Закулисье · backrooms [0-5|boiler], next (дальше), room (другая комната), leave (назад), spawn (аварийный выход)
            Управление · explain [ID события], back, stop (для себя), stop all (для всех)""";

    private static boolean canUse(CommandSourceStack source) {
        if (Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(source)) return true;
        MinecraftServer server = source.getServer();
        ServerPlayer player = source.getPlayer();
        if (player == null || server == null || server.isDedicatedServer()) return false;
        var owner = server.getSingleplayerProfile();
        return owner != null && owner.id().equals(player.getUUID());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("horror").requires(ManualCommands::canUse).executes(c -> help(c.getSource()));
        root.then(literal("help").executes(c -> help(c.getSource())));
        root.then(explain());
        root.then(check());
        root.then(literal("stop").executes(c -> stop(c.getSource(), c.getSource().getPlayer() == null))
                .then(literal("all").executes(c -> stop(c.getSource(), true))));
        root.then(literal("back").executes(c -> {
            var player = c.getSource().getPlayerOrException();
            var failure = ManualTravel.back(player);
            return message(player, failure, failure == null);
        }));
        root.then(literal("leave").then(argument("name", StringArgumentType.word()).executes(c -> {
            var player = c.getSource().getPlayerOrException();
            var visits = Visitors.KEY.find(player);
            if (visits != null && visits.visitor(StringArgumentType.getString(c, "name")).map(visits::dismiss).orElse(false))
                return 1;
            return message(player, "No such fake visitor in your TAB list.", false);
        })));
        var chain = literal("chain").then(literal("stop").executes(c -> {
            var viewer = c.getSource().getPlayerOrException();
            var tab = Visitors.KEY.find(viewer);
            if (tab != null && tab.stopStory(true)) return 1;
            return message(viewer, Text.pick("No active visitor sequence.", "Сейчас нет цепочки событий с гостем."), false);
        }));
        for (var id : ALL) if (id.command != null) {
            if (id.chain()) chain.then(literal(id.command.substring(6))
                    .executes(c -> self(c.getSource().getPlayerOrException(), id))
                    .then(argument("name", StringArgumentType.word()).executes(c ->
                            self(c.getSource().getPlayerOrException(), EventCatalog.chain(id, StringArgumentType.getString(c, "name"))))));
            else root.then(event(id));
        }
        root.then(chain);
        dispatcher.register(root);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> check() {
        var root = literal("check").executes(c -> {
            var player = c.getSource().getPlayerOrException();
            return message(player, DecorationCheck.report(player, EventRuntime.of(player).scans), true);
        });
        root.then(literal("stop").executes(c -> {
            var player = c.getSource().getPlayerOrException();
            int count = Decorations.stopChecks(player);
            return message(player, Text.pick("Checks stopped · ", "Остановлено проверок · ") + count, count > 0);
        }));
        for (var base : java.util.List.of(DecorationCheck.SIGN, DecorationCheck.HEAD)) {
            var node = literal(base.id.key).executes(c ->
                    self(c.getSource().getPlayerOrException(), EventCatalog.check(base, null)));
            for (var test : DecorationCheck.values()) {
                if (test.id != base.id || test.argument.isEmpty()) continue;
                var route = literal(test.argument).executes(c ->
                        self(c.getSource().getPlayerOrException(), EventCatalog.check(test, null)));
                if (test.id == HEAD) route.then(argument("name", StringArgumentType.word()).executes(c ->
                        self(c.getSource().getPlayerOrException(), EventCatalog.check(test, StringArgumentType.getString(c, "name")))));
                node.then(route);
            }
            root.then(node);
        }
        return root;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> event(EventId id) {
        var node = literal(id.command).executes(c -> self(c.getSource().getPlayerOrException(), id));
        switch (id) {
            case BACKROOMS -> { return BackroomsCommands.command(); }
            case WATCHER -> withReveals(node, (c, mode) -> watch(c.getSource(), id, null, mode))
                    .then(literal("cancel").executes(c -> {
                        var p = c.getSource().getPlayerOrException();
                        var state = WatcherSession.KEY.find(p);
                        boolean cancelled = state != null && state.cancelRequest(p);
                        return message(p, cancelled ? "Pending watcher request cancelled." :
                                "You have no pending watcher request.", cancelled);
                    }));
            case COPY -> withReveals(node, (c, mode) -> watch(c.getSource(), id,
                    c.getSource().getPlayerOrException().getScoreboardName(), mode));
            // The first argument is a name, including "step" or "peek".
            case STARER -> node.then(withReveals(argument("name", StringArgumentType.word()), (c, mode) ->
                    watch(c.getSource(), id, StringArgumentType.getString(c, "name"), mode)));
            case STARE -> node.then(literal("watcher").executes(c -> self(c.getSource().getPlayerOrException(),
                    EventCatalog.testStare(c.getSource()))));
            case SPLASH -> node.then(literal("splash").executes(c -> self(c.getSource().getPlayerOrException(), id)));
            case JUMPSCARE -> {
                for (int number : Jumpscares.ids()) node.then(literal(Integer.toString(number)).executes(c ->
                        self(c.getSource().getPlayerOrException(), EventCatalog.scare(number))));
                node.then(literal("pool").then(argument("designs", StringArgumentType.greedyString())
                        .executes(c -> Jumpscares.setPool(c.getSource().getPlayerOrException(),
                                StringArgumentType.getString(c, "designs")))));
            }
            case TAB_JOIN -> {
                var duration = argument("seconds", IntegerArgumentType.integer(1, 3600)).executes(c ->
                        self(c.getSource().getPlayerOrException(), EventCatalog.join(
                                StringArgumentType.getString(c, "name"), IntegerArgumentType.getInteger(c, "seconds"))));
                for (var mode : java.util.List.of(VisitorChat.Mode.SILENT, VisitorChat.Mode.NORMAL))
                    duration.then(literal(mode.name().toLowerCase(java.util.Locale.ROOT)).executes(c ->
                            self(c.getSource().getPlayerOrException(), EventCatalog.join(StringArgumentType.getString(c, "name"),
                                    IntegerArgumentType.getInteger(c, "seconds"), mode))));
                node.then(argument("name", StringArgumentType.word()).executes(c ->
                        self(c.getSource().getPlayerOrException(), EventCatalog.join(StringArgumentType.getString(c, "name"), 0)))
                        .then(duration));
            }
            case HEAD -> node.then(argument("name", StringArgumentType.word()).executes(c ->
                    self(c.getSource().getPlayerOrException(), EventCatalog.head(
                            StringArgumentType.getString(c, "name")))));
            default -> {} // Simple commands come directly from the catalog.
        }
        return node;
    }

    private static int watch(CommandSourceStack source, EventId id, String name, WatcherReveal.Kind mode)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        return self(player, EventCatalog.watch(id, source, name, id.options(WatcherOptions.class).radius(), mode));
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
