package com.mars.serversidehorror;

/** A source is independent of the audience of a request. */
enum EventCause {
    NATURAL, GAZE, MANUAL;

    boolean manual() { return this == MANUAL; }
}
