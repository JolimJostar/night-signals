package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Search loaded chunks only. Inspect each candidate at most once, with a hard cap on volume checks. */
final class DungeonSite {
    private final ServerLevel level;
    private final ServerPlayer player;
    private final int floorY;
    private int remaining;

    static BlockPos place(EventRun run, StructureTemplate template, Tuning.Dungeon options) {
        var site = new DungeonSite(run.player, options);
        var pos = site.find(options.radius());
        if (pos == null) return null;
        var settings = new StructurePlaceSettings().setKnownShape(true)
                .setFinalizeEntities(true).setIgnoreEntities(!options.entities());
        settings.setBoundingBox(template.getBoundingBox(settings, pos));
        return template.placeInWorld(site.level, pos, pos, settings, run.random, Placement.FLAGS) ? pos : null;
    }

    private DungeonSite(ServerPlayer player, Tuning.Dungeon options) {
        this.player = player;
        level = player.level();
        floorY = options.floorY();
        remaining = options.maxCandidates();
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
        int x1 = x + 4, z1 = z + 4;
        if (remaining == 0 || !LoadedTerrain.area(level, x - 1, z - 1, x1 + 1, z1 + 1)) return null;
        remaining--;
        var origin = new BlockPos(x, floorY, z);
        var end = new BlockPos(x1, floorY + 4, z1);
        if (!Placement.inBounds(level, origin) || !Placement.inBounds(level, end)) return null;
        if (!level.isEmptyBlock(origin)) return null;
        // Material never proves ownership. Require air throughout, plus a gap on each exposed face.
        var first = origin.offset(-1, -1, -1);
        for (var pos : BlockPos.betweenClosed(first, end.offset(1, 1, 1)))
            if (!level.isEmptyBlock(pos)) return null;
        return TravelSafety.occupied(level, origin, end) ? null : origin;
    }
}
