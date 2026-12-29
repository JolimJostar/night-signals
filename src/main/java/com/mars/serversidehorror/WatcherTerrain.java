package com.mars.serversidehorror;

import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** One synchronous search. Never keep chunks on a pending watcher or prime a new chunk. */
final class WatcherTerrain {
    private final ServerLevel level;
    private final int x0, z0, width;
    private final LevelChunk[] chunks;
    private final int minX, minZ, stride;
    private final int[] surface;

    WatcherTerrain(ServerLevel level, BlockPos here, int radius) {
        this.level = level;
        x0 = (here.getX() - radius) >> 4;
        z0 = (here.getZ() - radius) >> 4;
        width = ((here.getX() + radius) >> 4) - x0 + 1;
        int depth = ((here.getZ() + radius) >> 4) - z0 + 1;
        chunks = new LevelChunk[depth * width];
        var source = level.getChunkSource();
        for (int z = 0; z < depth; z++) for (int x = 0; x < width; x++)
            chunks[z * width + x] = source.getChunkNow(x + x0, z + z0);
        minX = here.getX() - radius;
        minZ = here.getZ() - radius;
        stride = radius * 2 + 1;
        surface = new int[stride * stride];
        int n = 0;
        for (int z = minZ; z < minZ + stride; z++) for (int x = minX; x < minX + stride; x++) {
            var chunk = chunk(x, z);
            surface[n++] = chunk == null ? Integer.MIN_VALUE : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        }
    }

    private LevelChunk chunk(int x, int z) {
        return chunks[((z >> 4) - z0) * width + (x >> 4) - x0];
    }

    boolean loadedTo(BlockPos start, BlockPos end, int margin) {
        int left = (Math.min(start.getX(), end.getX()) - margin) >> 4;
        int back = (Math.min(start.getZ(), end.getZ()) - margin) >> 4;
        int right = (Math.max(start.getX(), end.getX()) + margin) >> 4;
        int front = (Math.max(start.getZ(), end.getZ()) + margin) >> 4;
        if (left < x0 || back < z0 || right >= x0 + width || front >= z0 + chunks.length / width) return false;
        for (int z = back; z <= front; z++) for (int x = left; x <= right; x++)
            if (chunks[(z - z0) * width + x - x0] == null) return false;
        return true;
    }

    int top(int x, int z) { return surface[(z - minZ) * stride + x - minX]; }

    boolean nearCover(BlockPos feet, int radius) {
        var probe = new BlockPos.MutableBlockPos();
        int y = feet.getY() + 1;
        for (int x = feet.getX() - radius; x <= feet.getX() + radius; x++)
            for (int z = feet.getZ() - radius; z <= feet.getZ() + radius; z++)
                if (top(x, z) >= y && chunk(x, z).getBlockState(probe.set(x, y, z)).isSolidRender()) return true;
        return false;
    }

    HashSet<BlockPos> collect(BlockPos here, int r, WatcherOptions options, List<BlockPos> doors) {
        var result = new HashSet<BlockPos>();
        var cursor = new BlockPos.MutableBlockPos();
        var wall = new BlockPos.MutableBlockPos();
        int ceiling = here.getY() + options.verticalRange() + 1;
        int bottom = Math.max(level.getMinY(), here.getY() - options.verticalRange() - 1);
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (dx * dx + dz * dz > (r + 1) * (r + 1)) continue;
            int x = here.getX() + dx, z = here.getZ() + dz;
            var chunk = chunk(x, z);
            if (chunk == null) continue;
            // WORLD_SURFACE includes every non-air block. Still scan below it for caves and ledges.
            int top = Math.min(ceiling, top(x, z));
            int air = ceiling - top;
            int tallest = Math.max(Math.max(top(x - 1, z), top(x + 1, z)), Math.max(top(x, z - 1), top(x, z + 1)));
            net.minecraft.world.level.chunk.LevelChunkSection section = null;
            for (int y = top; y >= bottom; y--) {
                if (section == null || (y & 15) == 15) {
                    section = chunk.getSection(level.getSectionIndex(y));
                    if (section.hasOnlyAir()) {
                        air += (y & 15) + 1;
                        y &= ~15;
                        continue;
                    }
                }
                var floor = section.getBlockState(x & 15, y & 15, z & 15);
                if (floor.isAir()) { air++; continue; }
                if (options.doorEntrance() && floor.getBlock() instanceof DoorBlock
                        && Math.abs(y - here.getY()) <= options.verticalRange()
                        && floor.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                        && !floor.getValue(DoorBlock.OPEN)) doors.add(new BlockPos(x, y, z));
                int gap = air;
                air = 0;
                if (gap < 2 || tallest < y + 2 || !floor.isFaceSturdy(level, cursor.set(x, y, z), Direction.UP)) continue;
                for (var side : Direction.Plane.HORIZONTAL) {
                    int wx = x + side.getStepX(), wz = z + side.getStepZ();
                    var neighbor = chunk(wx, wz);
                    if (neighbor == null || top(wx, wz) < y + 2) continue;
                    wall.set(wx, y + 1, wz);
                    if (!neighbor.getBlockState(wall).isSolidRender() || !neighbor.getBlockState(wall.above()).isSolidRender())
                        continue;
                    if (clearSide(wall.relative(side.getClockWise())) || clearSide(wall.relative(side.getCounterClockWise()))) {
                        var column = new BlockPos(x, here.getY(), z);
                        result.add(column);
                        result.add(column.relative(side.getClockWise()));
                        result.add(column.relative(side.getCounterClockWise()));
                    }
                }
            }
        }
        return result;
    }

    private boolean clearSide(BlockPos pos) {
        return chunk(pos.getX(), pos.getZ()) != null && WatcherPath.clear(level, pos) && WatcherPath.clear(level, pos.above());
    }
}
