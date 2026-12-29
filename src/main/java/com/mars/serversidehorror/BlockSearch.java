package com.mars.serversidehorror;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A resumable search over already loaded chunk sections. No list of cube positions, no chunk
 * references held between ticks. The visitor must copy the mutable position before retaining it.
 */
final class BlockSearch {
    @FunctionalInterface interface Visitor {
        /** Return false to pause after this block, for example when the edit quota is spent. */
        boolean visit(BlockPos at, BlockState state);
    }

    private final ServerLevel level;
    private final Predicate<BlockState> filter;
    private final int x0, x1, y0, y1, z0, z1;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private int cx, cy, cz, offset;

    BlockSearch(ServerLevel level, BlockPos center, int radius, int height, Predicate<BlockState> filter) {
        if (radius < 0 || radius > 256 || height < 0 || height > 256) throw new IllegalArgumentException("Invalid radius");
        this.level = level;
        this.filter = filter;
        x0 = center.getX() - radius;
        x1 = center.getX() + radius;
        y0 = Math.max(center.getY() - height, level.getMinY());
        y1 = Math.min(center.getY() + height, level.getMaxY());
        z0 = center.getZ() - radius;
        z1 = center.getZ() + radius;
        cx = x0 >> 4;
        cy = y0 >> 4;
        cz = z0 >> 4;
    }

    private void nextSection() {
        offset = 0;
        if (++cy <= y1 >> 4) return;
        cy = y0 >> 4;
        if (++cx <= x1 >> 4) return;
        cx = x0 >> 4;
        cz++;
    }

    /** Returns true when the cube is exhausted. Even an empty section costs one budget unit. */
    boolean advance(ScanBudget budget, Visitor visitor) { return advance(budget, 0, visitor); }

    /** The visitor must fit in this tick before it mutates its reservoir. Charge only rays actually traced. */
    boolean advance(ScanBudget budget, int raysPerMatch, Visitor visitor) {
        if (y1 < y0) return true;
        while (cz <= z1 >> 4) {
            if (!budget.take()) return false;
            var chunk = level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null) {
                cy = y1 >> 4;
                nextSection();
                continue;
            }
            var section = chunk.getSection(level.getSectionIndexFromSectionY(cy));
            if (section.hasOnlyAir() || !section.maybeHas(filter)) {
                nextSection();
                continue;
            }
            int left = Math.max(cx << 4, x0), right = Math.min((cx << 4) + 15, x1);
            int bottom = Math.max(cy << 4, y0), top = Math.min((cy << 4) + 15, y1);
            int back = Math.max(cz << 4, z0), front = Math.min((cz << 4) + 15, z1);
            int width = right - left + 1, layer = width * (front - back + 1);
            int size = layer * (top - bottom + 1);
            int end = offset + budget.reserve(size - offset);
            while (offset < end) {
                int x = left + offset % width;
                int z = back + offset % layer / width;
                int y = bottom + offset / layer;
                offset++;
                var state = section.getBlockState(x & 15, y & 15, z & 15);
                if (!filter.test(state)) continue;
                cursor.set(x, y, z);
                if (!level.getWorldBorder().isWithinBounds(cursor)) continue;
                if (raysPerMatch > 0 && !budget.canTrace(raysPerMatch)) {
                    budget.release(end - offset);
                    // Re-read this candidate next tick. Terrain can change between slices.
                    offset--;
                    return false;
                }
                if (!visitor.visit(cursor, state)) {
                    budget.release(end - offset);
                    return false;
                }
            }
            if (offset < size) return false;
            nextSection();
        }
        return true;
    }
}
