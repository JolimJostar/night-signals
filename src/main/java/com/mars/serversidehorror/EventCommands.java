package com.mars.serversidehorror;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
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

    // An explicit test picks one eligible effect, without simulating a disconnect or consuming login history.
    int away(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var viewer = player(context);
        var runtime = EventRuntime.of(viewer);
        var choices = new java.util.ArrayList<EventId>();
        for (var id : EventId.ALL)
            if (id.requiresAbsence() && runtime.blocked(id, MANUAL) == null) choices.add(id);
        while (!choices.isEmpty()) {
            var id = choices.remove(runtime.random().nextInt(choices.size()));
            var run = runtime.request(EventCatalog.action(id), MANUAL);
            if (run.accepted()) return awayReply(context, viewer, run);
        }
        return reply(context, viewer, "No suitable conditions.", false);
    }

    private int awayReply(CommandContext<CommandSourceStack> context, ServerPlayer viewer, EventRun run) {
        if (!run.accepted()) return reply(context, viewer, run.message(), false);
        if (run.queued()) {
            // Follow only this attempt. A delayed failure must go to the issuer, even for a target.
            var runtime = EventRuntime.of(viewer);
            long sequence = run.sequence;
            Runnable[] unsubscribe = new Runnable[1];
            unsubscribe[0] = runtime.observe(outcome -> {
                if (outcome.sequence() != sequence || outcome.phase() == EventOutcome.Phase.STARTED) return;
                unsubscribe[0].run();
                if (outcome.phase() == EventOutcome.Phase.COMPLETED) {
                    if (run.id.travels()) reply(context, viewer, "Use /horror back before leaving the world to return.", true);
                } else if (outcome.reason() != null && !viewer.hasDisconnected()) {
                    reply(context, viewer, outcome.reason(), false);
                }
            });
        }
        return reply(context, viewer, Text.pick("Testing ", "Проверка · ") + "/horror " + run.id.command, true);
    }

    int start(CommandContext<CommandSourceStack> context, EventCatalog.Binding binding) throws CommandSyntaxException {
        var viewer = player(context);
        var run = EventRuntime.of(viewer).request(binding, MANUAL);
        if (binding.id.requiresAbsence()) return awayReply(context, viewer, run);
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
