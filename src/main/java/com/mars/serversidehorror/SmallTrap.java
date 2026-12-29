package com.mars.serversidehorror;

import net.minecraft.resources.Identifier;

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
        boolean preview = run.cause == EventCause.MANUAL;
        var pos = Placement.place(run, template.get(), preview ? options.manualRadius() : options.radius(),
                options.maxCandidates(), null, !preview, options.entities());
        if (pos == null)
            return run.fail("No suitable flat, clear surface nearby.");
        return run.success(Text.pick("Trap " + number + " placed at ", "Ловушка №" + number + " установлена в точке ") + pos.toShortString());
    }
}
