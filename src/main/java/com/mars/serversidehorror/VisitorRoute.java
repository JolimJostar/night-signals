package com.mars.serversidehorror;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Search walking space from the feet. Every station used must have a reachable adjacent square. */
final class VisitorRoute {
    final Deque<BlockPos> steps = new ArrayDeque<>();
    BlockPos interest;

    static boolean station(BlockState s) {
        return s.is(Blocks.CHEST) || s.is(Blocks.CRAFTING_TABLE) || s.is(Blocks.FURNACE)
                || s.is(Blocks.BLAST_FURNACE) || s.is(Blocks.SMOKER) || s.is(Blocks.SMITHING_TABLE)
                || s.is(Blocks.STONECUTTER) || s.is(Blocks.CARTOGRAPHY_TABLE) || s.is(Blocks.LOOM)
                || s.is(Blocks.GRINDSTONE) || s.is(Blocks.ANVIL) || s.is(Blocks.ENCHANTING_TABLE)
                || s.is(Blocks.BREWING_STAND) || s.is(Blocks.FLETCHING_TABLE);
    }

    void choose(ServerLevel level, BlockPos home, BlockPos feet, BlockPos previous, RandomSource random, ScanBudget budget) {
        steps.clear();
        interest = null;
        var queue = new ArrayDeque<BlockPos>();
        var from = new HashMap<BlockPos, BlockPos>();
        queue.add(feet);
        from.put(feet, feet);
        BlockPos destination = feet, stop = null;
        int choices = 0, stops = 0;
        while (!queue.isEmpty() && from.size() < 160 && budget.reserve(24) == 24) {
            var here = queue.remove();
            if (!here.equals(feet) && random.nextInt(++choices) == 0) destination = here;
            for (var dir : Direction.Plane.HORIZONTAL) {
                var next = here.relative(dir);
                if (from.containsKey(next) || !home.closerThan(next, 13) || !level.isLoaded(next)) continue;
                var block = level.getBlockState(next);
                if (station(block) && !next.equals(previous) && random.nextInt(++stops) == 0) {
                    interest = next;
                    stop = here;
                }
                if (!SafeFooting.clear(level, next)) continue;
                queue.add(next);
                from.put(next, here);
            }
        }
        if (stop != null && (previous == null || random.nextInt(4) != 0)) destination = stop;
        else interest = null;
        for (var pos = destination; !pos.equals(feet); pos = from.get(pos)) steps.addFirst(pos);
    }
}
