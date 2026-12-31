package com.mars.serversidehorror;

import java.util.List;
import java.util.Locale;

import static com.mars.serversidehorror.EventId.Family.*;
import static com.mars.serversidehorror.EventId.Scope.*;
import static com.mars.serversidehorror.EventId.Trigger.*;

/**
 * Stable wire names are the lower-case enum names. Keep TICK entries in roll order.
 * A command spelling, an old flat key and an event ID need not be the same.
 * This table contains data only, so config tools can run without a Minecraft bootstrap.
 */
enum EventId {
    CHEST          (TICK,      HAUNTINGS, PRIVATE, "chest",    "haunted_chest",       72_000),
    TAB_JOIN       (TICK,      VISITORS,  PRIVATE, "join",     "fake_joiner",        720_000, "addFakeJoiner"),
    VISITOR        (TICK,      VISITORS,  PRIVATE, "visitor",  "random_fake_joiner", 720_000),
    WATCHER        (TICK,      WATCHERS,  PRIVATE, "watcher",  "herobrine_starer",   120_000, "spawnFakePlayer"),
    STARER         (TICK,      WATCHERS,  PRIVATE, "starer",   "starer",             420_000, "spawnFakePlayer"),
    RANDOM_STARER  (TICK,      WATCHERS,  PRIVATE, null,       "random_starer",      420_000),
    JUMPSCARE      (TICK,      SCARES,    PRIVATE, "jumpscare","jumpscare",        1_080_000, "particleJumpScare"),
    BREAK_TORCHES  (TICK,      TORCHES,   EDIT, "torches",  "break_torches",      720_000, "breakTorches"),
    REPLACE_TORCHES(TICK,      TORCHES,   EDIT, "redstone", "replace_torches",    720_000, "replaceTorches"),
    LIGHTNING      (TICK,      WEATHER,   TRACKED, "lightning","random_lightning", 1_800_000, "hitPlayerLightning"),
    MINING         (TICK,      SOUNDS,    PRIVATE, "mining",   "fake_mining",        500_000, "fakeMining"),
    STEPS          (TICK,      MOVEMENT,  PRIVATE, "steps",    "fake_steps",         500_000, "fakeSteps"),
    SPRINT         (TICK,      MOVEMENT,  PRIVATE, "sprint",   null,                 500_000, "fakeSprint"),
    MIMIC          (TICK,      MOVEMENT,  PRIVATE, "mimic",    "mimic_steps",        720_000),
    LEAVES         (TICK,      TERRAIN,   EDIT, "leaves",   "removing_leaves",  2_000_000, "removeLeaves"),
    SPLASH         (TICK,      SOUNDS,    PRIVATE, "sound",    "scary_sound",      1_000_000),
    STARE          (TICK,      HAUNTINGS, MOBS, "stare",    null,                   720_000),

    VOID_LOOP      (TICK,      VISITORS,  PRIVATE, "chain void",            null, 4_320_000),
    WRONG_DIMENSION(TICK,      VISITORS,  PRIVATE, "chain dimension",       null, 4_320_000),
    OTHER_YOU      (TICK,      VISITORS,  PRIVATE, "chain other_you",       null, 4_320_000),
    LAST_MESSAGE   (TICK,      VISITORS,  PRIVATE, "chain last_message",    null, 4_320_000),

    BED_SIGN       (TICK,      HAUNTINGS, EDIT, "bedsign",    null,                   720_000),

    KNOCKING       (TICK,      SOUNDS,    PRIVATE, "knock",    null,                   120_000),

    MIMIC_DEATH    (LOW_HEALTH, HAZARDS, TRIP, "mimicdeath", null, 1),
    BEDROCK        (JOIN,      HAZARDS,   RELOCATE, "bedrock",  "joining_on_bedrock",      70),
    DUNGEON        (JOIN,      HAZARDS,   RELOCATE, "dungeon",  "joining_in_dungeon",     140),
    FIRE           (WAKE,      HAZARDS,   EDIT, "fire",     "burn_down_house",        100, "startRandomFire"),
    LONG_NIGHT     (MIDNIGHT,  TIME,      CLOCK, "night",    "long_night",              75, "setLongNight"),
    STUCK_DOOR     (USE,       HAUNTINGS, PRIVATE, "door",     "stuck_door",             200),
    DOOR_REOPEN    (CLOSE,     HAUNTINGS, EDIT, "reopen",   "door_reopen",            250),
    DOOR_UNLOAD    (UNLOAD,    HAUNTINGS, EDIT, null,       "door_unload",            500),

    COPY           (COMMAND,   WATCHERS,  PRIVATE, "copy",       null, 0),
    LEGACY_SOUND   (COMMAND,   SOUNDS,    PRIVATE, null,         null, 0, "playScarySound"),
    BACKROOMS      (NOCLIP,    TRAVEL,    TRIP, "backrooms",  null, 1);

    enum Family { WATCHERS, VISITORS, HAUNTINGS, MOVEMENT, SCARES, SOUNDS, TORCHES, HAZARDS,
        TERRAIN, WEATHER, TIME, TRAVEL }
    enum Trigger { TICK, JOIN, WAKE, MIDNIGHT, USE, CLOSE, UNLOAD, NOCLIP, LOW_HEALTH, COMMAND }
    enum Scope { PRIVATE, TRACKED, MOBS, EDIT, RELOCATE, CLOCK, TRIP }

    static final List<EventId> ALL = List.of(values());
    final String key;
    final Trigger trigger;
    final Family family;
    final Scope scope;
    final String command, legacy, operator;
    final int oneIn;

    EventId(Trigger trigger, Family family, Scope scope, String command, String legacy, int oneIn) {
        this(trigger, family, scope, command, legacy, oneIn, null);
    }

    EventId(Trigger trigger, Family family, Scope scope, String command, String legacy, int oneIn, String operator) {
        this.key = name().toLowerCase(Locale.ROOT);
        this.trigger = trigger;
        this.family = family;
        this.scope = scope;
        this.command = command;
        this.operator = operator;
        this.legacy = legacy;
        this.oneIn = oneIn;
    }

    Settings.Rule rule() { return Settings.current().rule(this); }
    <T extends Tuning> T options(Class<T> type) { return type.cast(rule().tuning()); }

    boolean supportsManual() { return command != null || operator != null; }
    boolean supports(EventCause cause) {
        return switch (cause) {
            case NATURAL -> automatic();
            case GAZE -> this == WATCHER;
            case MANUAL -> command != null;
            case OPERATOR -> operator != null;
        };
    }
    boolean automatic() { return trigger != COMMAND; }
    // Stable IDs and old command spellings remain readable, with no executable effect.
    boolean retired() {
        return switch (this) {
            case BREAK_TORCHES, REPLACE_TORCHES, LEAVES, FIRE -> true;
            default -> false;
        };
    }
    boolean defaultNatural() { return automatic() && this != BEDROCK && this != MIMIC_DEATH && !retired(); }
    boolean personal() { return trigger != UNLOAD && trigger != MIDNIGHT; }
    boolean edits() { return scope == EDIT || scope == RELOCATE; }
    boolean travels() { return scope == RELOCATE || scope == TRIP; }

    boolean chain() {
        return switch (this) {
            case VOID_LOOP, WRONG_DIMENSION, OTHER_YOU, LAST_MESSAGE -> true;
            default -> false;
        };
    }
    boolean needsIdle() { return chain() || this == KNOCKING || this == CHEST || this == BED_SIGN || this == DOOR_REOPEN || this == STUCK_DOOR || this == SPLASH; }
    boolean pausesPacing() { return chain() || this == KNOCKING || this == STUCK_DOOR || this == CHEST || this == STARE; }
    boolean reservesRoll() { return this != CHEST && family != Family.WATCHERS; }
}
