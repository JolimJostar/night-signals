package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Search only loaded chunks. Inspect each origin once, with a hard cap on volume checks. */
final class Placement {
    // Do not propagate shape changes to adjacent blocks or trigger observers during placement.
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_ON_PLACE;
    private final ServerLevel level;
    private final ServerPlayer player;
    private final int width, height, depth;
    private final int floorY;
    private int remaining;

    static BlockPos place(EventRun run, StructureTemplate template, int radius, int maxCandidates,
                          int floorY, boolean entities) {
        var settings = new StructurePlaceSettings().setKnownShape(true)
                .setFinalizeEntities(true).setIgnoreEntities(!entities);
        var placement = new Placement(run.player, template, settings, floorY, maxCandidates);
        var pos = placement.find(radius);
        if (pos == null) return null;
        // Constrain every write to the air volume just checked, including template block entities.
        settings.setBoundingBox(template.getBoundingBox(settings, pos));
        return template.placeInWorld(run.player.level(), pos, pos, settings, run.random, FLAGS) ? pos : null;
    }

    private Placement(ServerPlayer player, StructureTemplate template, StructurePlaceSettings settings,
              int floorY, int maxCandidates) {
        this.player = player;
        level = player.level();
        var box = template.getBoundingBox(settings, BlockPos.ZERO);
        width = box.getXSpan();
        depth = box.getZSpan();
        height = box.getYSpan();
        this.floorY = floorY;
        remaining = maxCandidates;
    }

    private BlockPos find(int radius) {
        int x = player.getBlockX(), z = player.getBlockZ();
        int max = Math.min(radius, Settings.current().limits.maxRadius());
        for (int r = 0; r <= max && remaining > 0; r++) {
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
        var origin = new BlockPos(x, floorY, z);
        var end = new BlockPos(x1, floorY + height - 1, z1);
        if (!level.isInWorldBounds(origin) || !level.isInWorldBounds(end)
                || !level.getWorldBorder().isWithinBounds(origin) || !level.getWorldBorder().isWithinBounds(end))
            return null;
        if (!level.isEmptyBlock(origin)) return null;
        // Material never proves ownership. Require air throughout, plus a gap on each exposed face.
        var first = origin.offset(-1, -1, -1);
        for (var pos : BlockPos.betweenClosed(first, end.offset(1, 1, 1)))
            if (!level.isEmptyBlock(pos)) return null;
        return TravelSafety.occupied(level, origin, end) ? null : origin;
    }
}
