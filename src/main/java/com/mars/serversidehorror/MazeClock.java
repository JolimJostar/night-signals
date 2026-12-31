package com.mars.serversidehorror;

import net.minecraft.util.RandomSource;

/** Owned by one visitor in one trip, across level changes. Delays count active ticks only. */
final class MazeClock {
    int due, grace = 1200;
    EventId previous;

    MazeClock(RandomSource random) { schedule(random); }

    void schedule(RandomSource random) {
        // Two independent 0..4 minute draws plus the quiet minute. Mean five minutes.
        due = 1200 + random.nextInt(4801) + random.nextInt(4801);
    }
}
