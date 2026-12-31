package com.mars.serversidehorror;

import java.util.UUID;

/** A value-only notice. No references to live players, levels, handlers or session state escape. */
record EventOutcome(long sessionId, long sequence, EventId id, EventCause cause, UUID viewer, String dimension,
                    long tick, Phase phase, String reason) {
    enum Phase { REJECTED, QUEUED, STARTED, DISCOVERED, COMPLETED, CANCELLED, EXPIRED }
    boolean terminal() {
        return switch (phase) {
            case REJECTED, COMPLETED, CANCELLED, EXPIRED -> true;
            case QUEUED, STARTED, DISCOVERED -> false;
        };
    }
}
