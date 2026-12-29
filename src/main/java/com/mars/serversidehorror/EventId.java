package com.mars.serversidehorror;

import java.util.List;
import java.util.Locale;

import static com.mars.serversidehorror.EventId.Family.*;
import static com.mars.serversidehorror.EventId.Flow.*;
import static com.mars.serversidehorror.EventId.Scope.*;
import static com.mars.serversidehorror.EventId.Trigger.*;

/**
 * Stable wire names are the lower-case enum names. Keep TICK entries in roll order.
 * A command spelling, an old flat key and an event ID need not be the same.
 * This table contains data only, so config tools can run without a Minecraft bootstrap.
 */
enum EventId {
    CHEST          (TICK,      HAUNTINGS, PRIVATE, TERMINAL, "chest",    "haunted_chest",       72_000),
    TAB_JOIN       (TICK,      VISITORS,  PRIVATE, OPENER,   "join",     "fake_joiner",        720_000, "addFakeJoiner"),
    VISITOR        (TICK,      VISITORS,  PRIVATE, OPENER,   "visitor",  "random_fake_joiner", 720_000),
    WATCHER        (TICK,      WATCHERS,  PRIVATE, BOTH,     "watcher",  "herobrine_starer",   120_000, "spawnFakePlayer"),
    STARER         (TICK,      WATCHERS,  PRIVATE, OPENER,   "starer",   "starer",             420_000, "spawnFakePlayer"),
    RANDOM_STARER  (TICK,      WATCHERS,  PRIVATE, OPENER,   null,       "random_starer",      420_000),
    JUMPSCARE      (TICK,      SCARES,    PRIVATE, BOTH,     "jumpscare","jumpscare",        1_080_000, "particleJumpScare"),
    BREAK_TORCHES  (TICK,      TORCHES,   EDIT,    OPENER,   "torches",  "break_torches",      720_000, "breakTorches"),
    REPLACE_TORCHES(TICK,      TORCHES,   EDIT,    OPENER,   "redstone", "replace_torches",    720_000, "replaceTorches"),
    LIGHTNING      (TICK,      WEATHER,   TRACKED, TERMINAL, "lightning","random_lightning", 1_800_000, "hitPlayerLightning"),
    MINING         (TICK,      SOUNDS,    PRIVATE, BOTH,     "mining",   "fake_mining",        500_000, "fakeMining"),
    STEPS          (TICK,      MOVEMENT,  PRIVATE, BOTH,     "steps",    "fake_steps",         500_000, "fakeSteps"),
    MIMIC          (TICK,      MOVEMENT,  PRIVATE, BOTH,     "mimic",    "mimic_steps",        720_000),
    LEAVES         (TICK,      TERRAIN,   EDIT,    OPENER,   "leaves",   "removing_leaves",  2_000_000, "removeLeaves"),
    SIGN           (TICK,      DECOR,     PRIVATE, TERMINAL,   "sign",     "random_signs",       500_000, "placeSign"),
    HEAD           (TICK,      DECOR,     PRIVATE, TERMINAL,   "head",     "heads_from_list",    800_000, "placeHead"),
    SPLASH         (TICK,      SOUNDS,    PRIVATE, TERMINAL, "sound",    "scary_sound",      1_000_000),
    RANDOM_HEAD    (TICK,      DECOR,     PRIVATE, TERMINAL,   null,       "random_heads",       800_000),
    STARE          (TICK,      HAUNTINGS, MOBS,    TERMINAL, "stare",    null,                   720_000),

    VOID_LOOP      (TICK,      VISITORS,  PRIVATE, TERMINAL, "chain void",            null, 4_320_000),
    WRONG_DIMENSION(TICK,      VISITORS,  PRIVATE, TERMINAL, "chain dimension",       null, 4_320_000),
    RECONNECT      (TICK,      VISITORS,  PRIVATE, TERMINAL, "chain reconnect",       null, 4_320_000),
    OTHER_YOU      (TICK,      VISITORS,  PRIVATE, TERMINAL, "chain other_you",       null, 4_320_000),
    LAST_MESSAGE   (TICK,      VISITORS,  PRIVATE, TERMINAL, "chain last_message",    null, 4_320_000),

    BEDROCK        (JOIN,      HAZARDS,   RELOCATE,OPENER,   "bedrock",  "joining_on_bedrock",      70),
    DUNGEON        (JOIN,      HAZARDS,   RELOCATE,OPENER,   "dungeon",  "joining_in_dungeon",     140),
    FIRE           (WAKE,      HAZARDS,   EDIT,    OPENER,   "fire",     "burn_down_house",        100, "startRandomFire"),
    LONG_NIGHT     (MIDNIGHT,  TIME,      CLOCK,   OPENER,   "night",    "long_night",              75, "setLongNight"),
    STUCK_DOOR     (USE,       HAUNTINGS, PRIVATE, TERMINAL, "door",     "stuck_door",             200),
    DOOR_REOPEN    (CLOSE,     HAUNTINGS, EDIT,    TERMINAL, "reopen",   "door_reopen",            250),
    DOOR_UNLOAD    (UNLOAD,    HAUNTINGS, EDIT,    ISOLATED, null,       "door_unload",            500),

    COPY           (COMMAND,   WATCHERS,  PRIVATE, ISOLATED, "copy",       null, 0),
    SELF_HEAD      (COMMAND,   DECOR,     PRIVATE, ISOLATED, "myhead",     null, 0),
    LEGACY_SOUND   (COMMAND,   SOUNDS,    PRIVATE, ISOLATED, null,         null, 0, "playScarySound"),
    PREVIEW        (COMMAND,   SCARES,    PRIVATE, ISOLATED, "escalation", null, 0),
    BACKROOMS      (COMMAND,   TRAVEL,    TRIP,    ISOLATED, "backrooms",  null, 0),
    OLD_VILLAGES   (GENERATION,STRUCTURES,WORLDGEN,ISOLATED, null,       "old_villages", 0),
    STRUCTURE_MARKERS(GENERATION,STRUCTURES,WORLDGEN,ISOLATED, null,     null, 0);

    enum Family { WATCHERS, VISITORS, HAUNTINGS, MOVEMENT, SCARES, SOUNDS, TORCHES, HAZARDS,
        TERRAIN, DECOR, WEATHER, TIME, TRAVEL, STRUCTURES }
    enum Trigger { TICK, JOIN, WAKE, MIDNIGHT, USE, CLOSE, UNLOAD, COMMAND, GENERATION }
    enum Scope { PRIVATE, TRACKED, MOBS, EDIT, RELOCATE, CLOCK, TRIP, WORLDGEN }
    enum Flow { BOTH, OPENER, TERMINAL, ISOLATED }

    static final List<EventId> ALL = List.of(values());
    final String key;
    final Trigger trigger;
    final Family family;
    final Scope scope;
    final Flow flow;
    final String command, legacy, operator;
    final int oneIn;

    EventId(Trigger trigger, Family family, Scope scope, Flow flow, String command, String legacy, int oneIn) {
        this(trigger, family, scope, flow, command, legacy, oneIn, null);
    }

    EventId(Trigger trigger, Family family, Scope scope, Flow flow, String command, String legacy, int oneIn, String operator) {
        this.key = name().toLowerCase(Locale.ROOT);
        this.trigger = trigger;
        this.family = family;
        this.scope = scope;
        this.flow = flow;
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
            case FOLLOW_UP -> follows();
            case MANUAL -> command != null;
            case OPERATOR -> operator != null;
            case PREVIEW -> this == STEPS || this == JUMPSCARE;
        };
    }
    boolean opens() { return flow == BOTH || flow == OPENER; }
    boolean follows() { return flow == BOTH; }
    boolean automatic() { return trigger != COMMAND; }
    // Stable IDs and old command spellings remain readable, with no executable effect.
    boolean retired() {
        return switch (this) {
            case BREAK_TORCHES, REPLACE_TORCHES, LEAVES, FIRE, STRUCTURE_MARKERS -> true;
            default -> false;
        };
    }
    boolean defaultNatural() { return automatic() && this != BEDROCK && !retired(); }
    boolean personal() { return trigger != GENERATION && trigger != UNLOAD && trigger != MIDNIGHT; }
    boolean edits() { return scope == EDIT || scope == WORLDGEN || scope == RELOCATE; }
    boolean travels() { return scope == RELOCATE || scope == TRIP; }

    boolean chain() {
        return switch (this) {
            case VOID_LOOP, WRONG_DIMENSION, RECONNECT, OTHER_YOU, LAST_MESSAGE -> true;
            default -> false;
        };
    }
    boolean needsIdle() { return chain() || this == CHEST || this == DOOR_REOPEN || this == STUCK_DOOR || this == SPLASH; }
    boolean pausesPacing() { return chain() || this == STUCK_DOOR || this == CHEST || this == STARE; }
    boolean delaysFollowUp() { return family == Family.MOVEMENT || this == MINING; }
    boolean reservesRoll() { return this != CHEST && family != Family.WATCHERS; }

    boolean sameEncounter(EventId other) {
        return this == other || family == WATCHERS && other.family == WATCHERS;
    }
}
