package com.mars.serversidehorror;

import net.minecraft.resources.Identifier;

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
        if (!DungeonTemplate.safe(template.get(), options.entities())) return run.fail("Unsafe dungeon template.");
        var pos = DungeonSite.place(run, template.get(), options);
        if (pos == null)
            return run.fail("No empty dungeon site with an air gap nearby.");
        return ManualTravel.land(run, pos.getX() + 2.5, pos.getY() + 1, pos.getZ() + 2.5);
    }
}
