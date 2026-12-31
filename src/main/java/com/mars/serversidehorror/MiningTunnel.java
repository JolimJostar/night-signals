package com.mars.serversidehorror;

import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

/** Read-only tunnel selection and replanning. Each step checks the current viewer and terrain. */
final class MiningTunnel {
    private static final int[] PREVIEW_HEIGHTS = {-2, -3, 0, -1, 1};
    private static final double STOP_DISTANCE_SQ = 2.75 * 2.75;
    private final ServerPlayer player;
    private final ServerLevel level;
    private final boolean maze;
    private final LoadedTerrain live;

    MiningTunnel(ServerPlayer player) {
        this.player = player;
        level = player.level();
        live = LoadedTerrain.live(level);
        maze = EventPolicy.maze(level.dimension().identifier().toString());
    }

    boolean outsideByDay(Tuning.Mining options) {
        if (!options.avoidDaylight() || level.dimension() != Level.OVERWORLD) return false;
        long time = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (time >= 13000 && time < 23000) return false;
        var pos = player.blockPosition();
        // Glass roofs count as shelter, individual tree leaves do not.
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ())
                <= player.getEyeY();
    }

    boolean solid(BlockPos pos) { return solid(live, pos); }

    private boolean solid(LoadedTerrain terrain, BlockPos pos) {
        if (!level.getWorldBorder().isWithinBounds(pos)) return false;
        var state = terrain.cover(pos);
        return !state.isAir() && state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(level, pos)
                && (state.getDestroySpeed(level, pos) >= 0 || maze && state.is(Blocks.BEDROCK));
    }

    // Only faces on the viewer's side can be visible. Require a full layer
    // over those faces, including when the player is looking elsewhere.
    private boolean covered(LoadedTerrain terrain, BlockPos pos) {
        double x = player.getX(), y = player.getEyeY(), z = player.getZ();
        return (x >= pos.getX() || terrain.cover(pos.west()).isSolidRender()) && (x <= pos.getX() + 1 || terrain.cover(pos.east()).isSolidRender())
                && (y >= pos.getY() || terrain.cover(pos.below()).isSolidRender()) && (y <= pos.getY() + 1 || terrain.cover(pos.above()).isSolidRender())
                && (z >= pos.getZ() || terrain.cover(pos.north()).isSolidRender()) && (z <= pos.getZ() + 1 || terrain.cover(pos.south()).isSolidRender());
    }

    boolean valid(BlockPos base) { return valid(live, base); }

    private boolean valid(LoadedTerrain terrain, BlockPos base) {
        var top = base.above();
        return solid(terrain, base) && solid(terrain, top) && covered(terrain, base) && covered(terrain, top)
                && terrain.concealedColumn(player, base, top);
    }

    private boolean natural(LoadedTerrain terrain, BlockPos pos) {
        var state = terrain.cover(pos);
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(Blocks.DIRT) || state.is(Blocks.GRAVEL) || state.is(Blocks.END_STONE);
    }

    boolean reached(BlockPos pos) {
        double dx = pos.getX()+0.5-player.getX(), dz = pos.getZ()+0.5-player.getZ();
        return dx*dx+dz*dz <= STOP_DISTANCE_SQ && distance2(pos) <= 12.25;
    }

    double distance2(BlockPos base) {
        return player.distanceToSqr(base.getX() + .5, base.getY() + 1, base.getZ() + .5);
    }

    BlockPos findStart(Tuning.Mining options, RandomSource random, boolean manual) {
        var at = player.blockPosition();
        int max = options.distance().max(), min = options.distance().min();
        int extent = manual ? Math.max(max, options.manualDistance()) : max;
        var terrain = LoadedTerrain.window(level, at, extent + 1);
        if (manual) {
            var behind = at.relative(player.getDirection().getOpposite(), options.manualDistance());
            for (int dy : PREVIEW_HEIGHTS) {
                var candidate = behind.above(dy);
                if (audible(candidate) && valid(terrain, candidate)) return candidate;
            }
        }
        // Reservoir sampling avoids a large list and still finds rare valid starts.
        BlockPos chosen = null;
        int count = 0;
        for (var pos : BlockPos.betweenClosed(at.offset(-max, -3, -max), at.offset(max, 1, max))) {
            double d = distance2(pos);
            if (d < min * min || d > max * max || (manual && !audible(pos)) || !valid(terrain, pos)) continue;
            int weight = natural(terrain, pos) ? 3 : 1;
            count += weight;
            if (random.nextInt(count)<weight) chosen = pos.immutable();
        }
        if (chosen != null || !manual) return chosen;
        // A deck, snow layer or raised floor can leave the entire shallow slice exposed.
        // Probe four short lines below it. Keep both blocks hidden and within hearing range.
        var behind = player.getDirection().getOpposite();
        for (int depth = 4; depth <= 11; depth++) {
            for (int radius = Math.min(12, options.manualDistance()); radius >= 3; radius--) {
                var side = behind;
                for (int i = 0; i < 4; i++, side = side.getClockWise()) {
                    var base = at.relative(side, radius).below(depth);
                    double d = distance2(base);
                    if (d >= min * min && d <= max * max && audible(base) && valid(terrain, base)) return base;
                }
            }
        }
        return null;
    }

    private boolean audible(BlockPos base) {
        return player.getEyePosition().distanceToSqr(base.getX() + .5, base.getY() + .5, base.getZ() + .5) <= 13 * 13;
    }

    private record Node(BlockPos pos, BlockPos first, int length, double cost, double priority)
            implements Comparable<Node> {
        public int compareTo(Node other) { return Double.compare(priority,other.priority); }
    }

    // A bounded A* search returns only the first step. Replan each section
    // against live terrain. Never cross air or revisit a completed section.
    BlockPos nextColumn(BlockPos from, List<BlockPos> trail, int maxColumns) {
        var terrain = LoadedTerrain.window(level, player.blockPosition(), 15);
        var open = new PriorityQueue<Node>();
        var cost = new HashMap<BlockPos,Double>();
        // A non-positive cost closes completed and invalid cells without a second lookup table.
        for (var previous : trail) cost.put(previous, 0.0);
        int maxLength = Math.min(16, maxColumns - trail.size());
        open.add(new Node(from,null,0,0,0));
        cost.put(from,0.0);
        double startDistance = Math.sqrt(distance2(from));
        double farthest = Math.min(14, startDistance + 2);
        double closest = startDistance;
        BlockPos fallback = null;
        for (int visited=0; visited<128 && !open.isEmpty(); visited++) {
            var node = open.remove();
            if (node.cost > cost.get(node.pos)) continue;
            if (node.first != null && reached(node.pos)) return node.first;
            if (node.length >= maxLength) continue;
            for (var dir : Direction.Plane.HORIZONTAL) {
                var pos = node.pos.relative(dir);
                double nextCost = node.cost + 1;
                var previous = cost.get(pos);
                if (previous != null && previous <= nextCost) continue;
                double d = Math.sqrt(distance2(pos));
                if (d < 2 || d > farthest) continue;
                if (!valid(terrain, pos)) {
                    cost.put(pos, 0.0);
                    continue;
                }
                if (!natural(terrain, pos)) nextCost += 0.6;
                if (previous != null && previous <= nextCost) continue;
                var first = node.first == null ? pos : node.first;
                cost.put(pos,nextCost);
                open.add(new Node(pos,first,node.length+1,nextCost,nextCost+d));
                if (d < closest) { closest = d; fallback = first; }
            }
        }
        return fallback;
    }
}
