package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Search only loaded chunks. Inspect each origin once, with a hard cap on volume checks. */
final class Placement {
    // Do not propagate shape changes to adjacent blocks or trigger observers during placement.
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;
    private final ServerLevel level;
    private final ServerPlayer player;
    private final int width, height, depth;
    private final Integer floorY;
    private final boolean hidden;
    private int remaining;

    static BlockPos place(EventRun run, StructureTemplate template, int radius, int maxCandidates,
                          Integer floorY, boolean hidden, boolean entities) {
        var settings = new StructurePlaceSettings().setKnownShape(true)
                .setFinalizeEntities(true).setIgnoreEntities(!entities);
        var placement = new Placement(run.player, template, settings, floorY, hidden, maxCandidates);
        var pos = placement.find(radius);
        if (pos == null) return null;
        // Constrain every write to the air volume just checked, including template block entities.
        settings.setBoundingBox(template.getBoundingBox(settings, pos));
        return template.placeInWorld(run.player.level(), pos, pos, settings, run.random, FLAGS) ? pos : null;
    }

    private Placement(ServerPlayer player, StructureTemplate template, StructurePlaceSettings settings,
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

    private BlockPos find(int radius) {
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
        if (remaining == 0 || !CommonClass.loadedArea(level, x - 1, z - 1, x1 + 1, z1 + 1)) return null;
        remaining--;
        int y = floorY != null ? floorY : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        var origin = new BlockPos(x, y, z);
        var end = new BlockPos(x1, y + height - 1, z1);
        if (!level.isInWorldBounds(origin) || !level.isInWorldBounds(end)
                || !level.getWorldBorder().isWithinBounds(origin) || !level.getWorldBorder().isWithinBounds(end))
            return null;
        if (hidden && (CommonClass.canSeeBlock(player, origin) || CommonClass.canSeeBlock(player, origin.above())))
            return null;
        if (!level.isEmptyBlock(origin)) return null;
        // Only a surface trap needs support. Keep pressure plates off machinery and explosives.
        if (floorY == null) {
            var below = new BlockPos.MutableBlockPos();
            for (int xx = x; xx <= x1; xx++) for (int zz = z; zz <= z1; zz++) {
                if (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, xx, zz) != y) return null;
                var ground = level.getBlockState(below.set(xx, y - 1, zz));
                if (!(ground.is(BlockTags.BASE_STONE_OVERWORLD) || ground.is(BlockTags.BASE_STONE_NETHER)
                        || ground.is(BlockTags.DIRT) || ground.is(BlockTags.SAND) || ground.is(Blocks.GRAVEL))
                        || !ground.isFaceSturdy(level, below, Direction.UP)) return null;
            }
        }
        // Material never proves ownership. Require air throughout, plus a gap on each exposed face.
        var first = origin.offset(-1, floorY == null ? 0 : -1, -1);
        for (var pos : BlockPos.betweenClosed(first, end.offset(1, 1, 1)))
            if (!level.isEmptyBlock(pos)) return null;
        return TravelSafety.occupied(level, origin, end) ? null : origin;
    }
}
