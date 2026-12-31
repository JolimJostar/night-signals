package com.mars.serversidehorror;

import java.util.List;
import java.util.Locale;

import static com.mars.serversidehorror.EventId.Family.*;
import static com.mars.serversidehorror.EventId.Scope.*;
import static com.mars.serversidehorror.EventId.Trigger.*;

/**
 * Stable wire names are the lower-case enum names. Keep TICK entries in roll order.
 * This table contains data only, so config tools can run without a Minecraft bootstrap.
 */
enum EventId {
    CHEST           (TICK,       HAUNTINGS, PRIVATE,  "chest",               72_000),
    TAB_JOIN        (TICK,       VISITORS,  TRACKED,  "join",                720_000),
    VISITOR         (TICK,       VISITORS,  PRIVATE,  "visitor",             720_000),
    PASSING         (ROOM,       WATCHERS,  PRIVATE,  "passing",              0),
    OVERSTAY        (ROOM,       SCARES,    TRACKED,  null,                   0),
    WATCHER         (TICK,       WATCHERS,  PRIVATE,  "watcher",             120_000),
    STARER          (TICK,       WATCHERS,  PRIVATE,  "starer",              420_000),
    RANDOM_STARER   (TICK,       WATCHERS,  PRIVATE,  null,                  420_000),
    JUMPSCARE       (TICK,       SCARES,    PRIVATE,  "jumpscare",           1_080_000),
    LIGHTNING       (TICK,       WEATHER,   TRACKED,  "lightning",           1_800_000),
    MINING          (TICK,       SOUNDS,    PRIVATE,  "mining",              500_000),
    STEPS           (TICK,       MOVEMENT,  PRIVATE,  "steps",               500_000),
    SPRINT          (TICK,       MOVEMENT,  PRIVATE,  "sprint",              500_000),
    MIMIC           (TICK,       MOVEMENT,  PRIVATE,  "mimic",               720_000),
    SPLASH          (TICK,       SOUNDS,    PRIVATE,  "sound",               1_000_000),
    STARE           (TICK,       HAUNTINGS, MOBS,     "stare",               720_000),

    VOID_LOOP       (TICK,       VISITORS,  PRIVATE,  "chain void",          4_320_000),
    WRONG_DIMENSION (TICK,       VISITORS,  PRIVATE,  "chain dimension",     4_320_000),
    OTHER_YOU       (TICK,       VISITORS,  PRIVATE,  "chain other_you",     4_320_000),
    LAST_MESSAGE    (TICK,       VISITORS,  PRIVATE,  "chain last_message",  4_320_000),

    BED_SIGN        (TICK,       HAUNTINGS, EDIT,     "bedsign",             720_000),

    KNOCKING        (TICK,       SOUNDS,    PRIVATE,  "knock",               120_000),

    STAGED_ATTACK   (TICK,       HAZARDS,   TRIP,     "attack",              720_000),

    ARCHER          (TICK,       HAZARDS,   TRIP,     "archer",              720_000),

    MIMIC_DEATH     (LOW_HEALTH, HAZARDS,   TRIP,     "mimicdeath",         20),
    BEDROCK         (JOIN,       HAZARDS,   RELOCATE, "bedrock",             70),
    DUNGEON         (JOIN,       HAZARDS,   RELOCATE, "dungeon",             140),
    LOGIN_CAVE      (JOIN,       TRAVEL,    TRIP,     "away cave",           100),
    LOGIN_SHIFT     (JOIN,       TRAVEL,    TRIP,     "away shift",          12),
    LOGIN_SHUFFLE   (JOIN,       HAUNTINGS, PRIVATE,  "away shuffle",        10),
    LOGIN_CHEST     (JOIN,       HAUNTINGS, PRIVATE,  "away chest",          8),
    LONG_NIGHT      (MIDNIGHT,   TIME,      CLOCK,    "night",               75),
    STUCK_DOOR      (USE,        HAUNTINGS, PRIVATE,  "door",                200),
    DOOR_REOPEN     (CLOSE,      HAUNTINGS, EDIT,     "reopen",              250),
    DOOR_UNLOAD     (UNLOAD,     HAUNTINGS, EDIT,     null,                  500),

    COPY            (COMMAND,    WATCHERS,  PRIVATE,  "copy",                0),
    BACKROOMS       (NOCLIP,     TRAVEL,    TRIP,     "backrooms",           1);

    enum Family { WATCHERS, VISITORS, HAUNTINGS, MOVEMENT, SCARES, SOUNDS, HAZARDS,
        WEATHER, TIME, TRAVEL }
    enum Trigger { ROOM, TICK, JOIN, MIDNIGHT, USE, CLOSE, UNLOAD, NOCLIP, LOW_HEALTH, COMMAND }
    enum Scope { PRIVATE, TRACKED, MOBS, EDIT, RELOCATE, CLOCK, TRIP }

    static final List<EventId> ALL = List.of(values());
    final String key;
    final Trigger trigger;
    final Family family;
    final Scope scope;
    final String command;
    final int oneIn;

    EventId(Trigger trigger, Family family, Scope scope, String command, int oneIn) {
        this.key = name().toLowerCase(Locale.ROOT);
        this.trigger = trigger;
        this.family = family;
        this.scope = scope;
        this.command = command;
        this.oneIn = oneIn;
    }

    Settings.Rule rule() { return Settings.current().rule(this); }
    <T extends Tuning> T options(Class<T> type) { return type.cast(rule().tuning()); }

    boolean supportsManual() { return command != null; }
    boolean supports(EventCause cause) {
        return switch (cause) {
            case NATURAL -> automatic();
            case GAZE -> this == WATCHER;
            case MANUAL -> command != null;
        };
    }
    boolean automatic() { return trigger != COMMAND; }
    boolean defaultNatural() { return automatic() && this != BEDROCK && this != ARCHER; }
    boolean personal() { return trigger != UNLOAD && trigger != MIDNIGHT; }
    boolean edits() { return scope == EDIT || scope == RELOCATE; }
    boolean travels() { return scope == RELOCATE || scope == TRIP; }

    boolean requiresAbsence() {
        return this == LOGIN_CAVE || this == LOGIN_SHIFT || this == LOGIN_SHUFFLE || this == LOGIN_CHEST;
    }

    boolean chain() {
        return switch (this) {
            case VOID_LOOP, WRONG_DIMENSION, OTHER_YOU, LAST_MESSAGE -> true;
            default -> false;
        };
    }
    boolean needsIdle() { return chain() || this == KNOCKING || this == CHEST || this == BED_SIGN || this == DOOR_REOPEN || this == STUCK_DOOR || this == SPLASH; }
    boolean pausesPacing() { return this == STAGED_ATTACK || this == ARCHER || chain() || this == KNOCKING || this == STUCK_DOOR || this == CHEST || this == STARE; }
}
