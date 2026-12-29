package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import static com.mars.serversidehorror.CommonClass.*;

/** Known offline profile or an explicitly supplied name. Recorded chat is always opt-in. */
final class TabJoin {
    static boolean request(EventRun run) {
        var options = run.id.options(Tuning.Join.class);
        var part = Visitors.KEY.of(run.player);
        var names = offlineNames(part, run.player);
        if (names.isEmpty() && run.manual()) {
            for (var entry : options.fallbackNames()) if (part.canVisit(entry)) names.add(entry);
        }
        if (names.isEmpty()) return run.fail("No offline player available.");
        var name = names.get(run.random.nextInt(names.size()));
        java.util.function.Supplier<String> message = null;
        if (!run.manual() && options.chat() && replayEnabled() && Settings.current().capabilities.visitorMessages()
                && chanceOneIn(run.random, options.replayOneIn())) {
            // Do not keep a copy of a real message in a pending visit. A reset or opt-out
            // before delivery must also suppress delayed playback.
            var saved = run.player.level().getServer().overworld().getDataStorage().get(SavedDataHorror.TYPE);
            if (saved != null && !saved.getPlayerMessages().isEmpty()) message = () -> {
                if (!replayEnabled()) return null;
                var history = saved.getPlayerMessages();
                int count = Math.min(history.size(), Settings.current().privacy.historyLimit());
                return count == 0 ? null : history.get(history.size() - count + run.random.nextInt(count));
            };
        }
        return part.enter(run, name, message, 0, 0);
    }

    static boolean named(EventRun run, String name, int seconds) {
        if (seconds < 0 || seconds > 3600) return run.fail("Use a lifetime of 1 to 3600 seconds.");
        // Operator-supplied profiles never replay messages.
        return Visitors.KEY.of(run.player).enter(run, name, null, 0, seconds * 20);
    }

    private static List<String> offlineNames(Visitors part, net.minecraft.server.level.ServerPlayer owner) {
        var server = owner.level().getServer();
        var names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        if (Settings.current().privacy.useRememberedSkins()) names.addAll(ProfileStore.of(server).knownNames());
        names.addAll(Profiles.getSeenPlayers(server));
        names.removeIf(name -> !part.canVisit(name));
        return new ArrayList<>(names);
    }
}
