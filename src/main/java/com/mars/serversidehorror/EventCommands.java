package com.mars.serversidehorror;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.Collection;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventCause.*;
import static net.minecraft.commands.Commands.literal;

/** Only command adapters know about issuers. Never send operator feedback to a target. */
final class EventCommands {
    static int self(ServerPlayer player, EventId id) { return self(player, EventCatalog.action(id)); }

    static int self(ServerPlayer player, EventCatalog.Binding binding) {
        var run = EventRuntime.of(player).request(binding, MANUAL);
        return message(player, run.message(), run.accepted());
    }

    static int message(ServerPlayer player, String text, boolean success) {
        if (text != null && !text.isEmpty())
            player.sendSystemMessage(Component.literal(text).withStyle(success ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
        return success ? 1 : 0;
    }

    static int targets(CommandSourceStack source, Collection<ServerPlayer> players, EventCatalog.Binding binding) {
        var id = binding.id;
        int accepted = 0;
        for (var player : players) {
            var run = EventRuntime.of(player).request(binding, OPERATOR);
            if (run.accepted()) accepted++;
            else source.sendFailure(Component.literal("[" + player.getScoreboardName() + "] " + run.message()));
        }
        if (accepted > 0 && id.family != EventId.Family.WATCHERS)
            source.sendSystemMessage(Component.literal("Accepted " + id.key + " for " + accepted + " viewer(s)."));
        return accepted;
    }

    static LiteralArgumentBuilder<CommandSourceStack> explain() {
        var node = literal("explain").executes(c -> {
            var s = Settings.current();
            c.getSource().sendSystemMessage(Component.literal("Night Signals · " + ConfigFile.status()
                    + " · enabled=" + s.enabled + " natural=" + s.natural + " manual=" + s.manual
                    + " · /horror explain <event ID>"));
            return 1;
        });
        for (var id : EventId.ALL) node.then(literal(id.key).executes(c -> {
            var source = c.getSource();
            var player = source.getPlayer();
            var state = player == null ? null : PlayerEvents.find(player);
            var rule = id.rule();
            StringBuilder text = new StringBuilder(id.key).append(" · ").append(id.trigger).append(" · ").append(id.scope);
            if (id.oneIn > 0) text.append(" · oneIn=").append(rule.oneIn());
            if (id.automatic()) text.append("\nNatural · ").append(reason(source, id, NATURAL));
            if (id.command != null) text.append("\n/horror ").append(id.command).append(" · ")
                    .append(reason(source, id, MANUAL));
            if (id.operator != null) text.append("\n/").append(id.operator).append(" · ")
                    .append(reason(source, id, OPERATOR));
            if (id.follows()) text.append("\nFollow-up · ").append(reason(source, id, FOLLOW_UP));
            if (state != null) {
                if (state.runtime.has(id)) text.append(state.runtime.queued(id) ? "\nQueued" : "\nActive");
                var last = state.runtime.lastFailure(id);
                if (last != null) text.append("\nLast failure · ").append(last);
            }
            source.sendSystemMessage(Component.literal(text.toString()));
            return 1;
        }));
        return node;
    }

    private static String reason(CommandSourceStack source, EventId id, EventCause cause) {
        String blocked = source.getPlayer() != null && id.personal() ? EventPolicy.blocked(source.getPlayer(), id, cause)
                : EventPolicy.blocked(id, cause, id == EventId.LONG_NIGHT ? source.getServer().overworld() : source.getLevel());
        return blocked == null ? "Allowed by policy" : blocked;
    }
}
