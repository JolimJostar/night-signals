package com.mars.serversidehorror;

import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.gamerules.GameRules;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventCause.*;

/** Exercise both sides of every switch. Unlike testing a manual preset, peers stay enabled. */
final class SettingsCheck {
    static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static boolean allowed(EventId id, EventCause cause) {
        return EventPolicy.blocked(Settings.current(), id, cause, "minecraft:overworld", 100_000) == null;
    }

    static void run(ServerLevel level, BlockPos at) {
        for (var id : ALL) {
            String key = "events." + id.key;
            try (var config = new TestSettings()) {
                config.isolate(id);
                if (id.automatic()) config.set(key + ".natural", true);
                config.apply();
                require(EventCatalog.action(id).id == id, "mismatched binding " + id);
                var commands = level.getServer().getCommands().getDispatcher().getRoot();
                if (id.command != null) require(commands.getChild("horror").getChild(id.command) != null, "self command " + id);
                if (id.operator != null) require(commands.getChild(id.operator) != null, "operator command " + id);
                if (id.retired()) {
                    for (var cause : EventCause.values()) require(!allowed(id, cause), "removed " + id + cause);
                    continue;
                }
                require(allowed(id, NATURAL) == id.automatic(), "natural " + id);
                require(allowed(id, MANUAL) == (id.command != null), "manual " + id);
                require(allowed(id, OPERATOR) == (id.operator != null), "operator " + id);
                require(allowed(id, FOLLOW_UP) == id.follows(), "follower " + id);
                config.set(key + ".dimensions", List.of("minecraft:the_nether")).apply();
                for (var cause : EventCause.values()) require(!allowed(id, cause), "dimension " + id + cause);
                config.set(key + ".dimensions", List.of("minecraft:overworld"))
                        .set(key + ".excludedDimensions", List.of("minecraft:overworld")).apply();
                for (var cause : EventCause.values()) require(!allowed(id, cause), "exclusion wins " + id + cause);
                config.set(key + ".excludedDimensions", List.of());
                String family = "families." + id.family.name().toLowerCase(Locale.ROOT);
                config.set(key + ".dimensions", List.of()).set(family, false).apply();
                for (var cause : EventCause.values()) require(!allowed(id, cause), "family " + id + cause);
                config.set(family, true);
                if (id.automatic()) {
                    config.set(key + ".natural", false).apply();
                    require(!allowed(id, NATURAL) && allowed(id, MANUAL) == (id.command != null), "manual only " + id);
                    require(allowed(id, FOLLOW_UP) == id.follows(), "independent follow-up " + id);
                    config.set(key + ".natural", true);
                    if (id.oneIn > 0) {
                        config.set(key + ".oneIn", 0).apply();
                        require(!allowed(id, NATURAL) && allowed(id, FOLLOW_UP) == id.follows(), "zero odds " + id);
                        config.set(key + ".oneIn", 1);
                    }
                }
                if (id.supportsManual()) {
                    config.set(key + ".manual", false).apply();
                    require(!allowed(id, MANUAL) && !allowed(id, EventCause.PREVIEW) && !allowed(id, OPERATOR)
                            && allowed(id, NATURAL) == id.automatic(), "manual disable " + id);
                    config.set(key + ".manual", true);
                }
                if (id.command != null && id.operator != null) {
                    config.set(key + ".selfCommand", false).apply();
                    require(!allowed(id, MANUAL) && !allowed(id, EventCause.PREVIEW)
                            && allowed(id, OPERATOR), "operator only " + id);
                    config.set(key + ".selfCommand", true).set(key + ".operatorCommand", false).apply();
                    require(allowed(id, MANUAL) && !allowed(id, OPERATOR), "self only " + id);
                    config.set(key + ".operatorCommand", true);
                }
                if (id.follows()) {
                    config.set(key + ".followUpWeight", 0).apply();
                    require(!allowed(id, FOLLOW_UP) && allowed(id, NATURAL), "zero follow-up weight " + id);
                    config.set(key + ".followUpWeight", 1).set(key + ".followUp", false).apply();
                    require(!allowed(id, FOLLOW_UP) && allowed(id, NATURAL), "no followers " + id);
                }
            }
        }
        for (var key : List.of("enabled", "natural", "manual", "legacyCommands", "escalation.enabled",
                "capabilities.worldEdits", "capabilities.hazards", "capabilities.travel",
                "capabilities.sharedTime", "capabilities.structures", "capabilities.privateSounds")) {
            try (var config = new TestSettings()) {
                for (var id : ALL) if (id.automatic()) config.set("events." + id.key + ".natural", true);
                config.set(key, false).apply();
                for (var id : ALL) for (var cause : EventCause.values()) {
                    boolean supported = switch (cause) {
                        case MANUAL -> id.command != null;
                        case OPERATOR -> id.operator != null;
                        case PREVIEW -> id == STEPS || id == JUMPSCARE;
                        case NATURAL -> id.automatic();
                        case FOLLOW_UP -> id.follows();
                    };
                    boolean veto = switch (key) {
                        case "enabled" -> true;
                        case "manual" -> cause.manual();
                        case "legacyCommands" -> cause == OPERATOR;
                        case "natural" -> !cause.manual();
                        case "escalation.enabled" -> cause == FOLLOW_UP;
                        case "capabilities.worldEdits" -> id.edits();
                        case "capabilities.hazards" -> id.family == Family.HAZARDS || id == WORLD_TRAPS;
                        case "capabilities.travel" -> id.travels();
                        case "capabilities.sharedTime" -> id == LONG_NIGHT;
                        case "capabilities.structures" -> id.trigger == Trigger.GENERATION;
                        case "capabilities.privateSounds" -> id.family == Family.MOVEMENT || id.family == Family.SOUNDS;
                        default -> throw new AssertionError(key);
                    };
                    require(allowed(id, cause) == (supported && !veto && !id.retired()), key + " " + id + " " + cause);
                }
            }
        }
        try (var config = new TestSettings()) {
            config.set("graceDays", 3).apply();
            require(!Settings.current().graceOver(72000) && Settings.current().graceOver(72001), "legacy grace boundary");
            require(CommonClass.historyEnabled() && !CommonClass.replayEnabled(), "record public chat by default without replay");
            config.set("privacy.recordChat", false).apply();
            require(!CommonClass.historyEnabled() && !CommonClass.replayEnabled(), "explicit recording opt-out");
            config.set("privacy.recordChat", true).set("enabled", false).apply();
            require(!CommonClass.historyEnabled(), "master switch prevents chat recording");
        }
        try (var config = new TestSettings()) {
            config.set("naturalDimensions.include", List.of("minecraft:overworld"))
                    .set("naturalDimensions.exclude", List.of("minecraft:overworld")).apply();
            for (var id : ALL) require(!allowed(id, NATURAL) && !allowed(id,FOLLOW_UP)
                    && allowed(id,MANUAL) == (id.command != null && !id.retired()), "dimension-wide automatic veto " + id);
            config.set("naturalDimensions.exclude", List.of()).apply();
            require(allowed(STEPS, NATURAL) && EventPolicy.blocked(Settings.current(), STEPS, NATURAL,
                    "minecraft:the_end", Long.MAX_VALUE) != null, "dimension allowlist");
        }
        String key = "nightsignals.disableChatHistory";
        String previous = System.getProperty(key);
        try (var config = new TestSettings()) {
            System.clearProperty(key);
            Settings.install(ConfigFile.parse("{\"grace_period\":3}").settings());
            require(CommonClass.historyEnabled() && !CommonClass.replayEnabled(), "legacy defaults record without replay");
            System.setProperty(key, "true");
            require(!CommonClass.historyEnabled() && !CommonClass.replayEnabled(), "legacy JVM veto");
            System.setProperty(key, "false");
            require(CommonClass.historyEnabled() && CommonClass.replayEnabled(), "legacy JVM opt-in");
            config.set("privacy.recordChat", false).set("privacy.replayChat", true).apply();
            require(!CommonClass.historyEnabled() && CommonClass.replayEnabled(), "v2 privacy settings stay independent");
            System.setProperty(key, "true");
            config.set("privacy.recordChat", true).apply();
            require(!CommonClass.historyEnabled() && !CommonClass.replayEnabled(), "process-level veto");
        } finally {
            if (previous == null) System.clearProperty(key);
            else System.setProperty(key, previous);
        }
        structures(level, at);
        clock(level);
        System.out.println("NIGHTCHECK OK settings " + ALL.size() + " IDs, all policy sources, families, capabilities, privacy, world hooks");
    }

    private static void structures(ServerLevel level, BlockPos at) {
        var trap = Identifier.parse("serversidehorror:traps/trap_7");
        var village = Identifier.parse("serversidehorror:village_old_plains");
        var dimension = level.dimension().identifier();
        var pos = at.east(5);
        var neighbor = pos.south();
        var before = level.getBlockState(pos);
        var adjacent = level.getBlockState(neighbor);
        WorldRules.age(level.getGameTime());
        try (var config = new TestSettings()) {
            config.isolate(WORLD_TRAPS).set("graceDays", -1).set("events.world_traps.tuning.templates",
                    java.util.stream.IntStream.rangeClosed(1, 17).boxed().toList()).apply();
            for (int n = 1; n <= 17; n++) {
                var id = Identifier.parse("serversidehorror:traps/trap_" + n);
                boolean safe = n == 1 || n == 7 || n == 16;
                require(WorldRules.generate(id, dimension) == safe && WorldRules.locate(level, id.toString()) == safe,
                        "generated trap protection " + n);
            }
            config.set("events.world_traps.tuning.templates", List.of(1)).apply();
            require(!WorldRules.generate(trap, dimension) && !WorldRules.locate(level, trap.toString()), "trap filter");
            config.isolate(TRAP).set("events.trap.tuning.templates", List.of(1,2,3,4)).apply();
            for (int n = 1; n <= 4; n++) {
                var id = Identifier.parse("serversidehorror:small_traps/trap_" + n);
                require(WorldRules.generate(id, dimension) == (n < 4) && WorldRules.locate(level, id.toString()) == (n < 4),
                        "small trap protection " + n);
            }
            config.isolate(OLD_VILLAGES).apply();
            require(WorldRules.generate(village, dimension), "village independent of trap list");
            config.set("events.old_villages.enabled", false).apply();
            require(!WorldRules.generate(village, dimension) && !WorldRules.locate(level, village.toString()), "village disabled");
            config.isolate(STRUCTURE_MARKERS).set("enabled", false).apply();
            require(WorldRules.generate(Identifier.parse("minecraft:village_plains"), dimension)
                    && WorldRules.locate(level, "minecraft:village_plains"), "vanilla untouched");
            var furnace = Blocks.FURNACE.defaultBlockState();
            level.setBlockAndUpdate(pos, furnace);
            var entity = (AbstractFurnaceBlockEntity)level.getBlockEntity(pos);
            config.set("enabled", true).set("events.structure_markers.natural", true).apply();
            level.setBlockAndUpdate(neighbor, Blocks.DIAMOND_BLOCK.defaultBlockState());
            for (var item : List.of(Items.BEDROCK, Items.STRUCTURE_VOID, Items.STRUCTURE_BLOCK, Items.JIGSAW, Items.BARRIER)) {
                entity.setItem(0, item.getDefaultInstance());
                AbstractFurnaceBlockEntity.serverTick(level, pos, furnace, entity);
                require(level.getBlockState(pos) == furnace && level.getBlockEntity(pos) == entity
                        && entity.getItem(0).is(item) && level.getBlockState(neighbor).is(Blocks.DIAMOND_BLOCK),
                        "real furnace tick preserves contents and neighbor " + item);
            }
            entity.clearContent();
        } finally {
            level.setBlockAndUpdate(neighbor, adjacent);
            level.setBlockAndUpdate(pos, before);
        }
    }

    private static void clock(ServerLevel level) {
        var clock = level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
        var manager = level.clockManager();
        var instance = manager.getInstance(clock);
        long time = instance.totalTicks();
        boolean paused = instance.isPaused();
        var rules = level.getGameRules();
        boolean advance = rules.get(GameRules.ADVANCE_TIME);
        try (var config = new TestSettings()) {
            rules.set(GameRules.ADVANCE_TIME, true, level.getServer());
            manager.setPaused(clock, true);
            config.only().set("events.long_night.tuning.freezeAt", 11000)
                    .set("events.long_night.tuning.releaseOneIn", 0).apply();
            require(!NightClock.freeze(level, MANUAL), "do not claim someone else's pause");
            NightClock.release(level);
            require(instance.isPaused(), "do not release someone else's pause");
            manager.setPaused(clock, false);
            require(NightClock.freeze(level, MANUAL) && instance.isPaused()
                    && Math.floorMod(instance.totalTicks(), 24000) == 11000, "configurable freeze time");
            NightClock.tick(level);
            require(instance.isPaused(), "manual-only freeze retained");
            NightClock.release(level);
            config.set("events.long_night.selfCommand", false).apply();
            require(!NightClock.freeze(level, MANUAL), "self-only veto");
            require(NightClock.freeze(level, OPERATOR), "operator-only freeze accepted");
            NightClock.tick(level);
            require(instance.isPaused(), "operator-only freeze retained");
            config.set("events.long_night.operatorCommand", false).apply();
            NightClock.tick(level);
            require(!instance.isPaused(), "closing all routes releases owned freeze");
            config.set("events.long_night.selfCommand", true).apply();
            require(NightClock.freeze(level, MANUAL), "self-only freeze accepted");
            config.set("events.long_night.enabled", false).apply();
            NightClock.tick(level);
            require(!instance.isPaused(), "disabled clock releases owned freeze");
        } finally {
            NightClock.release(level);
            manager.setTotalTicks(clock, time);
            rules.set(GameRules.ADVANCE_TIME, advance, level.getServer());
            manager.setPaused(clock, paused);
        }
    }
}
