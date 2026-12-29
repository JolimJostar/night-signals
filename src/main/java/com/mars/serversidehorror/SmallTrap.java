package com.mars.serversidehorror;

import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;

/** Place a selected runtime trap. Generation of the larger traps is a separate world hook. */
final class SmallTrap {
    static boolean request(EventRun run) {
        var templates = run.id.options(Tuning.Trap.class).templates();
        return !templates.isEmpty() ? request(run, templates.get(run.random.nextInt(templates.size())))
                : run.fail("No small traps enabled.");
    }

    static boolean request(EventRun run, int number) {
        var options = run.id.options(Tuning.Trap.class);
        if (!options.templates().contains(number)) return run.fail("Trap template disabled.");
        var level = run.player.level();
        var template = level.getServer().getStructureTemplateManager().get(
                Identifier.fromNamespaceAndPath(Constants.MOD_ID, "small_traps/trap_" + number));
        if (template.isEmpty()) return run.fail("Missing trap template.");
        var settings = new StructurePlaceSettings().setFinalizeEntities(true).setIgnoreEntities(!options.entities());
        boolean preview = run.cause == EventCause.MANUAL;
        var placement = new Placement(run.player, template.get(), settings, null, !preview, options.maxCandidates());
        var pos = placement.find(preview ? options.manualRadius() : options.radius());
        if (pos == null || !template.get().placeInWorld(level, pos, pos, settings, run.random, 3))
            return run.fail("No suitable flat, clear surface nearby.");
        return run.success("Trap " + number + " placed at " + pos.toShortString());
    }
}
