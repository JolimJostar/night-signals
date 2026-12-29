package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Search only loaded chunks. Inspect each origin once, with a hard cap on volume checks. */
final class Placement {
    private final ServerLevel level;
    private final ServerPlayer player;
    private final int width, height, depth;
    private final Integer floorY;
    private final boolean hidden;
    private int remaining;

    Placement(ServerPlayer player, StructureTemplate template, StructurePlaceSettings settings,
              Integer floorY, boolean hidden, int maxCandidates) {
        this.player = player;
        level = player.level();
        var box = template.getBoundingBox(settings, BlockPos.ZERO);
        width = box.getXSpan();
        depth = box.getZSpan();
        height = box.getYSpan();
        this.floorY = floorY;
        this.hidden = hidden;
        remaining = maxCandidates;
    }

    BlockPos find(int radius) {
        int x = player.getBlockX(), z = player.getBlockZ();
        int max = Math.min(radius, Settings.current().limits.maxRadius());
        for (int i = 0; i <= max && remaining > 0; i++) {
            int r = floorY != null ? i : max - i;
            if (r == 0) {
                var result = tryAt(x, z);
                if (result != null) return result;
                continue;
            }
            for (int d = -r; d <= r && remaining > 0; d++) {
                var result = tryAt(x + d, z + r);
                if (result == null) result = tryAt(x + d, z - r);
                if (result != null) return result;
            }
            for (int d = 1 - r; d < r && remaining > 0; d++) {
                var result = tryAt(x + r, z + d);
                if (result == null) result = tryAt(x - r, z + d);
                if (result != null) return result;
            }
        }
        return null;
    }

    private BlockPos tryAt(int x, int z) {
        int x1 = x + width - 1, z1 = z + depth - 1;
        if (remaining == 0 || !CommonClass.loadedArea(level, x, z, x1, z1)) return null;
        remaining--;
        int y = floorY != null ? floorY : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        var origin = new BlockPos(x, y, z);
        var end = new BlockPos(x1, y + height - 1, z1);
        if (!level.isInWorldBounds(origin) || !level.isInWorldBounds(end)
                || !level.getWorldBorder().isWithinBounds(origin) || !level.getWorldBorder().isWithinBounds(end))
            return null;
        if (hidden && (CommonClass.canSeeBlock(player, origin) || CommonClass.canSeeBlock(player, origin.above())))
            return null;
        var cursor = new BlockPos.MutableBlockPos();
        for (int xx = x; xx <= x1; xx++) for (int zz = z; zz <= z1; zz++) {
            if (floorY == null) {
                if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, xx, zz) != y) return null;
                cursor.set(xx, y - 1, zz);
                if (!level.getBlockState(cursor).isFaceSturdy(level, cursor, Direction.UP)) return null;
            }
            for (int yy = y; yy < y + height; yy++) {
                var block = level.getBlockState(cursor.set(xx, yy, zz));
                if (floorY != null ? !block.is(Blocks.DEEPSLATE) : !block.isAir()) return null;
            }
        }
        return TravelSafety.occupied(level, origin, end) ? null : origin;
    }
}
