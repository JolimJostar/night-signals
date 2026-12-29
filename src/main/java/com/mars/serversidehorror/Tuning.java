package com.mars.serversidehorror;

import java.util.List;
import java.util.function.IntUnaryOperator;

import static com.mars.serversidehorror.EventId.*;

/** Typed, event-owned options. A shared record describes a shape, never shared values or state. */
interface Tuning {
    /** Static vetoes for an empty or entirely muted module, shared by scheduling and diagnostics. */
    default String unavailable(Settings.Capabilities caps) { return null; }

    static Tuning read(EventId id, ConfigReader rule) {
        if (id == PREVIEW || id == OLD_VILLAGES) return None.INSTANCE;
        var r = rule.group("tuning");
        return switch (id) {
            case STEPS -> new Steps(r);
            case MINING -> new Mining(r);
            case MIMIC -> new Mimic(r);
            case WATCHER, STARER, RANDOM_STARER, COPY -> new WatcherOptions(id, r);
            case CHEST -> new Chest(r);
            case DOOR_REOPEN -> new Reopen(r);
            case DOOR_UNLOAD -> new Unload(r);
            case STUCK_DOOR -> new Stuck(r);
            case TAB_JOIN, VISITOR -> new Join(id, r);
            case VOID_LOOP, WRONG_DIMENSION, RECONNECT, OTHER_YOU, LAST_MESSAGE -> new Chain(id, r);
            case JUMPSCARE -> new Scare(r);
            case LIGHTNING -> new Bolt(r);
            case STARE -> new Stare(r);
            case SPLASH -> new Splash(r);
            case BREAK_TORCHES, REPLACE_TORCHES -> new Torches(id, r);
            case LEAVES -> new Leaves(r);
            case SIGN, HEAD, SELF_HEAD, RANDOM_HEAD -> Decoration.read(id, r);
            case FIRE -> new Fire(r);
            case DUNGEON -> new Dungeon(r);
            case BEDROCK -> new Bedrock(r);
            case LEGACY_SOUND -> new Sounds(r);
            case LONG_NIGHT -> new Night(r);
            case BACKROOMS -> new Travel(r);
            case STRUCTURE_MARKERS -> new Markers(r);
            case PREVIEW, OLD_VILLAGES -> throw new AssertionError();
        };
    }

    enum None implements Tuning { INSTANCE }

    record Range(int min, int max) {
        Range(ConfigReader r, String field, int low, int high, int minValue, int maxValue) {
            this(r.integer("min" + field, low, minValue, maxValue),
                    r.integer("max" + field, high, minValue, maxValue));
            r.require("max" + field, max >= min, "must be at least min" + field);
        }
        int roll(IntUnaryOperator random) { return min == max ? min : min + random.applyAsInt(max - min + 1); }
    }

    /** Zero disables a branch. All zero means no outcome. */
    record Weights(List<Integer> values, int sum) {
        Weights(List<Integer> values) { this(values, values.stream().mapToInt(Integer::intValue).sum()); }
        int roll(IntUnaryOperator random) { return sum == 0 ? -1 : select(random.applyAsInt(sum)); }
        int select(int ticket) {
            for (int i = 0; i < values.size(); i++) if ((ticket -= values.get(i)) < 0) return i;
            return -1;
        }
    }

    record Stare(int radius, int minMobs, Range duration, int followingGazePercent) implements Tuning {
        Stare(ConfigReader r) {
            this(r.integer("radius", 32, 1, 64), r.integer("minMobs", 3, 1, 64),
                    new Range(r, "StareTicks", 120, 240, 20, 1200),
                    r.integer("followingGazePercent", 10, 0, 100));
        }
    }

    record Sprint(boolean enabled, int distance, int strides, double blocksPerSecond,
                  float volume, float pitch, float pitchVariation) {
        boolean allowed(Settings.Capabilities caps) { return enabled && caps.sprints() && volume > 0; }
        boolean allowed() { return allowed(Settings.current().capabilities); }
        Sprint(ConfigReader r) {
            this(r.flag("enabled", true), r.integer("distance", 8, 1, 24),
                    r.integer("strides", 6, 1, 24), r.decimal("blocksPerSecond", 5.612, 0.25, 20),
                    r.volume("volume", 1.5), r.pitch("pitch", 1), (float)r.decimal("pitchVariation", 0.06, 0, 0.5));
            r.require("strides", strides <= distance, "must not exceed distance");
        }
    }

    record Steps(int intervalTicks, Range pause, Range length, int searchRadius, int attempts,
                 int manualLength, boolean walk, float volume, float pitch, Sprint sprint) implements Tuning {
        @Override public String unavailable(Settings.Capabilities caps) {
            return walk && volume > 0 || sprint.allowed(caps) ? null : "Walk and sprint disabled.";
        }
        Steps(ConfigReader r) {
            this(r.integer("intervalTicks", 8, 1, 1200), new Range(r, "PauseTicks", 100, 200, 0, 72000),
                    new Range(r, "Length", 4, 9, 2, 32), r.integer("searchRadius", 10, 2, 32),
                    r.integer("attempts", 48, 1, 256), r.integer("manualLength", 7, 1, 24),
                    r.flag("walk", true), r.volume("volume", 1.35), r.pitch("pitch", 1), new Sprint(r.group("sprint")));
        }
    }

    record Mining(boolean avoidDaylight, Range distance, int manualDistance, int maxColumns, int watchTicks,
                  double watchDegrees, double approach, Weights investigate, Weights interrupt, Weights endings,
                  Range pause, Range torchDelay, int torchTicks, int retreatSteps, int retreatIntervalTicks,
                  int timeoutTicks, float volume, float pitch, Range gap, int hitIntervalTicks, Sprint sprint,
                  float pitchVariation, int digRange, double digAlignment, int retreatDelayTicks,
                  float retreatVolume, float torchVolume, float hitVolume, float breakVolume) implements Tuning {
        @Override public String unavailable(Settings.Capabilities caps) {
            boolean canInterrupt = digRange > 0 && digAlignment < 1;
            boolean torch = torchTicks > 0 && (endings.values().get(1) > 0 || canInterrupt && interrupt.values().get(2) > 0);
            boolean rush = sprint.allowed(caps) && (endings.values().get(3) > 0 || canInterrupt && interrupt.values().get(3) > 0);
            boolean retreat = retreatSteps > 0 && retreatVolume > 0
                    && (endings.values().get(2) > 0 || canInterrupt && interrupt.values().get(1) > 0);
            return volume > 0 && (hitVolume > 0 || breakVolume > 0 || retreat) || torch || rush
                    ? null : "No mining output enabled.";
        }
        Mining(ConfigReader r) {
            this(r.flag("avoidDaylight", true), new Range(r, "Distance", 6, 12, 3, 24),
                    r.integer("manualDistance", 7, 3, 24), r.integer("maxColumns", 18, 1, 64),
                    r.integer("watchTicks", 10, 1, 1200), r.decimal("watchDegrees", 30, 1, 90),
                    r.decimal("approach", 1.5, 0.1, 12), new Weights(r.weights("investigate", 35, 30, 25, 10)),
                    new Weights(r.weights("interrupt", 50, 25, 15, 10)), new Weights(r.weights("endings", 55, 25, 15, 5)),
                    new Range(r, "PauseTicks", 80, 180, 1, 72000),
                    new Range(r, "TorchDelayTicks", 8, 16, 1, 1200), r.ticks("torchTicks", 600),
                    r.integer("retreatSteps", 5, 0, 64), r.integer("retreatIntervalTicks", 8, 1, 1200),
                    r.integer("timeoutTicks", 3600, 1, 72000), r.volume("volume", 1), r.pitch("pitch", 1),
                    new Range(r, "GapTicks", 2, 4, 1, 1200), r.integer("hitIntervalTicks", 4, 1, 1200),
                    new Sprint(r.group("sprint")), (float)r.decimal("pitchVariation", 0.05, 0, 0.5),
                    r.integer("digRange", 6, 0, 16), r.decimal("digAlignment", 0.85, 0, 1),
                    r.integer("retreatDelayTicks", 4, 1, 1200), r.volume("retreatVolume", 1.35),
                    r.volume("torchVolume", 1), r.volume("hitVolume", 1), r.volume("breakVolume", 1));
        }
    }

    record Mimic(int delayedTicks, Range learning, Range close, int investigateTicks, int lookTicks, int snapTicks,
                 double snapDegrees, double approach, Weights response, int stopTicks, boolean lastStep, boolean shriek,
                 float volume, float pitch, float shriekVolume, int timeoutTicks, Range lagHalfTicks,
                 Range freeze, Range discovery, Range stopDelay, Range shriekDelay,
                 double initialDistance, double learningDistance, double closeDistance, double matchedDistance,
                 double skipProbability, double jitterProbability, double lookAlignment, int snapSettleTicks,
                 float shriekPitch) implements Tuning {
        @Override public String unavailable(Settings.Capabilities caps) {
            return volume > 0 || shriek && shriekVolume > 0 ? null : "Mimic muted.";
        }
        Mimic(ConfigReader r) {
            this(r.ticks("delayedTicks", 300), new Range(r, "LearningTicks", 150, 200, 0, 72000),
                    new Range(r, "CloseTicks", 100, 150, 0, 72000), r.ticks("investigateTicks", 80),
                    r.integer("lookTicks", 6, 1, 600), r.integer("snapTicks", 3, 1, 600),
                    r.decimal("snapDegrees", 30, 0, 180), r.decimal("approach", 1.5, 0.1, 12),
                    new Weights(r.weights("response", 9, 4)), r.integer("stopTicks", 2, 1, 100),
                    r.flag("lastStep", true), r.flag("shriek", true), r.volume("volume", 1.35),
                    r.pitch("pitch", 1), r.volume("shriekVolume", 1), r.integer("timeoutTicks", 3600, 1, 72000),
                    new Range(r, "LagHalfTicks", 7, 12, 1, 200), new Range(r, "FreezeTicks", 20, 50, 0, 1200),
                    new Range(r, "DiscoveryTicks", 50, 100, 0, 1200), new Range(r, "StopDelayTicks", 1, 4, 1, 1200),
                    new Range(r, "ShriekDelayTicks", 2, 3, 1, 1200), r.decimal("initialDistance", 7, 0.5, 16),
                    r.decimal("learningDistance", 5, 0.5, 16), r.decimal("closeDistance", 2.5, 0.5, 16),
                    r.decimal("matchedDistance", 1.5, 0.5, 16), r.decimal("skipProbability", 0.02, 0, 1),
                    r.decimal("jitterProbability", 0.04, 0, 1), r.decimal("lookAlignment", 0.85, 0, 1),
                    r.integer("snapSettleTicks", 2, 0, 1200), r.pitch("shriekPitch", 1));
            r.require("jitterProbability", skipProbability + jitterProbability <= 1,
                    "sum with skipProbability must be at most 1");
        }
    }

    record Chest(int range, int waitTicks, int openTicks, float volume, float pitch,
                 boolean openSound, boolean closeSound) implements Tuning {
        Chest(ConfigReader r) {
            this(r.integer("range", 6, 1, 12), r.ticks("waitTicks", 100), r.integer("openTicks", 30, 1, 1200),
                    r.volume("volume", 0.5), r.pitch("pitch", 1), r.flag("openSound", true), r.flag("closeSound", true));
        }
    }

    record Reopen(int range, Range delay, int manualDelayTicks, float reminderVolume, List<String> materials) implements Tuning {
        Reopen(ConfigReader r) {
            this(r.integer("range", 24, 1, 64), new Range(r, "DelayTicks", 240, 800, 1, 72000),
                    r.integer("manualDelayTicks", 40, 1, 72000), r.volume("reminderVolume", 2),
                    r.matching("materials", List.of(), ConfigReader.ID, "expected a door block ID"));
        }
    }

    record Unload(List<String> materials) implements Tuning {
        Unload(ConfigReader r) {
            this(r.matching("materials", List.of(), ConfigReader.ID, "expected a door block ID"));
        }
    }

    record Stuck(int durationTicks, int armTicks, List<Integer> knockTicks, float volume, boolean doubleDoors,
                 List<String> materials, float pitch, float alternatePitch) implements Tuning {
        static final List<String> OPAQUE = List.of("spruce", "dark_oak", "birch", "mangrove", "pale_oak", "crimson", "warped");
        @Override public String unavailable(Settings.Capabilities caps) {
            return materials.isEmpty() ? "No door materials enabled." : null;
        }
        Stuck(ConfigReader r) {
            this(r.integer("durationTicks", 42, 1, 600), r.integer("armTicks", 600, 1, 72000),
                    r.integers("knockTicks", List.of(20, 27, 35), 1, 599, 64), r.volume("volume", 0.58),
                    r.flag("doubleDoors", true), r.choices("materials", OPAQUE),
                    r.pitch("pitch", 1.10), r.pitch("alternatePitch", 1.001));
        }
    }

    record Guest(String name, List<String> messages) {}

    record Chain(int speed, int greetingPercent) implements Tuning {
        Chain(EventId id, ConfigReader r) {
            this(r.integer("speed", 1, 1, 4), id == VOID_LOOP ? r.integer("greetingPercent", 40, 0, 100) : 0);
        }
    }

    record Speech(int silent, int greeting, int question, int sleep, int reaction, int goodbye,
                  Range questionDelay, Range reactionDelay, Range goodbyeDelay) {
        Speech(ConfigReader r) {
            this(r.integer("silentPercent", 35, 0, 100), r.integer("greetingPercent", 65, 0, 100),
                    r.integer("questionPercent", 25, 0, 100), r.integer("sleepPercent", 40, 0, 100),
                    r.integer("reactionPercent", 30, 0, 100), r.integer("goodbyePercent", 20, 0, 100),
                    new Range(r, "QuestionTicks", 300, 1800, 1, 72000),
                    new Range(r, "ReactionTicks", 40, 160, 1, 72000),
                    new Range(r, "GoodbyeTicks", 40, 160, 1, 72000));
        }
    }

    record Join(EventId source, List<Guest> entries, List<String> fallbackNames, Range lifetime, int maxVisitors,
                Range messageDelay, int manualDelayTicks,
                boolean chat, boolean announceJoin, boolean announceLeave, int learnedOneIn, Speech speech) implements Tuning {
        @Override public String unavailable(Settings.Capabilities caps) {
            return source == VISITOR && entries.isEmpty() ? "No scripted visitors configured." : null;
        }
        Join(EventId id, ConfigReader r) {
            this(id, id == VISITOR ? r.guests("entries", ConfigLists.VISITORS) : List.of(),
                    id == TAB_JOIN ? r.matching("fallbackNames", List.of("Projekt_M", "MarsThePlanet_"),
                            ConfigReader.NAME, "expected a name") : List.of(),
                    new Range(r, "LifetimeTicks", 600, 59999, 2, 72000),
                    r.integer("maxVisitors", 16, 1, 128), new Range(r, "MessageTicks", 1, 72000, 1, 72000),
                    id == VISITOR ? r.ticks("manualDelayTicks", 60) : 0,
                    r.flag("chat", true), r.flag("announceJoin", true), r.flag("announceLeave", true),
                    id == TAB_JOIN ? r.odds("learnedOneIn", 2) : 0,
                    id == TAB_JOIN ? new Speech(r) : null);
            if (id == TAB_JOIN) r.odds("replayOneIn", 0); // Legacy setting, ignored.
        }
    }

    record Scare(List<Integer> designs, boolean particles, boolean sound, float volume, float pitch, int stableTicks,
                 int retryTicks, int timeoutTicks, boolean customPool, boolean overrideLimiter,
                 double maxMovement, double minLookAlignment) implements Tuning {
        static final List<Integer> IDS = List.of(1, 3, 4, 6, 7);
        boolean audible() { return sound && volume > 0 && Settings.current().capabilities.privateSounds(); }
        boolean available() { return unavailable(Settings.current().capabilities) == null; }
        @Override public String unavailable(Settings.Capabilities caps) {
            return !designs.isEmpty() && (particles || sound && volume > 0 && caps.privateSounds())
                    ? null : "No jumpscare output enabled.";
        }
        Scare(ConfigReader r) {
            this(r.selection("designs", IDS), r.flag("particles", true), r.flag("sound", true), (float)r.decimal("volume", 1.5, 0, 2),
                    r.pitch("pitch", 1), r.integer("stableTicks", 6, 1, 1200), r.integer("retryTicks", 10, 1, 1200),
                    r.integer("timeoutTicks", 1200, 1, 72000), r.flag("customPool", true),
                    r.flag("overrideLimiter", true), r.decimal("maxMovement", 0.03, 0, 1),
                    r.decimal("minLookAlignment", 0.99985, 0, 1));
            r.require("timeoutTicks", timeoutTicks >= stableTicks, "must be at least stableTicks");
        }
    }

    record Bolt(boolean share, boolean requireSky, int timeoutTicks, int lifetimeTicks, int maxViewerDistance) implements Tuning {
        Bolt(ConfigReader r) {
            this(r.flag("share", true), r.flag("requireSky", true), r.integer("timeoutTicks", 1200, 1, 72000),
                    r.integer("lifetimeTicks", 40, 1, 1200), r.integer("maxViewerDistance", 0, 0, 1024));
        }
    }

    record Splash(Range distance, int depth, boolean behind, float volume, float pitch) implements Tuning {
        @Override public String unavailable(Settings.Capabilities caps) { return volume > 0 ? null : "Splash muted."; }
        Splash(ConfigReader r) {
            this(new Range(r, "Distance", 4, 10, 1, 16), r.integer("depth", 5, 0, 12),
                    r.flag("behind", true), r.volume("volume", 0.88), r.pitch("pitch", 0.89));
        }
    }

    record Torches(Range radius, int clusterRadius, int intervalTicks, int manualRadius, int manualHeight,
                   int manualLimit, boolean drops, float volume, float pitch) implements Tuning {
        Torches(EventId id, ConfigReader r) {
            this(new Range(r, "Radius", id == BREAK_TORCHES ? 10 : 30, id == BREAK_TORCHES ? 30 : 60, 0, 128),
                    r.integer("clusterRadius", 15, 0, 32), r.integer("intervalTicks", 11, 1, 1200),
                    r.integer("manualRadius", 10, 1, 16), r.integer("manualHeight", 6, 0, 12),
                    r.integer("manualLimit", 12, 1, 256), id == BREAK_TORCHES && r.flag("drops", true),
                    id == REPLACE_TORCHES ? r.volume("volume", 1) : 0,
                    id == REPLACE_TORCHES ? r.pitch("pitch", 0.8) : 1);
        }
    }

    record Leaves(Range radius, int manualRadius, int perTick, int maxBlocks) implements Tuning {
        Leaves(ConfigReader r) {
            this(new Range(r, "Radius", 30, 100, 0, 128), r.integer("manualRadius", 12, 1, 128),
                    r.integer("perTick", 32, 1, 256), r.integer("maxBlocks", 8192, 1, 1_000_000));
        }
    }

    record SignPools(List<String> bed, List<String> home, List<String> logout) {
        SignPools(ConfigReader r, boolean stock, boolean upgrade) {
            this(read(r, "bedTexts", stock ? ConfigLists.BED_SIGNS : List.of(), upgrade),
                    read(r, "homeTexts", List.of(), false),
                    read(r, "logoutTexts", stock ? ConfigLists.LOGOUT_SIGNS : List.of(), upgrade));
        }
        private static List<String> read(ConfigReader r, String key, List<String> fallback, boolean upgrade) {
            var texts = r.strings(key, fallback, s -> !s.isBlank(), "expected a sign text");
            // 0.5.6 exported empty context lists with the original 25 signs.
            if (!upgrade || !texts.isEmpty()) return texts;
            r.resolved.add(key, ConfigReader.JSON.toJsonTree(fallback));
            return fallback;
        }
        boolean empty() { return bed.isEmpty() && home.isEmpty() && logout.isEmpty(); }
    }

    record Decoration(EventId source, Range radius, int manualDistance, List<String> entries,
                      SignPools context) implements Tuning {
        @Override public String unavailable(Settings.Capabilities caps) {
            return source == SIGN && entries.isEmpty() && context.empty() ? "No sign texts configured." : null;
        }
        static Decoration read(EventId id, ConfigReader r) {
            var range = !id.automatic() ? null : id == SIGN ? new Range(r, "Radius", 10, 30, 0, 128)
                    : new Range(r, "Radius", 4, 14, 0, 128);
            int distance = id.supportsManual() ? r.integer("manualDistance", 4, 1, 16) : 0;
            if (id != SIGN) {
                List<String> names = id == HEAD
                        ? r.matching("names", ConfigLists.HEADS, ConfigReader.NAME, "expected a player name") : List.of();
                return new Decoration(id, range, distance, names, null);
            }
            var texts = r.strings("texts", ConfigLists.SIGNS, s -> true, "expected a sign text");
            // Recognize the exact stock list, including Windows-1251 misreadings of UTF-8 apostrophes.
            boolean upgrade = texts.size() == ConfigLists.OLD_DEFAULT_SIGNS.size()
                    && ConfigLists.OLD_DEFAULT_SIGNS.equals(texts.stream().map(x -> x.replace("вЂ™", "’")).toList());
            if (upgrade) {
                texts = ConfigLists.SIGNS;
                r.resolved.add("texts", ConfigReader.JSON.toJsonTree(texts));
            }
            return new Decoration(id, range, distance, texts, new SignPools(r, texts.equals(ConfigLists.SIGNS), upgrade));
        }
    }

    record Fire(int radius, float volume, float pitch) implements Tuning {
        Fire(ConfigReader r) { this(r.integer("radius", 8, 1, 32), r.volume("volume", 1), r.pitch("pitch", 1)); }
    }

    record Dungeon(int radius, int floorY, boolean entities, int maxCandidates) implements Tuning {
        Dungeon(ConfigReader r) {
            this(r.integer("radius", 80, 1, 128), r.integer("floorY", -59, -64, 315), r.flag("entities", true),
                    r.integer("maxCandidates", 2048, 1, 8192));
        }
    }

    record Bedrock(int platformY) implements Tuning {
        Bedrock(ConfigReader r) { this(r.integer("platformY", 319, -64, 319)); }
    }

    record Sounds(List<String> sounds, float volume, float pitch) implements Tuning {
        @Override public String unavailable(Settings.Capabilities caps) {
            return sounds.isEmpty() || volume <= 0 ? "Sound list empty or muted." : null;
        }
        Sounds(ConfigReader r) {
            this(library(r), r.volume("volume", 1), r.pitch("pitch", 1));
        }
        private static List<String> library(ConfigReader r) {
            var ids = r.matching("sounds", ConfigLists.SOUNDS, ConfigReader.SOUND, "expected a sound ID");
            if (!ids.equals(ConfigLists.OLD_DEFAULT_SOUNDS)) return ids;
            r.resolved.add("sounds", ConfigReader.JSON.toJsonTree(ConfigLists.SOUNDS));
            return ConfigLists.SOUNDS;
        }
    }

    record Night(int freezeAt, int releaseOneIn, int maxDurationTicks) implements Tuning {
        Night(ConfigReader r) {
            this(r.integer("freezeAt", 18000, 0, 23999), r.odds("releaseOneIn", 12000),
                    r.integer("maxDurationTicks", 0, 0, 1_728_000));
        }
    }

    record Travel(List<Integer> levels, boolean boiler, boolean next, boolean room) implements Tuning {
        @Override public String unavailable(Settings.Capabilities caps) {
            return levels.isEmpty() ? "No Backrooms levels enabled." : null;
        }
        Travel(ConfigReader r) {
            this(r.selection("levels", List.of(0, 1, 2, 3, 4, 5)),
                    r.flag("boiler", true), r.flag("next", true), r.flag("room", true));
        }
    }

    record Markers(List<String> excludedWorlds, boolean stoneStairs, boolean oakStairs, boolean plankStairs,
                   boolean observer, boolean torch) implements Tuning {
        Markers(ConfigReader r) {
            this(r.strings("excludedWorlds", List.of("Renovating Villager Houses", "Traps"),
                            s -> !s.isBlank(), "expected a world name"),
                    r.flag("stoneStairs", true), r.flag("oakStairs", true), r.flag("plankStairs", true),
                    r.flag("observer", true), r.flag("torch", true));
        }
    }
}
