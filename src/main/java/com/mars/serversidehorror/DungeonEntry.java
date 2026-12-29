package com.mars.serversidehorror;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

final class DungeonEntry {
    static boolean request(EventRun run) {
        var player = run.player;
        if (!TravelSafety.ready(player)) return run.fail("Stand up and dismount before travelling.");
        var level = player.level();
        if (level != level.getServer().overworld()) return run.fail("Run this in the Overworld.");
        var options = run.id.options(Tuning.Dungeon.class);
        var template = level.getServer().getStructureTemplateManager().get(
                Identifier.fromNamespaceAndPath(Constants.MOD_ID, "rejoin_dungeon"));
        if (template.isEmpty()) return run.fail("Missing dungeon template.");
        var settings = new StructurePlaceSettings().setFinalizeEntities(true).setIgnoreEntities(!options.entities());
        var placement = new Placement(player, template.get(), settings, options.floorY(), false, options.maxCandidates());
        var pos = placement.find(options.radius());
        if (pos == null || !template.get().placeInWorld(level, pos, pos, settings, run.random, 3))
            return run.fail("No suitable deepslate volume nearby.");
        return ManualTravel.land(run, pos.getX() + 2.5, pos.getY() + 1, pos.getZ() + 2.5);
    }
}
