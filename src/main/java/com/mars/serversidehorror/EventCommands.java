package com.mars.serversidehorror;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Collection;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventCause.*;
import static net.minecraft.commands.Commands.literal;

/** Only command adapters know about issuers. Never send operator feedback to a target. */
enum EventCommands {
    SELF, TARGET;

    ServerPlayer player(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return this == SELF ? context.getSource().getPlayerOrException() : EntityArgument.getPlayer(context, "player");
    }

    int start(CommandContext<CommandSourceStack> context, EventCatalog.Binding binding) throws CommandSyntaxException {
        var viewer = player(context);
        var run = EventRuntime.of(viewer).request(binding, MANUAL);
        if (this == SELF) return message(viewer, run.message(), run.accepted());
        // Watchers report placement and retries directly to the issuing source.
        if (!run.accepted() || binding.id.family != EventId.Family.WATCHERS) {
            String details = run.accepted() ? Text.pick("Accepted ", "Запрос принят · ") + binding.id.key
                    : run.message();
            return reply(context, viewer, details, run.accepted());
        }
        return 1;
    }

    int reply(CommandContext<CommandSourceStack> context, ServerPlayer viewer, String text, boolean success) {
        if (this == SELF) return message(viewer, text, success);
        if (text != null) {
            var line = Component.literal("[" + viewer.getScoreboardName() + "] " + Text.tr(text));
            if (success) context.getSource().sendSystemMessage(line);
            else context.getSource().sendFailure(line);
        }
        return success ? 1 : 0;
    }

    static int message(ServerPlayer player, String text, boolean success) {
        if (text != null && !text.isEmpty())
            player.sendSystemMessage(Text.component(text).withStyle(success ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
        return success ? 1 : 0;
    }

    static int targets(CommandSourceStack source, Collection<ServerPlayer> players, EventCatalog.Binding binding) {
        var id = binding.id;
        int accepted = 0;
        for (var player : players) {
            var run = EventRuntime.of(player).request(binding, OPERATOR);
            if (run.accepted()) accepted++;
            else source.sendFailure(Component.literal("[" + player.getScoreboardName() + "] " + Text.tr(run.message())));
        }
        if (accepted > 0 && id.family != EventId.Family.WATCHERS)
            source.sendSystemMessage(Component.literal(Text.pick("Accepted " + id.key + " for " + accepted + " viewer(s).",
                    "Запрос на " + id.key + " принят. Игроков: " + accepted + ".")));
        return accepted;
    }

    static LiteralArgumentBuilder<CommandSourceStack> explain() {
        var node = literal("explain").executes(c -> {
            var s = Settings.current();
            c.getSource().sendSystemMessage(Component.literal("Night Signals · " + Text.tr(ConfigFile.status())
                    + Text.pick(" · enabled=", " · мод=") + flag(s.enabled) + Text.pick(" natural=", " автоматически=") + flag(s.natural)
                    + Text.pick(" manual=", " вручную=") + flag(s.manual) + Text.pick(" · /horror explain <event ID>", " · /horror explain <ID события>")));
            return 1;
        });
        for (var id : EventId.ALL) node.then(literal(id.key).executes(c -> {
            var source = c.getSource();
            var player = source.getPlayer();
            var state = player == null ? null : PlayerEvents.find(player);
            var rule = id.rule();
            StringBuilder text = new StringBuilder(id.key).append(" · ").append(Text.tr(id.trigger.name())).append(" · ").append(Text.tr(id.scope.name()));
            if (id.oneIn > 0) text.append(Text.pick(" · oneIn=", " · шанс 1 из ")).append(rule.oneIn());
            if (id.automatic()) text.append(Text.pick("\nNatural · ", "\nАвтоматически · ")).append(reason(source, id, NATURAL));
            if (id.command != null) text.append("\n/horror ").append(id.command).append(" · ")
                    .append(reason(source, id, MANUAL));
            if (id.operator != null) text.append("\n/").append(id.operator).append(" · ")
                    .append(reason(source, id, OPERATOR));
            if (state != null) {
                int place = state.runtime.graceQueue.position(id);
                if (place > 0) text.append(Text.pick("\nPersonal queue position · ", "\nМесто в личной очереди · ")).append(place);
                if (state.runtime.has(id)) text.append(state.runtime.queued(id) ? Text.pick("\nQueued", "\nВ очереди") : Text.pick("\nActive", "\nАктивно"));
                var last = state.runtime.lastFailure(id);
                if (last != null) text.append(Text.pick("\nLast failure · ", "\nПоследний отказ · ")).append(Text.tr(last));
            }
            source.sendSystemMessage(Component.literal(text.toString()));
            return 1;
        }));
        return node;
    }

    private static String flag(boolean value) {
        return Text.pick(Boolean.toString(value), value ? "да" : "нет");
    }

    private static String reason(CommandSourceStack source, EventId id, EventCause cause) {
        String blocked = source.getPlayer() != null && id.personal() ? EventPolicy.blocked(source.getPlayer(), id, cause)
                : EventPolicy.blocked(id, cause, id == EventId.LONG_NIGHT ? source.getServer().overworld() : source.getLevel());
        return Text.tr(blocked == null ? "Allowed by policy" : blocked);
    }
}
