package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;

/** Single admission point for a viewer, including parameterized commands and deferred work. */
final class EventRuntime {
    // A stopped viewer can immediately reconnect or start another session in the same dimension.
    private static final java.util.concurrent.atomic.AtomicLong sessions = new java.util.concurrent.atomic.AtomicLong();
    private final long sessionId = sessions.incrementAndGet();
    private final PlayerEvents session;
    final ServerPlayer player;
    final ServerLevel level;
    final String dimension;
    final EventPacing pacing;
    MazeClock maze;
    private boolean escalating;
    private boolean roomTick;
    final GraceQueue graceQueue = new GraceQueue();
    final ScanBudget scans = new ScanBudget();
    private final List<EventRun> live = new ArrayList<>();
    private final EnumMap<EventId,Long> readyAt = new EnumMap<>(EventId.class);
    private final EnumMap<EventId,String> lastFailure = new EnumMap<>(EventId.class);
    private EventNotices notices;
    private long sequence, tick;
    private boolean stopped;
    private int dispatchDepth;
    private NaturalEvents.Plan plan;

    net.minecraft.util.RandomSource random() { return session.random; }

    EventRuntime(PlayerEvents session) {
        this.session = session;
        player = session.owner;
        level = player.level();
        dimension = level.dimension().identifier().toString();
        pacing = new EventPacing(this);
    }

    static EventRuntime of(ServerPlayer player) { return PlayerEvents.of(player).runtime; }

    private EventNotices notices() {
        if (stopped) throw new IllegalStateException("Session ended");
        if (notices == null) notices = new EventNotices();
        return notices;
    }

    Runnable observe(Consumer<EventOutcome> observer) { return notices().observe(observer); }

    void onTerminal(long sequence, Consumer<EventOutcome> observer) { notices().onTerminal(sequence, observer); }

    private void releaseObservers() {
        if (notices != null) notices.clear();
        notices = null;
    }

    boolean owns(EventOutcome notice) {
        return !stopped && notice.sessionId() == sessionId && player.level() == level;
    }

    NaturalEvents.Plan plan(Settings settings) {
        boolean graceOver = settings.graceOver(level.getGameTime());
        if (plan == null || !plan.matches(settings, graceOver))
            plan = new NaturalEvents.Plan(settings, dimension, graceOver);
        return plan;
    }
    String lastFailure(EventId id) { return lastFailure.get(id); }

    EventRun request(EventId id, EventCause cause) { return request(EventCatalog.action(id), cause); }

    EventRun request(EventCatalog.Binding binding, EventCause cause) {
        return request(binding.id, cause, binding.action);
    }

    // Test fixtures may inject a probe. The build rejects raw PlayerAction consumers outside this class and the catalog.
    EventRun request(EventId id, EventCause cause, PlayerAction action) {
        EventNotices.requireOutsideListener();
        var run = new EventRun(this, id, cause, ++sequence);
        String blocked = blocked(id, cause);
        if (blocked != null) run.result(run.fail(blocked));
        else {
            dispatchDepth++;
            try {
                run.result(action.attempt(run));
            } catch (RuntimeException error) {
                run.fail("Execution failed.");
                run.result(false);
                throw error;
            } finally {
                // A successful dimension transfer ends this session during its own request.
                if (--dispatchDepth == 0 && stopped) releaseObservers();
            }
        }
        return run;
    }

    String policy(EventId id, EventCause cause) {
        if (stopped || player.level() != level || !player.isAlive() || player.hasDisconnected())
            return "Viewer unavailable.";
        if (!cause.manual() && !EventPolicy.eligible(player)) return EventPolicy.UNLISTED;
        return EventPolicy.blocked(Settings.current(), id, cause, dimension, level.getGameTime());
    }

    String blocked(EventId id, EventCause cause) {
        String reason = policy(id, cause);
        if (reason != null) return reason;
        return conflicts(id, cause);
    }

    boolean coolingDown(EventId id) { return readyAt.getOrDefault(id, 0L) > tick; }

    String conflicts(EventId id, EventCause cause) {
        if (cause == NATURAL && id == BACKROOMS && EventPolicy.maze(dimension)) return null;
        if (roomTick && (id == OVERSTAY || id == JUMPSCARE))
            return coolingDown(id) ? "Event cooldown active." : null;
        if (cause == NATURAL && !pacing.available()) return "Personal grace active.";
        if (!cause.manual() && coolingDown(id)) return "Event cooldown active.";
        if (id == STUCK_DOOR && !cause.manual() && EventPolicy.doorCooldown(player))
            return "Door cooldown active.";
        return EventConflicts.blocked(id, cause, live);
    }

    String invalid(EventRun run) {
        String reason = policy(run.id, run.cause);
        if (reason != null) return reason;
        if (run.queued() && run.cause == NATURAL) {
            if (escalating || !pacing.available() || (graceQueue.owns(run) && live.size() > 1))
                return "Another encounter began.";
            if (run.id.needsIdle() && !EventConflicts.idleExcept(live, run)) return "Another encounter is active.";
        }
        return null;
    }

    boolean has(EventId id) {
        for (var run : live) if (run.id == id) return true;
        return false;
    }

    boolean queued(EventId id) {
        for (var run : live) if (run.id == id && run.queued()) return true;
        return false;
    }

    boolean busy() { return !live.isEmpty(); }

    private boolean paused() {
        for (var run : live) if (run.started() && run.id.pausesPacing()) return true;
        return false;
    }

    private boolean onlyOverstay() {
        for (var run : live) if (run.id != OVERSTAY) return false;
        return true;
    }

    void transition(EventRun run, EventOutcome.Phase previous, String reason) {
        if (run.live()) {
            if (previous == null) live.add(run);
        } else if (previous != null) live.remove(run);
        if (run.phase() == STARTED) {
            lastFailure.remove(run.id);
            int seconds = run.id.rule().cooldownSeconds();
            if (!run.manual() && seconds != 0 && run.id != STUCK_DOOR) readyAt.put(run.id, tick + 20L * seconds);
        } else if (reason != null) lastFailure.put(run.id, reason);
        if (!stopped) {
            if (maze != null && run.cause == NATURAL && run.phase() == STARTED && !roomTick
                    && run.id != BACKROOMS && run.id != OVERSTAY) {
                maze.previous = run.id;
                maze.grace = 1200;
                maze.schedule(random());
            }
            pacing.changed(run);
            graceQueue.changed(run);
        }
        publish(run, run.phase(), reason);
    }

    void discovery(EventRun run) {
        if (!stopped) publish(run, DISCOVERED, null);
    }

    private void publish(EventRun run, EventOutcome.Phase phase, String reason) {
        if (notices != null && !notices.empty())
            notices.publish(new EventOutcome(sessionId, run.sequence, run.id, run.cause, player.getUUID(),
                    dimension, tick, phase, reason));
    }

    void beforeParts() { graceQueue.beforeParts(tick + 1); }

    void tick() {
        tick++;
        if (stopped) return;
        if (EventPolicy.maze(dimension)) {
            if (maze == null) maze = EventCatalog.clock(player);
            if (maze == null || player.isSpectator()) return;
            if (maze.grace > 0) maze.grace--;
            roomTick = true;
            try { escalating = EventCatalog.overstay(this); }
            finally { roomTick = false; }
            if (!escalating && --maze.due <= 0 && maze.grace == 0
                    && onlyOverstay()) NaturalEvents.maze(this, maze);
            return;
        }
        boolean started = NaturalEvents.lowHealth(this);
        if (!started && !pacing.available() && !paused()) pacing.tick();
        NaturalEvents.roll(this, Trigger.TICK);
        graceQueue.tick(this, tick);
    }

    void stop() {
        EventNotices.requireOutsideListener();
        stopped = true;
        graceQueue.clear();
        for (var run : List.copyOf(live)) run.cancel("Session ended.");
        if (dispatchDepth == 0) releaseObservers();
    }
}
