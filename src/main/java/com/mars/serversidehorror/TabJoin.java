package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** The offline name controls appearance only. Every TAB mimic uses the shared chat lists. */
final class TabJoin {
    static boolean request(EventRun run) {
        var options = run.id.options(Tuning.Join.class);
        var part = Visitors.KEY.of(run.player);
        var names = offlineNames(part, run.player);
        if (names.isEmpty() && run.manual()) {
            for (var entry : options.fallbackNames()) if (part.canVisit(entry)) names.add(entry);
        }
        if (names.isEmpty()) return run.fail("No offline player available.");
        var selected = names.get(run.random.nextInt(names.size()));
        return part.enter(run, selected, new VisitorChat(run), null, 0, 0);
    }

    static boolean named(EventRun run, String name, int seconds) {
        if (seconds < 0 || seconds > 3600) return run.fail("Use a lifetime of 1 to 3600 seconds.");
        return Visitors.KEY.of(run.player).enter(run, name, new VisitorChat(run), null, 0, seconds * 20);
    }

    private static List<String> offlineNames(Visitors part, net.minecraft.server.level.ServerPlayer owner) {
        var server = owner.level().getServer();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        if (Settings.current().privacy.useRememberedSkins())
            for (var profile : ProfileStore.of(server).profiles().values())
                names.add(profile.name());
        for (var profile : Profiles.seenProfiles(server))
            names.add(profile.name());
        names.removeIf(name -> !part.canVisit(name));
        return new ArrayList<>(names);
    }
}
