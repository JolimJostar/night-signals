package com.mars.serversidehorror;

/** Return false for an unmet precondition. True completes an instant action unless queued or started. */
@FunctionalInterface
interface PlayerAction {
    boolean attempt(EventRun run);
}
