package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import static com.mars.serversidehorror.CommonClass.*;

/** Known offline profile or an explicitly supplied name. Replaying recorded chat is opt-in. */
final class TabJoin {
    private record Candidate(String name, UUID speaker) {
        // Two different historical accounts may resolve to the same display name. Stay silent then.
        Candidate merge(Candidate other) {
            return other.speaker.equals(speaker) ? this : new Candidate(name, null);
        }
    }

    static boolean request(EventRun run) {
        var options = run.id.options(Tuning.Join.class);
        var part = Visitors.KEY.of(run.player);
        var names = offlineNames(part, run.player);
        if (names.isEmpty() && run.manual()) {
            for (var entry : options.fallbackNames()) if (part.canVisit(entry)) names.add(new Candidate(entry, null));
        }
        if (names.isEmpty()) return run.fail("No offline player available.");
        var selected = names.get(run.random.nextInt(names.size()));
        java.util.function.Supplier<String> message = null;
        if (!run.manual() && selected.speaker() != null && options.chat() && replayEnabled() && Settings.current().capabilities.visitorMessages()
                && chanceOneIn(run.random, options.replayOneIn())) {
            // Do not keep a copy of a real message in a pending visit. A reset or opt-out
            // before delivery must also suppress delayed playback.
            var saved = run.player.level().getServer().overworld().getDataStorage().get(PlayerMemory.TYPE);
            if (saved != null && !saved.messages(selected.speaker()).isEmpty()) message = () -> {
                if (!replayEnabled()) return null;
                var history = saved.messages(selected.speaker());
                return history.isEmpty() ? null : history.get(run.random.nextInt(history.size()));
            };
        }
        return part.enter(run, selected.name(), message, 0, 0);
    }

    static boolean named(EventRun run, String name, int seconds) {
        if (seconds < 0 || seconds > 3600) return run.fail("Use a lifetime of 1 to 3600 seconds.");
        // Operator-supplied profiles never replay messages.
        return Visitors.KEY.of(run.player).enter(run, name, null, 0, seconds * 20);
    }

    private static List<Candidate> offlineNames(Visitors part, net.minecraft.server.level.ServerPlayer owner) {
        var server = owner.level().getServer();
        var names = new TreeMap<String, Candidate>(String.CASE_INSENSITIVE_ORDER);
        if (Settings.current().privacy.useRememberedSkins())
            for (var profile : ProfileStore.of(server).profiles().values())
                names.merge(profile.name(), new Candidate(profile.name(), profile.id()), Candidate::merge);
        for (var profile : Profiles.seenProfiles(server))
            names.merge(profile.name(), new Candidate(profile.name(), profile.id()), Candidate::merge);
        names.keySet().removeIf(name -> !part.canVisit(name));
        return new ArrayList<>(names.values());
    }
}
