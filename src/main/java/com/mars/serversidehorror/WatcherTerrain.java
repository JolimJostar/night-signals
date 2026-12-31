package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;

/** One synchronous search. Never keep chunks on a pending watcher or prime a new chunk. */
final class WatcherTerrain {
    private final ServerLevel level;
    private final LoadedTerrain terrain;
    private final int minX, minZ, stride;
    private final int[] surface;

    WatcherTerrain(ServerLevel level, BlockPos here, int radius) {
        this.level = level;
        terrain = LoadedTerrain.window(level, here, radius);
        minX = here.getX() - radius;
        minZ = here.getZ() - radius;
        stride = radius * 2 + 1;
        surface = new int[stride * stride];
        int n = 0;
        for (int z = minZ; z < minZ + stride; z++) for (int x = minX; x < minX + stride; x++) {
            var chunk = terrain.at(x, z);
            surface[n++] = chunk == null ? Integer.MIN_VALUE : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        }
    }

    boolean loadedTo(BlockPos start, BlockPos end, int margin) {
        return terrain.area(Math.min(start.getX(), end.getX()) - margin, Math.min(start.getZ(), end.getZ()) - margin,
                Math.max(start.getX(), end.getX()) + margin, Math.max(start.getZ(), end.getZ()) + margin);
    }

    int top(int x, int z) { return surface[(z - minZ) * stride + x - minX]; }

    boolean canStand(BlockPos feet) {
        var chunk = terrain.at(feet.getX(), feet.getZ());
        if (chunk == null || !level.getWorldBorder().isWithinBounds(feet)
                || !chunk.getBlockState(feet).isAir() || !chunk.getBlockState(feet.above()).isAir()) return false;
        var floor = feet.below();
        return chunk.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP);
    }

    boolean nearCover(BlockPos feet, int radius) {
        var probe = new BlockPos.MutableBlockPos();
        int y = feet.getY() + 1;
        for (int x = feet.getX() - radius; x <= feet.getX() + radius; x++)
            for (int z = feet.getZ() - radius; z <= feet.getZ() + radius; z++)
                if (top(x, z) >= y && terrain.at(x, z).getBlockState(probe.set(x, y, z)).isSolidRender()) return true;
        return false;
    }

    record Survey(HashSet<BlockPos> edges, List<BlockPos> doors) {}

    Survey collect(BlockPos here, int r, int verticalRange, boolean seekDoors) {
        var result = new HashSet<BlockPos>();
        List<BlockPos> doors = seekDoors ? new ArrayList<>() : List.of();
        var cursor = new BlockPos.MutableBlockPos();
        var wall = new BlockPos.MutableBlockPos();
        int ceiling = here.getY() + verticalRange + 1;
        int bottom = Math.max(level.getMinY(), here.getY() - verticalRange - 1);
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (dx * dx + dz * dz > (r + 1) * (r + 1)) continue;
            int x = here.getX() + dx, z = here.getZ() + dz;
            var chunk = terrain.at(x, z);
            if (chunk == null) continue;
            // WORLD_SURFACE includes every non-air block. Still scan below it for caves and ledges.
            int top = Math.min(ceiling, top(x, z));
            if (top < bottom) continue;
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
                if (seekDoors && floor.getBlock() instanceof DoorBlock
                        && Math.abs(y - here.getY()) <= verticalRange
                        && floor.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                        && !floor.getValue(DoorBlock.OPEN)) doors.add(new BlockPos(x, y, z));
                int gap = air;
                air = 0;
                if (gap < 2 || tallest < y + 2 || !floor.isFaceSturdy(level, cursor.set(x, y, z), Direction.UP)) continue;
                for (var side : Direction.Plane.HORIZONTAL) {
                    int wx = x + side.getStepX(), wz = z + side.getStepZ();
                    var neighbor = terrain.at(wx, wz);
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
        return new Survey(result, doors);
    }

    private boolean clearSide(BlockPos pos) {
        return terrain.at(pos.getX(), pos.getZ()) != null && WatcherPath.clear(level, pos) && WatcherPath.clear(level, pos.above());
    }
}
