package com.mars.serversidehorror;

/** A source is independent of the audience of a request. */
enum EventCause {
    NATURAL, FOLLOW_UP, MANUAL, OPERATOR, PREVIEW;

    boolean manual() { return this == MANUAL || this == OPERATOR || this == PREVIEW; }
}
