package com.mars.serversidehorror;

/** Only server-authored names and lines. Never reads player files or chat history. */
final class ScriptedVisitor {
    static boolean request(EventRun run) {
        var options = run.id.options(Tuning.Join.class);
        if (options.entries().isEmpty()) return run.fail("No configured visitors.");
        var guest = options.entries().get(run.random.nextInt(options.entries().size()));
        var lines = guest.messages();
        String text = !options.chat() || lines.isEmpty() ? null : lines.get(run.random.nextInt(lines.size()));
        return Visitors.KEY.of(run.player).enter(run, guest.name(), null, text == null ? null :
                ConfigLists.VISITORS.contains(guest) ? Text.tr(text) : text,
                run.manual() ? options.manualDelayTicks() : 0, 0);
    }
}
