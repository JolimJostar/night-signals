package com.mars.serversidehorror;

import java.util.List;

import static com.mars.serversidehorror.EventId.*;

/** Each apparition gets a separate instance, including its own reveal and retry policy. */
record WatcherOptions(int radius, int minDistance, int verticalRange, int columns, int routeChecks,
                      double preferredDegrees, int focusTicks, double focusDegrees, int reactionTicks,
                      int flightRadius, double escapeSpeed, Range lifetime, int retries, int retryTicks,
                      int manualRetryTicks, int manualAttempts, boolean copyGear, boolean copyArmor, boolean copyHands,
                      List<String> excludedNames,
                      Weights reveals, int doorOneIn, double revealSpeed, int maxActive,
                      boolean hideNameTag, boolean randomOnline, boolean randomOffline, boolean selfFallback,
                      boolean useDoors, int doorHoldTicks, float doorVolume, int rememberSites, int avoidRepeatTicks) implements Tuning {
    static final WatcherOptions PASSING = new WatcherOptions(30, 12, 6, 128, 24, 12, 6, 15, 10,
            12, 8, new Range(80, 100), 3, 40, 0, 1, false, false, false, List.of(),
            new Weights(List.of(0, 1, 0)), 0, 1, 1, true, false, false, false, false, 4, 0, 4, 2400);

    // A brief, silent step from cover before the arrow. No door interaction.
    static final WatcherOptions ARCHER = new WatcherOptions(32, 20, 10, 96, 12, 18, 6, 15, 10,
            12, 8, new Range(80, 100), 0, 0, 0, 1, true, true, false, List.of(),
            new Weights(List.of(1, 0, 0)), 0, 1, 1, true, true, true, true, false, 4, 0, 0, 0);

    // One short step from cover, no doors, retries, random identity or fallback to the viewer.
    static final WatcherOptions GLIMPSE = new WatcherOptions(50, 20, 15, 96, 12, 18, 6, 15, 10,
            12, 8, new Range(40, 60), 0, 0, 0, 1, true, true, true, List.of(),
            new Weights(List.of(1, 0, 0)), 0, 1, 1, false, false, false, false, false, 4, 0, 0, 0);

    WatcherOptions(EventId id, ConfigReader r) {
        this(r.integer("radius", 50, 20, 64), r.integer("minDistance", 20, 20, 64),
                r.integer("verticalRange", 15, 1, 24), r.integer("columns", 96, 1, 256),
                r.integer("routeChecks", 12, 1, 48), r.decimal("preferredDegrees", 18, 0, 180),
                r.integer("focusTicks", 6, 1, 600), r.decimal("focusDegrees", 15, 1, 90),
                r.integer("reactionTicks", 10, 1, 600), r.integer("flightRadius", 12, 1, 19),
                r.decimal("escapeSpeed", 8, 0.5, 12), new Range(r, "LifetimeTicks", 600, 1200, 1, 72000),
                id.automatic() ? r.integer("retries", 3, 0, 20) : 0,
                id.automatic() ? r.integer("retryTicks", 80, 1, 72000) : 0,
                id == WATCHER ? r.integer("manualRetryTicks", 100, 1, 72000) : 0,
                id == WATCHER ? r.integer("manualAttempts", 0, 0, 10000) : 1,
                r.flag("copyGear", true), r.flag("copyArmor", true), r.flag("copyHands", true),
                r.matching("excludedNames", List.of(), ConfigReader.NAME, "expected a name"),
                new Weights(r.weights("reveals", 5, 3, 2)), r.odds("doorOneIn", 5),
                r.decimal("revealSpeed", 1, 0.25, 2), r.integer("maxActive", 4, 1, 32),
                r.flag("hideNameTag", id == WATCHER), id != COPY && r.flag("randomOnline", true),
                id != COPY && r.flag("randomOffline", true), id != COPY && r.flag("selfFallback", true),
                r.flag("useDoors", true), r.integer("doorHoldTicks", 4, 1, 1200), r.volume("doorVolume", 1),
                r.integer("rememberSites", 4, 0, 32), r.ticks("avoidRepeatTicks", 2400));
        r.require("minDistance", minDistance <= radius, "must not exceed radius");
    }

    boolean doorEntrance() { return useDoors && doorOneIn > 0; }

    @Override public String unavailable(Settings.Capabilities caps) {
        return reveals.sum() > 0 || doorEntrance() ? null : "All watcher entrances disabled.";
    }

    boolean excludes(String name) {
        if (name == null) return false;
        String normalized = name.startsWith(".") ? name.substring(1) : name;
        return excludedNames.stream().anyMatch(s -> s.equalsIgnoreCase(normalized) || s.equalsIgnoreCase(name));
    }
}
