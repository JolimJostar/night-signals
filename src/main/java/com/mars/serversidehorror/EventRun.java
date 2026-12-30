package com.mars.serversidehorror;

import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventOutcome.Phase.*;

/** Request-scoped progress, shared by the dispatcher and just the module performing the work. */
final class EventRun {
    private final EventRuntime runtime;
    final ScanBudget scans;
    final net.minecraft.util.RandomSource random;
    final ServerPlayer player;
    final EventId id;
    final EventCause cause;
    final long sequence;
    final boolean fromGrace;
    private EventOutcome.Phase phase;
    private String message;
    private boolean started, discovered;

    EventRun(EventRuntime runtime, EventId id, EventCause cause, long sequence, boolean fromGrace) {
        this.runtime = runtime;
        scans = runtime.scans;
        random = runtime.random();
        this.player = runtime.player;
        this.id = id;
        this.cause = cause;
        this.sequence = sequence;
        this.fromGrace = fromGrace;
    }

    EventOutcome.Phase phase() { return phase; }
    String message() { return message; }
    boolean queued() { return phase == QUEUED; }
    boolean started() { return started; }
    boolean accepted() { return queued() || started; }
    boolean live() { return queued() || phase == STARTED; }
    boolean manual() { return cause.manual(); }

    boolean fail(String reason) { message = reason; return false; }
    boolean success(String description) { message = description; return true; }

    boolean queue() {
        if (phase != null) throw new IllegalStateException("Already submitted " + id);
        change(QUEUED, null);
        return true;
    }

    /** Check before performing a delayed effect, never after mutating the world. */
    boolean valid() {
        if (!live()) return false;
        String reason = runtime.invalid(this);
        if (reason == null) return true;
        cancel(reason);
        return false;
    }

    boolean start() {
        if (phase != null && phase != QUEUED) throw new IllegalStateException("Cannot start " + id + " from " + phase);
        change(STARTED, null);
        return true;
    }

    /** One observation per request. The effect remains active and pacing stays untouched. */
    void discover() {
        EventRuntime.requireOutsideListener();
        if (phase != STARTED || discovered) return;
        discovered = true;
        runtime.discovery(this);
    }

    boolean discovered() { return discovered; }

    void complete() {
        if (phase == QUEUED || phase == null) start();
        if (phase == STARTED) change(COMPLETED, null);
    }

    void cancel(String reason) { if (live()) change(CANCELLED, reason); }
    void expire(String reason) { if (live()) change(EXPIRED, reason); }

    void result(boolean accepted) {
        if (phase == null) {
            if (accepted) complete();
            else change(REJECTED, message == null ? "No suitable conditions." : message);
        } else if (!accepted && live()) cancel(message == null ? "Interrupted." : message);
    }

    private void change(EventOutcome.Phase next, String reason) {
        EventRuntime.requireOutsideListener();
        var previous = phase;
        phase = next;
        if (next == STARTED) started = true;
        if (reason != null) message = reason;
        runtime.transition(this, previous, reason);
    }
}
