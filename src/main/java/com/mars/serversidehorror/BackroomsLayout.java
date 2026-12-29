package com.mars.serversidehorror;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 3x3 chunks per shell. Adjacent shells always share the same four-block openings. */
final class BackroomsLayout {
    static final int SIDE = 48, TILE = 23;
    private final long seed;
    private final List<String> pool;

    BackroomsLayout(long seed, boolean extras) {
        this.seed = seed;
        var base = read("/night-signals-level-zero.txt");
        if (base.size() != 8) throw new IllegalStateException("Expected eight base Level 0 layouts");
        var slots = new ArrayList<>(base);
        if (extras) {
            var added = read("/night-signals-level-zero-extra.txt");
            if (added.size() != 2 * base.size()) throw new IllegalStateException("Unexpected Level 0 pool weights");
            slots.addAll(base);
            slots.addAll(added);
        }
        pool = List.copyOf(slots);
    }

    private static List<String> read(String name) {
        try (var input = BackroomsLayout.class.getResourceAsStream(name)) {
            if (input == null) throw new IllegalStateException("Missing " + name);
            var layouts = new ArrayList<String>();
            var text = new String(input.readAllBytes(), StandardCharsets.US_ASCII);
            for (String grid : text.strip().split("\\R\\R")) {
                var rows = grid.lines().toList();
                if (rows.size() != TILE || rows.stream().anyMatch(row -> !row.matches("[.#]{23}")))
                    throw new IllegalStateException("Invalid 23x23 layout in " + name);
                layouts.add(String.join("", rows));
            }
            return layouts;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    record Piece(String map, int rotation) {
        boolean wall(int x, int z) {
            int last = TILE - 1;
            int index = switch (rotation) {
                case 0 -> z * TILE + x;
                case 1 -> (last - x) * TILE + z;
                case 2 -> (last - z) * TILE + last - x;
                default -> x * TILE + last - z;
            };
            return map.charAt(index) == '#';
        }
    }

    record Room(Piece[] pieces) {
        boolean wall(int x, int z) {
            if (x == 0 || x == SIDE - 1) return !opening(z);
            if (z == 0 || z == SIDE - 1) return !opening(x);
            int column = (x - 1) / TILE, row = (z - 1) / TILE;
            return pieces[row * 2 + column].wall((x - 1) % TILE, (z - 1) % TILE);
        }

        private static boolean opening(int n) {
            return (n >= 7 && n <= 10) || (n >= 37 && n <= 40);
        }
    }

    Room room(int rx, int rz) {
        // The positional block hash aliases opposite room coordinates. Preserve both signed
        // coordinates before the RNG mixes the seed, so (-x, -z) has its own independent draw.
        var random = new XoroshiroRandomSource(seed ^ ChunkPos.pack(rx, rz));
        var pieces = new Piece[4];
        for (int i = 0; i < pieces.length; ++i) {
            // Keep the same 32 draws in base-only mode. Fold the extra slots back onto the eight originals.
            int slot = random.nextInt(32) % pool.size();
            pieces[i] = new Piece(pool.get(slot), random.nextInt(4));
        }
        return new Room(pieces);
    }
}
