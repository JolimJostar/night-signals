package com.mars.serversidehorror;

/** The offline name selects appearance and remembered locations. Every TAB mimic uses the shared chat lists. */
final class TabJoin {
    static boolean request(EventRun run) {
        var options = run.id.options(Tuning.Join.class);
        var part = Visitors.KEY.of(run.player);
        var names = part.offlineNames();
        if (names.isEmpty() && run.manual()) {
            for (var entry : options.fallbackNames()) if (part.canVisit(entry)) names.add(entry);
        }
        if (names.isEmpty()) return run.fail("No offline player available.");
        var selected = names.get(run.random.nextInt(names.size()));
        return part.enter(run, selected, VisitorChat.create(run, VisitorChat.Mode.AUTO), null, 0, 0);
    }

    static boolean named(EventRun run, String name, int seconds, VisitorChat.Mode mode) {
        if (seconds < 0 || seconds > 3600) return run.fail("Use a lifetime of 1 to 3600 seconds.");
        return Visitors.KEY.of(run.player).enter(run, name, VisitorChat.create(run, mode), null, 0, seconds * 20);
    }
}
