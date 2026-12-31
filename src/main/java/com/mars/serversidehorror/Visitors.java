package com.mars.serversidehorror;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;

/** Private TAB transport. A regular visit can also own one shared visual body. */
final class Visitors extends SessionPart {
    static final SessionKey<Visitors> KEY = new SessionKey<>(Visitors::new);
    private final ServerPlayer owner;
    private final Map<ServerPlayer, Visit> visits = new LinkedHashMap<>();
    private int reactionCooldown;
    private Story story;

    interface Glimpse { boolean expired(); }

    // The name remains reserved after TAB removal until the final message.
    abstract static class Story {
        final Visitors tab;
        final EventRun run;
        final ServerPlayer fake;
        boolean listed;
        Glimpse glimpse;

        Story(Visitors tab, EventRun run, String name) {
            this.tab = tab;
            this.run = run;
            fake = tab.profile(name);
        }

        void join() {
            tab.show(fake, true);
            listed = true;
        }

        void removeGlimpse() {
            if (glimpse == null) return;
            run.player.connection.send(new ClientboundRemoveEntitiesPacket(fake.getId()));
            glimpse = null;
        }

        void leave(boolean announce) {
            removeGlimpse();
            if (listed) tab.remove(fake, announce);
            listed = false;
        }

        void chat(String line) { tab.say(fake, line); }
        abstract boolean tickAndCheckEnd();
    }

    boolean playing() { return story != null; }

    boolean play(Story next) {
        story = next;
        story.join();
        return story.run.start();
    }

    boolean stopStory(boolean announce) {
        if (story == null) return false;
        story.leave(announce);
        story.run.cancel("Visitor dismissed.");
        story = null;
        return true;
    }

    boolean group() {
        return visits.size() + (story != null && story.listed ? 1 : 0) > 1
                || owner.level().getServer().getPlayerList().getPlayers().size() > 1;
    }

    private Visitors(ServerPlayer owner) { this.owner = owner; }

    private static final class Visit {
        final EventRun run;
        final Tuning.Join options;
        int ticks, delay;
        final VisitorChat conversation;
        RoamingVisitor body;

        void clear() { if (body != null) body.stop(); }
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

    List<String> offlineNames() {
        var server = owner.level().getServer();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        if (Settings.current().privacy.useRememberedSkins())
            for (var profile : ProfileStore.of(server).profiles().values())
                names.add(profile.name());
        for (var profile : Profiles.seenProfiles(server))
            names.add(profile.name());
        names.removeIf(name -> !canVisit(name));
        return new ArrayList<>(names);
    }

    boolean canVisit(String name) {
        if (name == null || name.length() > 16 || !name.matches("[.]?[A-Za-z0-9_]+")) return false;
        return !owner.getScoreboardName().equalsIgnoreCase(name)
                && owner.level().getServer().getPlayerList().getPlayerByName(name) == null && visitor(name).isEmpty();
    }

    Optional<ServerPlayer> visitor(String name) {
        if (story != null && story.fake.getScoreboardName().equalsIgnoreCase(name)) return Optional.of(story.fake);
        return visits.keySet().stream().filter(fake -> fake.getScoreboardName().equalsIgnoreCase(name)).findFirst();
    }

    Set<ServerPlayer> entries() {
        var entries = new LinkedHashSet<>(visits.keySet());
        if (story != null && story.listed) entries.add(story.fake);
        return Collections.unmodifiableSet(entries);
    }

    boolean enter(EventRun run, String name, VisitorChat conversation, Text.Pool message, int delay, int lifetime) {
        var options = run.id.options(Tuning.Join.class);
        if (!canVisit(name)) return run.fail("Use an offline name of up to 16 characters absent from TAB.");
        if (visits.values().stream().filter(v -> v.run.id == run.id).count() >= options.maxVisitors())
            return run.fail("Visitor limit reached.");
        var fake = profile(name);
        show(fake, options.announceJoin());
        var visit = new Visit(run, options, lifetime, conversation, message, delay);
        if (options.roam() && PlayerEvents.first(KEY, part -> part.visits.values().stream()
                .anyMatch(v -> v.body != null && v.body.named(name))) == null)
            visit.body = RoamingVisitor.create(run, fake, options.locatorBar());
        visits.put(fake, visit);
        return run.start();
    }

    private ServerPlayer profile(String name) {
        var level = owner.level();
        var server = level.getServer();
        return new ServerPlayer(server, level, Profiles.fakeProfile(server, name), ClientInformation.createDefault());
    }

    private void show(ServerPlayer fake, boolean announce) {
        var name = fake.getScoreboardName();
        fake.connection = owner.connection;
        ClientboundPlayerInfoUpdatePacket info;
        try {
            info = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(fake));
        } finally {
            fake.connection = null;
        }
        if (Settings.current().capabilities.visitorMessages() && announce) owner.sendSystemMessage(Component.translatable("multiplayer.player.joined", name)
                .withStyle(ChatFormatting.YELLOW));
        owner.connection.send(info);
    }

    private void say(ServerPlayer fake, String line) {
        owner.connection.send(new ClientboundDisguisedChatPacket(Component.literal(line), ChatType.bind(ChatType.CHAT, fake)));
    }

    // A genuine join replaces the private entry without a misleading leave message.
    static void realJoin(String name) {
        KEY.each(part -> part.visitor(name).ifPresent(fake -> {
            if (part.story != null && part.story.fake == fake) {
                part.stopStory(false);
                return;
            }
            var visit = part.visits.remove(fake);
            visit.clear();
            visit.run.cancel("Player joined.");
            part.remove(fake, false);
        }));
    }

    boolean dismiss(ServerPlayer fake) {
        if (story != null && story.fake == fake) return stopStory(true);
        var visit = visits.remove(fake);
        if (visit == null) return false;
        visit.clear();
        remove(fake, visit.options.announceLeave());
        visit.run.cancel("Visitor dismissed.");
        return true;
    }

    private void remove(ServerPlayer fake, boolean announce) {
        if (Settings.current().capabilities.visitorMessages() && announce) owner.sendSystemMessage(Component.translatable("multiplayer.player.left", fake.getScoreboardName())
                .withStyle(ChatFormatting.YELLOW));
        owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
    }

    // One private reply per viewer, even when several visitors are in their player list.
    static void publicMessage(ServerPlayer sender, int trigger) {
        if (!Settings.current().enabled || !Settings.current().capabilities.visitorMessages()) return;
        KEY.each(part -> {
            if (part.reactionCooldown > 0 || part.owner.level().getServer() != sender.level().getServer()) return;
            for (var visit : part.visits.values()) {
                if (visit.conversation == null || !visit.conversation.canReact() || !visit.run.id.options(Tuning.Join.class).chat()) continue;
                visit.conversation.react(trigger);
                part.reactionCooldown = 120;
                break;
            }
        });
    }

    static boolean attack(ServerPlayer player, int id) {
        return PlayerEvents.first(KEY, part -> part.visits.values().stream()
                .anyMatch(visit -> visit.body != null && visit.body.attack(player, id))) != null;
    }

    @Override void tick() {
        if (reactionCooldown > 0) reactionCooldown--;
        visits.entrySet().removeIf(entry -> {
            var visit = entry.getValue();
            boolean expired = --visit.ticks <= 0 && (visit.body == null || !visit.body.departing());
            if (!visit.run.valid() || expired || visit.body != null && visit.body.tick()) {
                visit.clear();
                remove(entry.getKey(), visit.options.announceLeave());
                if (visit.run.live()) visit.run.complete();
                return true;
            }
            return false;
        });
        if (story != null && (!story.run.valid() || story.tickAndCheckEnd())) {
            story.leave(true);
            if (story.run.live()) story.run.complete();
            story = null;
        }
        if (visits.isEmpty()) return;
        // The owner is always listening. Exclude the speaker and all other viewers' private TAB entries.
        boolean group = group();
        visits.forEach((fake, visit) -> {
            if (visit.ticks <= 0) return;
            String line = null;
            if (visit.conversation != null) line = visit.conversation.tick(group, visit.ticks);
            else if (visit.message != null && --visit.delay == 0) {
                var options = visit.message.forAudience(group);
                if (!options.isEmpty()) line = options.get(visit.run.random.nextInt(options.size()));
                visit.message = null;
            }
            if (line != null && Settings.current().capabilities.visitorMessages() && visit.run.id.options(Tuning.Join.class).chat())
                say(fake, line);
        });
    }

    @Override void stop(boolean connected) {
        if (connected && story != null) story.leave(false);
        story = null;
        visits.values().forEach(Visit::clear);
        if (connected) visits.forEach((fake, visit) -> remove(fake, visit.options.announceLeave()));
        visits.clear();
    }
}
