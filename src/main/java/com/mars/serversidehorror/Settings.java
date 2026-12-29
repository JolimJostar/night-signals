package com.mars.serversidehorror;

import com.google.gson.JsonObject;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.mars.serversidehorror.EventId.*;

/** One immutable startup snapshot. No file IO, reflection or JSON in the event loop. */
final class Settings {
    static final int VERSION = 2;
    static final int DAY = 24_000;
    private static volatile Settings current = new Settings(new ConfigReader(new JsonObject()));

    static Settings current() { return current; }
    static void install(Settings next) { current = java.util.Objects.requireNonNull(next); }

    final boolean enabled, natural, manual, legacyCommands, legacy;
    final int graceDays;
    final DimensionFilter naturalDimensions;
    final Capabilities capabilities;
    final EscalationRules escalation;
    final Privacy privacy;
    final Limits limits;
    private final Map<Family, Boolean> families;
    private final Map<EventId, Rule> events;

    record DimensionFilter(Set<String> include, Set<String> exclude) {
        DimensionFilter(ConfigReader r) {
            this(dimensions(r, "include"), dimensions(r, "exclude"));
        }

        boolean allows(String dimension) {
            return !exclude.contains(dimension) && (include.isEmpty() || include.contains(dimension));
        }
    }

    private static Set<String> dimensions(ConfigReader r, String key) {
        return Set.copyOf(r.matching(key, List.of(), ConfigReader.ID, "expected a dimension ID such as minecraft:overworld"));
    }

    record Capabilities(boolean worldEdits, boolean hazards, boolean travel, boolean sharedTime,
                        boolean structures, boolean privateSounds, boolean sprints, boolean visitorMessages) {
        Capabilities(ConfigReader r) {
            this(r.flag("worldEdits", true), r.flag("hazards", true), r.flag("travel", true),
                    r.flag("sharedTime", true), r.flag("structures", true), r.flag("privateSounds", true),
                    r.flag("sprints", true), r.flag("visitorMessages", true));
        }
    }

    record EscalationRules(boolean enabled, boolean graceEnabled, int graceSeconds, int minDelayTicks,
                           int maxDelayTicks, int maxWaitTicks, int previewDelayTicks) {
        EscalationRules(ConfigReader r) {
            this(r.flag("enabled", true), r.flag("graceEnabled", true), r.integer("graceSeconds", 300, 0, 86400),
                    r.ticks("minDelayTicks", 240), r.ticks("maxDelayTicks", 500),
                    r.integer("maxWaitTicks", 1200, 1, 72_000), r.ticks("previewDelayTicks", 240));
            r.require("maxDelayTicks", maxDelayTicks >= minDelayTicks, "must be at least minDelayTicks");
        }
    }

    record Privacy(boolean recordChat, int historyLimit, boolean rememberLocations,
                   boolean rememberLogins, boolean rememberSkins,
                   boolean readPlayerFiles, boolean resolveTextures, boolean useRememberedSkins) {
        Privacy(ConfigReader r) {
            this(r.flag("recordChat", true), r.integer("historyLimit", 50, 1, 4096),
                    r.flag("rememberLocations", true), r.flag("rememberLogins", true),
                    r.flag("rememberSkins", true), r.flag("readPlayerFiles", true), r.flag("resolveTextures", true),
                    r.flag("useRememberedSkins", true));
            r.flag("replayChat", false); // Accept old config files without enabling chat replay.
        }
    }

    record Limits(int scanBlocksPerTick, int scanBlocksPerServerTick, int scanRaysPerTick, int scanRaysPerServerTick,
                  int maxRadius, int maxQueuedEdits,
                  int watcherSearchesPerTick, int scanTimeoutTicks) {
        Limits(ConfigReader r) {
            this(r.integer("scanBlocksPerTick", 8192, 256, 131072),
                    r.integer("scanBlocksPerServerTick", 65536, 256, 1048576),
                    r.integer("scanRaysPerTick", 256, 6, 65536),
                    r.integer("scanRaysPerServerTick", 2048, 6, 262144),
                    r.integer("maxRadius", 128, 1, 256), r.integer("maxQueuedEdits", 256, 1, 4096),
                    r.integer("watcherSearchesPerTick", 4, 1, 64), r.integer("scanTimeoutTicks", 7200, 1, 72000));
        }
    }

    record Rule(boolean enabled, boolean manual, boolean selfCommand, boolean operatorCommand,
                boolean natural, int oneIn, boolean worldGrace, boolean followUp, int followUpWeight,
                boolean startsEscalation, boolean personalGrace,
                int cooldownSeconds, Set<String> dimensions, Set<String> excludedDimensions, Tuning tuning) {
        static Rule read(EventId id, ConfigReader r) {
            boolean player = id.personal() || id == LONG_NIGHT;
            boolean active = !id.retired();
            return new Rule(r.flag("enabled", active),
                    id.supportsManual() && r.flag("manual", active),
                    id.command != null && (id.operator == null || r.flag("selfCommand", active)),
                    id.operator != null && (id.command == null || r.flag("operatorCommand", active)),
                    id.automatic() && r.flag("natural", id.defaultNatural()),
                    id.oneIn > 0 ? r.odds("oneIn", id.oneIn) : 0,
                    id.automatic() && r.flag("worldGrace", id != OLD_VILLAGES && id != STRUCTURE_MARKERS),
                    id.follows() && r.flag("followUp", true),
                    id.follows() ? r.integer("followUpWeight", 1, 0, 1_000_000) : 0,
                    id.opens() && r.flag("startsEscalation", active),
                    player && id.automatic() && r.flag("personalGrace", active),
                    id.personal() && id.automatic() ? r.integer("cooldownSeconds", id == STUCK_DOOR ? 1800 : 0, 0, 86400) : 0,
                    Settings.dimensions(r, "dimensions"), Settings.dimensions(r, "excludedDimensions"),
                    Tuning.read(id, r));
        }

        boolean in(String dimension) {
            return !excludedDimensions.contains(dimension) && (dimensions.isEmpty() || dimensions.contains(dimension));
        }
    }

    Settings(ConfigReader r) { this(r, false); }

    Settings(ConfigReader r, boolean legacy) {
        this.legacy = legacy;
        r.integer("schemaVersion", VERSION, VERSION, VERSION);
        enabled = r.flag("enabled", true);
        natural = r.flag("natural", true);
        manual = r.flag("manual", true);
        legacyCommands = r.flag("legacyCommands", true);
        graceDays = r.integer("graceDays", 3, -1, Integer.MAX_VALUE);
        naturalDimensions = new DimensionFilter(r.group("naturalDimensions"));
        capabilities = new Capabilities(r.group("capabilities"));
        escalation = new EscalationRules(r.group("escalation"));
        privacy = new Privacy(r.group("privacy"));
        limits = new Limits(r.group("limits"));
        var familyKeys = r.group("families");
        var familyMap = new EnumMap<Family, Boolean>(Family.class);
        for (var family : Family.values())
            familyMap.put(family, familyKeys.flag(family.name().toLowerCase(Locale.ROOT), true));
        families = Map.copyOf(familyMap);
        var eventKeys = r.group("events");
        var eventMap = new EnumMap<EventId, Rule>(EventId.class);
        for (var id : ALL) eventMap.put(id, Rule.read(id, eventKeys.group(id.key)));
        events = java.util.Collections.unmodifiableMap(eventMap);
        r.checkKeys();
    }

    boolean family(Family family) { return families.get(family); }
    Rule rule(EventId id) { return events.get(id); }
    boolean graceOver(long gameTime) { return graceDays < 0 || gameTime > graceDays * (long) DAY; }
}
