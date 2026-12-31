package com.mars.serversidehorror;

import java.util.ArrayDeque;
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
    private static final ThreadLocal<Boolean> delivering = new ThreadLocal<>();
    final long sessionId = sessions.incrementAndGet();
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
    private final List<Consumer<EventOutcome>> observers = new ArrayList<>();
    private long sequence, tick;
    private boolean stopped;
    private int dispatchDepth;
    private ArrayDeque<EventOutcome> notices;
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
    /** Subscribe to values only. Any future coordinator must schedule work for a later tick. */
    Runnable observe(Consumer<EventOutcome> observer) {
        if (stopped) throw new IllegalStateException("Session ended");
        // Subscriptions are independent even if the same observer registers twice. A retained
        // unsubscribe action must not hold the runtime, its player or its level after stop.
        Consumer<EventOutcome> subscription = java.util.Objects.requireNonNull(observer)::accept;
        var subscriptions = observers;
        subscriptions.add(subscription);
        return () -> subscriptions.remove(subscription);
    }

    static void requireOutsideListener() {
        if (delivering.get() != null)
            throw new IllegalStateException("Event listeners must schedule work for a later tick");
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
        requireOutsideListener();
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
                if (--dispatchDepth == 0 && stopped) observers.clear();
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
        if (live.isEmpty()) return null;
        if (id == MIMIC_DEATH || has(MIMIC_DEATH) || id == STAGED_ATTACK || has(STAGED_ATTACK)
                || id == ARCHER || has(ARCHER)) return "Another encounter is active.";
        if (id == KNOCKING && (!idle(null) || has(STUCK_DOOR) || has(CHEST) || has(DOOR_REOPEN)
                || live.stream().anyMatch(run -> run.id.family == Family.WATCHERS)))
            return "Another encounter is active.";
        if (has(KNOCKING) && (id == STUCK_DOOR || id == CHEST || id == DOOR_REOPEN || id.family == Family.WATCHERS))
            return "Another encounter is active.";
        if (id.family == Family.MOVEMENT && (has(STEPS) || has(SPRINT) || has(MIMIC))) return "Footsteps already active.";
        if (cause == NATURAL && id.needsIdle() && !idle(null)) return "Another encounter is active.";
        if (cause == NATURAL && queued(id)) return "Event already pending.";
        return null;
    }

    String invalid(EventRun run) {
        String reason = policy(run.id, run.cause);
        if (reason != null) return reason;
        if (run.queued() && run.cause == NATURAL) {
            if (escalating) return "Another encounter began.";
            if (!pacing.available() || (graceQueue.owns(run) && live.size() > 1))
                return "Another encounter began.";
            if (run.id.needsIdle() && !idle(run)) return "Another encounter is active.";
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

    private boolean idle(EventRun except) {
        for (var run : live) {
            if (run == except) continue;
            if (run.id.family == Family.MOVEMENT || run.id == MINING || run.id == LIGHTNING || run.id == JUMPSCARE
                    || run.started() && (run.id.family == Family.WATCHERS || run.id.pausesPacing())) return false;
        }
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
        if (observers.isEmpty()) return;
        enqueue(run, run.phase(), reason);
        if (delivering.get() == null) deliver();
    }

    void discovery(EventRun run) {
        if (stopped || observers.isEmpty()) return;
        enqueue(run, DISCOVERED, null);
        if (delivering.get() == null) deliver();
    }

    private void enqueue(EventRun run, EventOutcome.Phase phase, String reason) {
        if (notices == null) notices = new ArrayDeque<>();
        notices.addLast(new EventOutcome(sessionId, run.sequence, run.id, run.cause, player.getUUID(),
                dimension, tick, phase, reason));
    }

    private void deliver() {
        delivering.set(Boolean.TRUE);
        try {
            while (!notices.isEmpty()) {
                var notice = notices.removeFirst();
                for (var observer : List.copyOf(observers)) {
                    try { observer.accept(notice); }
                    catch (RuntimeException failure) {
                        observers.remove(observer);
                        Constants.LOG.warn("Detached failing event listener on {}", notice.id(), failure);
                    }
                }
            }
        } finally {
            delivering.remove();
        }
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
                    && live.stream().allMatch(run -> run.id == OVERSTAY)) NaturalEvents.maze(this,maze);
            return;
        }
        boolean started = NaturalEvents.lowHealth(this);
        if (!started && !pacing.available() && !paused()) pacing.tick();
        NaturalEvents.roll(this, Trigger.TICK);
        graceQueue.tick(this, tick);
    }

    void stop() {
        stopped = true;
        graceQueue.clear();
        for (var run : List.copyOf(live)) run.cancel("Session ended.");
        if (dispatchDepth == 0) observers.clear();
    }
}
