package com.mars.serversidehorror;

import java.util.List;

import static com.mars.serversidehorror.EventCause.NATURAL;
import static com.mars.serversidehorror.EventId.*;

/** Interactions within one viewer's live requests, independent of cooldowns and eligibility. */
final class EventConflicts {
    private static final String BUSY = "Another encounter is active.";

    static String blocked(EventId id, EventCause cause, List<EventRun> live) {
        if (live.isEmpty()) return null;
        if (exclusive(id)) return BUSY;
        boolean movement = false, pending = false;
        boolean needsIdle = id == KNOCKING || cause == NATURAL && id.needsIdle();
        for (var run : live) {
            var active = run.id;
            if (exclusive(active) || needsIdle && occupies(run)) return BUSY;
            if (id == KNOCKING && interferesWithKnock(active) || active == KNOCKING && interferesWithKnock(id))
                return BUSY;
            if (id.family == Family.MOVEMENT && active.family == Family.MOVEMENT) movement = true;
            if (cause == NATURAL && active == id && run.queued()) pending = true;
        }
        if (movement) return "Footsteps already active.";
        return pending ? "Event already pending." : null;
    }

    static boolean idleExcept(List<EventRun> live, EventRun except) {
        for (var run : live) if (run != except && occupies(run)) return false;
        return true;
    }

    private static boolean exclusive(EventId id) {
        return id == MIMIC_DEATH || id == STAGED_ATTACK || id == ARCHER;
    }

    private static boolean interferesWithKnock(EventId id) {
        return id == STUCK_DOOR || id == CHEST || id == DOOR_REOPEN || id.family == Family.WATCHERS;
    }

    private static boolean occupies(EventRun run) {
        var id = run.id;
        return id.family == Family.MOVEMENT || id == MINING || id == LIGHTNING || id == JUMPSCARE
                || run.started() && (id.family == Family.WATCHERS || id.pausesPacing());
    }
}
