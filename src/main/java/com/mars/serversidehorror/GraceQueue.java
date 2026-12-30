package com.mars.serversidehorror;

import java.util.LinkedHashSet;
import static com.mars.serversidehorror.EventCause.NATURAL;

/** Successful personal rolls in this player session. Only the front entry owns a retry clock. */
final class GraceQueue {
    private static final int RETRY_TICKS = 5 * 20;
    private static final int WINDOW_TICKS = 60 * 60 * 20;
    private final LinkedHashSet<EventId> waiting = new LinkedHashSet<>();
    private long deadline, nextAttempt;
    private EventRun pending;

    boolean empty() { return waiting.isEmpty(); }
    boolean contains(EventId id) { return waiting.contains(id); }
    void add(EventId id) { waiting.add(id); }

    int position(EventId id) {
        int index = 0;
        for (var entry : waiting) {
            index++;
            if (entry == id) return index;
        }
        return 0;
    }

    void clear() {
        waiting.clear();
        pending = null;
        deadline = nextAttempt = 0;
    }

    private void advance() {
        waiting.removeFirst();
        pending = null;
        deadline = nextAttempt = 0;
    }

    // An asynchronous search only spends its place when the effect actually starts.
    void changed(EventRun run) {
        if (run != pending) return;
        if (run.started()) advance();
        else if (!run.live()) pending = null;
    }

    void tick(EventRuntime runtime, long now) {
        while (!empty()) {
            var id = waiting.getFirst();
            if (deadline == 0) deadline = now + WINDOW_TICKS;
            if (now >= deadline || runtime.policy(id, NATURAL) != null) {
                if (pending != null) pending.expire("Grace queue entry expired.");
                advance();
                continue;
            }
            if (pending != null || now < nextAttempt) return;
            nextAttempt = now + RETRY_TICKS;
            if (runtime.paused()) return;
            var attempt = runtime.retry(id);
            if (attempt.started()) advance();
            else if (attempt.queued()) pending = attempt;
            return;
        }
    }
}
