package com.mars.serversidehorror;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import static com.mars.serversidehorror.EventId.*;

/** Per-viewer apparition transport. Each source owns its retries, limits, search cursor and options. */
final class WatcherSession extends SessionPart {
    static final SessionKey<WatcherSession> KEY = new SessionKey<>(WatcherSession::new);
    private record Active(Watcher watcher, EventRun run) {}
    private record Slot(EventId id, boolean manual) {}
    private final ServerPlayer owner;
    private final Map<ServerPlayer, Active> watchers = new LinkedHashMap<>();
    private final Map<Slot, Pending> pending = new LinkedHashMap<>();
    private final Map<Slot, Watcher.Search> searches = new HashMap<>();

    private WatcherSession(ServerPlayer owner) { this.owner = owner; }

    Watcher.Search search(EventId id, boolean manual) {
        return searches.computeIfAbsent(new Slot(id, manual), unused -> new Watcher.Search());
    }

    static boolean request(EventRun run) {
        String name = run.id == COPY ? run.player.getScoreboardName() : null;
        return request(run, run.cause == EventCause.MANUAL ? run.player.createCommandSourceStack() : null,
                name, run.id.options(WatcherOptions.class).radius(), null);
    }

    static boolean request(EventRun run, CommandSourceStack source, String name, int radius, WatcherReveal.Kind mode) {
        var options = run.id.options(WatcherOptions.class);
        if (name == null && !options.randomOnline() && !options.randomOffline() && !options.selfFallback())
            return run.fail("No random appearance sources enabled.");
        if (WatcherAppearance.excluded(name) || options.excludes(name))
            return run.fail("That skin is disabled for watchers and starers.");
        if (radius < options.minDistance() || radius > 64 || name != null && (name.isBlank() || name.length() > 16))
            return run.fail(Text.pick("Use a radius of " + options.minDistance() + " to 64 and a name of 1 to 16 characters.",
                    "Укажите радиус от " + options.minDistance() + " до 64 и имя длиной от 1 до 16 символов."));
        if (!WatcherReveal.enabled(mode, options)) return run.fail("Reveal disabled.");
        var part = KEY.of(run.player);
        var slot = new Slot(run.id, run.manual());
        if (part.pending.containsKey(slot)) return run.fail("A watcher request is already pending.");
        if (part.full(run.id, options)) return run.fail("Watcher limit reached.");
        var search = part.search(run.id, run.manual());
        search.reset();
        var check = part.new Pending(run, source, name, radius, mode, search);
        if (!check.attempt()) return run.accepted();
        part.pending.put(slot, check);
        return run.queue();
    }

    /** One synchronous attempt. No feedback, delayed retry, pass or door entrance. */
    static boolean directed(EventRun run, WatcherPlacement placement) {
        var options = run.id.options(WatcherOptions.class);
        var part = KEY.of(run.player);
        if (part.full(run.id, options)) return run.fail("Watcher limit reached.");
        if (part.pending.keySet().stream().anyMatch(slot -> slot.id == run.id))
            return run.fail("A watcher request is already pending.");
        var weights = options.reveals().values();
        int step = weights.get(WatcherReveal.Kind.STEP.ordinal());
        int peek = weights.get(WatcherReveal.Kind.PEEK.ordinal());
        if (step + peek == 0) return run.fail("Reveal disabled.");
        if (!ScanBudget.watcher()) return run.fail("No suitable conditions.");
        var mode = run.random.nextInt(step + peek) < step ? WatcherReveal.Kind.STEP : WatcherReveal.Kind.PEEK;
        var search = part.search(run.id, run.manual()).directed(placement);
        var result = Apparitions.spawn(run, null, Math.min(50, options.radius()), mode, search, part);
        return result.spawned() || run.fail(result.message());
    }

    Vec3 gazePoint(EventRun run) {
        for (var entry : watchers.entrySet()) {
            if (entry.getValue().run != run) continue;
            var fake = entry.getKey();
            var reveal = entry.getValue().watcher.reveal;
            return reveal == null ? fake.getEyePosition() : reveal.gazePoint(fake);
        }
        return null;
    }

    private boolean full(EventId id, WatcherOptions options) {
        int count = 0;
        for (var active : watchers.values()) if (active.run.id == id && ++count >= options.maxActive()) return true;
        return false;
    }

    boolean cancelRequest(ServerPlayer sender) {
        return pending.values().removeIf(check -> {
            if (check.run.id != WATCHER || check.source == null || check.source.getPlayer() != sender) return false;
            check.run.cancel("Cancelled by requester.");
            return true;
        });
    }

    private final class Pending {
        private final EventRun run;
        private final CommandSourceStack source;
        private final String name;
        private final int radius;
        private final WatcherReveal.Kind mode;
        private final Watcher.Search search;
        private int attempts, delay;

        Pending(EventRun run, CommandSourceStack source, String name, int radius, WatcherReveal.Kind mode,
                Watcher.Search search) {
            this.run = run;
            this.source = source;
            this.name = name;
            this.radius = radius;
            this.mode = mode;
            this.search = search;
        }

        private void reply(String text, ChatFormatting color) {
            if (source == null) return;
            var sender = source.getPlayer();
            String prefix = sender == owner ? "" : "[" + owner.getScoreboardName() + "] ";
            var line = Component.literal(prefix + Text.tr(text)).withStyle(color);
            if (sender != null) sender.sendSystemMessage(line);
            else source.sendSystemMessage(line);
        }

        /** True if another attempt should be scheduled. Directed gaze requests bypass this retry loop. */
        boolean attempt() {
            var options = run.id.options(WatcherOptions.class);
            int limit = switch (run.cause) {
                case NATURAL -> run.fromGrace ? 1 : 1 + options.retries();
                case OPERATOR -> options.manualAttempts();
                case MANUAL -> run.id == WATCHER ? options.manualAttempts() : 1;
                default -> 1;
            };
            // Keep immediate operator feedback. Automatic work and later retries share a tick cap.
            if ((!run.manual() || attempts > 0) && !ScanBudget.watcher()) {
                if (run.fromGrace) return run.fail("No suitable conditions.");
                delay = 1;
                return true;
            }
            attempts++;
            var result = Apparitions.spawn(run, name, radius, mode, search, WatcherSession.this);
            if (result.spawned()) {
                reply(result.message(), ChatFormatting.GREEN);
                return false;
            }
            if (limit > 0 && attempts >= limit) {
                if (run.queued()) {
                    run.expire(result.message());
                    reply(result.message(), ChatFormatting.YELLOW);
                } else run.fail(result.message());
                return false;
            }
            delay = run.manual() ? options.manualRetryTicks() : options.retryTicks();
            String interval = delay % 20 == 0 ? delay / 20 + Text.pick(" seconds", " сек.") : delay + Text.pick(" ticks", " такт.");
            String reveal = mode == null ? "" : " · " + Text.tr(mode.command());
            reply(Text.pick("Watcher waiting", "Наблюдатель ожидает") + reveal + ". " + Text.tr(result.message())
                    + Text.pick(" Retrying in ", " Повтор через ") + interval + (Text.ru() ? "" : "."), ChatFormatting.YELLOW);
            return true;
        }

        boolean done() {
            if (!run.valid()) return true;
            if (source != null && source.getPlayer() != null && source.getPlayer().hasDisconnected()) {
                run.cancel("Requester disconnected.");
                return true;
            }
            if (--delay > 0) return false;
            if (full(run.id, run.id.options(WatcherOptions.class))) {
                run.cancel("Watcher limit reached.");
                return true;
            }
            return !attempt();
        }
    }

    void watch(EventRun run, ServerPlayer fake, boolean hide, WatcherReveal.Plan plan, Watcher.Search search) {
        var options = run.id.options(WatcherOptions.class);
        var watcher = new Watcher(options, run.random);
        watchers.put(fake, new Active(watcher, run));
        if (plan == null) return;
        watcher.silentRoute = search.placement.directed();
        watcher.reveal = new WatcherReveal(owner, plan, options);
        search.remember(plan, owner.level().getGameTime(), options);
        if (hide) {
            var board = new Scoreboard();
            var team = board.addPlayerTeam("ns" + fake.getId());
            team.setNameTagVisibility(Team.Visibility.NEVER);
            board.addPlayerToTeam(fake.getScoreboardName(), team);
            watcher.team = team;
            owner.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
        }
    }

    int count() { return watchers.size(); }

    private void remove(ServerPlayer fake, Active active) {
        owner.connection.send(new ClientboundRemoveEntitiesPacket(fake.getId()));
        owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
        if (active.watcher.team != null)
            owner.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(active.watcher.team));
    }

    @Override void tick() {
        pending.values().removeIf(Pending::done);
        watchers.entrySet().removeIf(entry -> {
            var active = entry.getValue();
            if (active.run.valid() && !active.watcher.expired(owner, entry.getKey())) return false;
            remove(entry.getKey(), active);
            if (active.run.live()) active.run.complete();
            return true;
        });
    }

    @Override void stop(boolean connected) {
        if (connected) watchers.forEach(this::remove);
        watchers.clear();
        pending.clear();
        searches.clear();
    }
}
