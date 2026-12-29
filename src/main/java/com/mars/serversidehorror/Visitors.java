package com.mars.serversidehorror;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;

/** Private TAB transport shared by two independent sources of names. */
final class Visitors extends SessionPart {
    static final SessionKey<Visitors> KEY = new SessionKey<>(Visitors::new);
    private final ServerPlayer owner;
    private final Map<ServerPlayer, Visit> visits = new LinkedHashMap<>();
    private int reactionCooldown;

    private Visitors(ServerPlayer owner) { this.owner = owner; }

    private static final class Visit {
        final EventRun run;
        final Tuning.Join options;
        int ticks, delay;
        final VisitorChat conversation;
        Text.Pool message;

        Visit(EventRun run, Tuning.Join options, int lifetime, VisitorChat conversation, Text.Pool message, int delay) {
            this.run = run;
            this.options = options;
            ticks = lifetime > 0 ? lifetime : options.lifetime().roll(run.random::nextInt);
            boolean speaks = Settings.current().capabilities.visitorMessages() && options.chat();
            this.conversation = speaks ? conversation : null;
            this.message = speaks ? message : null;
            if (this.message == null) return;
            var range = options.messageDelay();
            if (delay > 0) this.delay = delay;
            else if (range.min() >= ticks) this.message = null;
            else this.delay = run.random.nextInt(range.min(), Math.min(range.max() + 1, ticks));
        }
    }

    boolean canVisit(String name) {
        if (name == null || name.length() > 16 || !name.matches("[.]?[A-Za-z0-9_]+")) return false;
        return !owner.getScoreboardName().equalsIgnoreCase(name)
                && owner.level().getServer().getPlayerList().getPlayerByName(name) == null && visitor(name).isEmpty();
    }

    Optional<ServerPlayer> visitor(String name) {
        return visits.keySet().stream().filter(fake -> fake.getScoreboardName().equalsIgnoreCase(name)).findFirst();
    }

    Set<ServerPlayer> entries() { return Collections.unmodifiableSet(visits.keySet()); }

    boolean enter(EventRun run, String name, VisitorChat conversation, Text.Pool message, int delay, int lifetime) {
        var options = run.id.options(Tuning.Join.class);
        if (!canVisit(name)) return run.fail("Use an offline name of up to 16 characters absent from TAB.");
        if (visits.values().stream().filter(v -> v.run.id == run.id).count() >= options.maxVisitors())
            return run.fail("Visitor limit reached.");
        var level = owner.level();
        var server = level.getServer();
        var fake = new ServerPlayer(server, level, Profiles.fakeProfile(server, name), ClientInformation.createDefault());
        fake.connection = owner.connection;
        ClientboundPlayerInfoUpdatePacket info;
        try {
            info = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(fake));
        } finally {
            fake.connection = null;
        }
        if (Settings.current().capabilities.visitorMessages() && options.announceJoin()) owner.sendSystemMessage(Component.literal(name + Text.pick(" joined the game", " присоединился к игре"))
                .withStyle(ChatFormatting.YELLOW));
        owner.connection.send(info);
        visits.put(fake, new Visit(run, options, lifetime, conversation, message, delay));
        return run.start();
    }

    // A genuine join replaces the private entry without a misleading leave message.
    static void realJoin(String name) {
        KEY.each(part -> part.visitor(name).ifPresent(fake -> {
            part.visits.remove(fake).run.cancel("Player joined.");
            part.remove(fake, false);
        }));
    }

    boolean dismiss(ServerPlayer fake) {
        var visit = visits.remove(fake);
        if (visit == null) return false;
        remove(fake, visit.options.announceLeave());
        visit.run.cancel("Visitor dismissed.");
        return true;
    }

    private void remove(ServerPlayer fake, boolean announce) {
        if (Settings.current().capabilities.visitorMessages() && announce) owner.sendSystemMessage(Component.literal(fake.getScoreboardName() + Text.pick(" left the game", " покинул игру"))
                .withStyle(ChatFormatting.YELLOW));
        owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
    }

    // One private reply per viewer, even when several visitors are in their player list.
    static void publicMessage(ServerPlayer sender, int trigger) {
        if (!Settings.current().enabled || !Settings.current().capabilities.visitorMessages()) return;
        KEY.each(part -> {
            if (part.reactionCooldown > 0 || part.owner.level().getServer() != sender.level().getServer()) return;
            for (var visit : part.visits.values()) {
                if (visit.conversation == null || !visit.run.id.options(Tuning.Join.class).chat()) continue;
                visit.conversation.react(trigger);
                part.reactionCooldown = 120;
                break;
            }
        });
    }

    @Override void tick() {
        if (reactionCooldown > 0) reactionCooldown--;
        visits.entrySet().removeIf(entry -> {
            var visit = entry.getValue();
            if (!visit.run.valid() || --visit.ticks <= 0) {
                remove(entry.getKey(), visit.options.announceLeave());
                if (visit.run.live()) visit.run.complete();
                return true;
            }
            return false;
        });
        if (visits.isEmpty()) return;
        // The owner is always listening. Exclude the speaker and all other viewers' private TAB entries.
        boolean group = visits.size() > 1 || owner.level().getServer().getPlayerList().getPlayers().size() > 1;
        visits.forEach((fake, visit) -> {
            String line = null;
            if (visit.conversation != null) line = visit.conversation.tick(group);
            else if (visit.message != null && --visit.delay == 0) {
                var options = visit.message.forAudience(group);
                if (!options.isEmpty()) line = options.get(visit.run.random.nextInt(options.size()));
                visit.message = null;
            }
            if (line != null && Settings.current().capabilities.visitorMessages() && visit.run.id.options(Tuning.Join.class).chat())
                owner.connection.send(new ClientboundDisguisedChatPacket(Component.literal(line),
                        ChatType.bind(ChatType.CHAT, fake)));
        });
    }

    @Override void stop(boolean connected) {
        if (connected) visits.forEach((fake, visit) -> remove(fake, visit.options.announceLeave()));
        visits.clear();
    }
}
