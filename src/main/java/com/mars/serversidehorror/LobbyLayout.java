package com.mars.serversidehorror;

import net.minecraft.util.RandomSource;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;

/** Server Backrooms cells inside a Vanilla Backrooms multiroom. The outer shell is read-only. */
final class LobbyLayout {
    private static final int SIDE = VanillaBackrooms.SIDE;
    private static final int[] STEPS = {-1, 1, -SIDE, SIDE};

    static BitSet walls(RandomSource random) {
        var walls = new BitSet(SIDE * SIDE);
        for (int cz = 0; cz < SIDE; cz += 16) for (int cx = 0; cx < SIDE; cx += 16) {
            int repeat = random.nextFloat() > .95f ? random.nextInt(3) : -1;
            for (int z = cz; z < cz + 16; z += 4) for (int x = cx; x < cx + 16; x += 4) {
                int shape = repeat < 0 ? random.nextInt(7) : repeat;
                for (int v = 0; v < 4; v++) for (int u = 0; u < 4; u++) {
                    boolean solid = switch (shape) {
                        case 0 -> false;
                        case 1 -> (u == 1 || u == 2) && (v == 1 || v == 2);
                        case 2 -> true;
                        case 3 -> u == 3;
                        case 4 -> v == 3;
                        case 5 -> u == 0;
                        default -> v == 0;
                    };
                    if (solid) walls.set((z + v) * SIDE + x + u);
                }
            }
        }
        // Both four-wide openings on every side have the same offsets after any rotation.
        for (int i = 7; i <= 10; i++) for (int j = 1; j <= 2; j++) {
            for (int x : new int[]{i, SIDE-1-i}) for (int z : new int[]{j, SIDE-1-j}) {
                walls.clear(z * SIDE + x);
                walls.clear(x * SIDE + z);
            }
        }
        connect(walls);
        return walls;
    }

    // A 0-1 breadth-first search finds paths through the fewest wall columns.
    // Only open the paths needed to connect floor, never tunnel through the shell.
    private static void connect(BitSet walls) {
        int[] parent = new int[SIDE * SIDE];
        Arrays.fill(parent, -1);
        int start = SIDE + 7;
        parent[start] = start;
        var queue = new ArrayDeque<Integer>();
        queue.add(start);
        while (!queue.isEmpty()) {
            int from = queue.removeFirst();
            for (int step : STEPS) {
                int next = from + step;
                int x = next % SIDE, z = next / SIDE;
                if (x == 0 || x == SIDE-1 || z == 0 || z == SIDE-1 || parent[next] >= 0) continue;
                parent[next] = from;
                if (walls.get(next)) queue.addLast(next);
                else queue.addFirst(next);
            }
        }
        var joined = new BitSet(parent.length);
        for (int i = 0; i < parent.length; i++) {
            if (parent[i] < 0 || walls.get(i)) continue;
            for (int p = i; !joined.get(p); p = parent[p]) {
                walls.clear(p);
                joined.set(p);
            }
        }
    }
}
