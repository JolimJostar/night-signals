package com.mars.serversidehorror;

import net.minecraft.util.RandomSource;

/** Use the shared random source only for world hooks. Personal rolls take the viewer's source. */
final class Rolls {
    private static final RandomSource WORLD = RandomSource.create();

    static boolean oneIn(int denominator) { return oneIn(WORLD, denominator); }

    static boolean oneIn(RandomSource random, int denominator) {
        return denominator > 0 && random.nextInt(denominator) == 0;
    }
}
