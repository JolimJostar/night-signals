package com.mars.serversidehorror;

/** Server-thread state for a single player object in a single dimension. */
abstract class SessionPart {
    void tick() {}
    /** Undo temporary packets if connected. Always release server-side resources. */
    void stop(boolean connected) {}
}
