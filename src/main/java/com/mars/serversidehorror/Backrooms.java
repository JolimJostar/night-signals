package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.block.Blocks;
import java.nio.file.Files;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class Backrooms {

    // Supply a runtime level to vanilla's creation loop without changing saved generator codecs.
    public static Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> levels(MinecraftServer server,
            Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> original) {
        var levels = new LinkedHashSet<>(original);
        var registries = server.registryAccess();
        var type = registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD);
        long seed = server.getWorldGenSettings().options().seed();
        var settings = Settings.current();
        var rule = settings.rule(EventId.BACKROOMS);
        boolean allowNew = settings.enabled && settings.family(EventId.Family.TRAVEL)
                && settings.capabilities.travel() && rule.enabled()
                && (settings.manual && rule.manual() || settings.natural && rule.natural());
        var options = (Tuning.Travel)rule.tuning();
        var root = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(Constants.MOD_ID);
        // A player may still be inside a saved level after entry was disabled.
        var source = allowNew || Files.isDirectory(root.resolve("vanilla_backrooms")) ? VanillaBackrooms.load() : null;
        for (var level : BackroomsLevel.values()) {
            var id = level.key.identifier();
            var stem = ResourceKey.create(Registries.LEVEL_STEM, id);
            if (original.stream().anyMatch(e -> e.getKey().equals(stem))) continue;
            if ((allowNew && source != null && options.levels().contains(level.number))
                    || Files.isDirectory(root.resolve(id.getPath())))
                levels.add(Map.entry(stem, new LevelStem(type, new BackroomsGenerator(registries, seed, level, source))));
        }
        return levels;
    }

    static boolean request(EventRun run) {
        return run.manual() ? visit(run, BackroomsLevel.LOBBY, false) : BackroomsSurvival.start(run);
    }

    private static Tuning.Travel options() { return EventId.BACKROOMS.options(Tuning.Travel.class); }

    static boolean advance(EventRun run) {
        var player = run.player;
        if (!options().next()) return run.fail("Next level disabled.");
        var level = BackroomsLevel.current(player.level());
        if (level == null) return run.fail("Enter with /horror backrooms first.");
        if (level == BackroomsLevel.HOTEL && player.getY() >= 1 && options().boiler() && options().levels().contains(level.number))
            return visit(run, level, true);
        var next = level.next();
        while (next != level && !options().levels().contains(next.number)) next = next.next();
        if (!options().levels().contains(next.number)) return run.fail("No levels enabled.");
        return visit(run, next, false);
    }

    static boolean nextRoom(EventRun run) {
        var player = run.player;
        if (!options().room()) return run.fail("Room travel disabled.");
        var level = player.level();
        var current = BackroomsLevel.current(level);
        if (current == null) return run.fail("Enter with /horror backrooms first.");
        if (((BackroomsGenerator)level.getChunkSource().getGenerator()).source == null)
            return run.fail("The world is unavailable.");
        if (!options().levels().contains(current.number)
                || current == BackroomsLevel.HOTEL && player.getY() < 1 && !options().boiler())
            return run.fail("Level disabled. Use /horror backrooms leave.");
        if (!TravelSafety.ready(player)) return run.fail("Stand up and dismount before travelling.");

        // Skip the entrance's already generated surroundings once, then explore adjacent rooms.
        int side = VanillaBackrooms.SIDE;
        int x = Math.floorDiv(player.getBlockX(), side);
        int z = Math.floorDiv(player.getBlockZ(), side);
        int next = Math.abs(x) < 16 && Math.abs(z) < 16 ? 16 : x + 1;
        var target = landing(level, current, next, z, current == BackroomsLevel.HOTEL && player.getY() < 1);
        if (target == null) return run.fail("The next doorway is blocked or outside the border.");
        if (!move(player, level, target, 0, 0)) return run.fail("Teleport failed.");
        return run.success(Text.tr(current.title) + Text.pick(" · room ", " · комната ") + next + ", " + z + Text.pick(" · /horror backrooms leave to return", " · для возврата введите /horror backrooms leave"));
    }

    static String escape(ServerPlayer player) {
        if (!inside(player.level()) || !player.isAlive())
            return "Emergency exit is only available in the Backrooms.";
        return exit(player, TeleportTransition.createDefault(player, TeleportTransition.DO_NOTHING));
    }

    static String respawn(ServerPlayer player) {
        // Resolve a bed or anchor without consuming charges or changing the player's saved spawn.
        var spawn = player.findRespawnPositionAndUseSpawnBlock(false, TeleportTransition.DO_NOTHING);
        return inside(spawn.newLevel()) ? escape(player) : exit(player, spawn);
    }

    private static String exit(ServerPlayer player, TeleportTransition spawn) {
        if (inside(spawn.newLevel())
                || !move(player, spawn.newLevel(), spawn.position(), spawn.yRot(), spawn.xRot()))
            return "World spawn unavailable.";
        player.level().getServer().overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).set(player, null);
        return null;
    }

    public static boolean inside(ServerLevel level) {
        return level.getChunkSource().getGenerator() instanceof BackroomsGenerator;
    }

    private static final ScopedValue<ServerLevel> BREAKING = ScopedValue.newInstance();

    public static boolean breakBlock(ServerLevel world, java.util.function.BooleanSupplier action) {
        return ScopedValue.where(BREAKING, world).call(action::getAsBoolean);
    }

    public static boolean breaking(ServerLevel world) {
        return BREAKING.isBound() && BREAKING.get() == world;
    }

    // Persist the pending recovery if the player disconnects before the next server tick.
    private static final String RESCUE = "serversidehorror.backrooms_respawn";

    public static boolean awaitingRespawn(ServerPlayer player) {
        return player.entityTags().contains(RESCUE);
    }

    public static boolean interceptDeath(ServerPlayer player) {
        if (!inside(player.level())) return false;
        player.addTag(RESCUE);
        player.setHealth(player.getMaxHealth());
        player.clearFire();
        player.setAirSupply(player.getMaxAirSupply());
        player.setTicksFrozen(0);
        TravelSafety.stopMotion(player);
        return true;
    }

    // Run outside damage processing and before level ticks, even when new trips are disabled.
    public static void recover(ServerPlayer player) {
        var level = player.level();
        boolean died = awaitingRespawn(player);
        if (!inside(level)) {
            if (died) player.removeTag(RESCUE);
            return;
        }
        int bottom = level.getMinY();
        if (!died && player.getY() >= bottom && player.getY() < bottom + BackroomsGenerator.BEDROCK_LAYERS) return;
        if (player.isSleeping()) player.stopSleepInBed(true, true);
        player.stopRiding();
        player.ejectPassengers();
        if (died) {
            player.removeAllEffects();
            player.setHealth(player.getMaxHealth());
            player.getFoodData().setFoodLevel(20);
            player.clearFire();
        } else {
            var origin = level.getServer().overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).get(player);
            if (origin != null && origin.dimension() == net.minecraft.world.level.Level.OVERWORLD
                    && leave(player) == null) return;
        }
        // An entry without a safe origin (including a future lethal entry) uses personal spawn.
        if (respawn(player) == null || escape(player) == null) player.removeTag(RESCUE);
    }

    // Find a real walkway in the selected room. Do not cut a hole or replace the authored floor.
    static Vec3 landing(ServerLevel world, BackroomsLevel level, int rx, int rz, boolean boiler) {
        boolean start = rx == 0 && rz == 0;
        if (start && !boiler && TravelSafety.clear(world, level.start, false)) return level.start;
        int x = rx * VanillaBackrooms.SIDE + 24, z = rz * VanillaBackrooms.SIDE + 24;
        int floor = boiler ? -4 : start ? (int)level.start.y : 2;
        for (int radius = 0; radius <= 18; radius++) {
            for (int i = -radius; i <= radius; i++) for (int j = -radius; j <= radius; j++) {
                if (Math.max(Math.abs(i), Math.abs(j)) != radius) continue;
                for (int h = 0; h <= 2; h++) {
                    int y = floor + h;
                    var feet = new BlockPos(x+i,y,z+j);
                    world.getChunkAt(feet);
                    if (world.getBlockState(feet.below()).is(Blocks.BEDROCK)
                            || world.getBlockState(feet).is(Blocks.STRUCTURE_VOID)
                            || world.getBlockState(feet.above()).is(Blocks.STRUCTURE_VOID)) continue;
                    var target = Vec3.atBottomCenterOf(feet);
                    if (TravelSafety.clear(world, target, false)) return target;
                }
            }
        }
        return null;
    }

    static boolean visit(EventRun run, BackroomsLevel target, boolean boiler) {
        return visit(run, target, boiler, new BackroomsReturns.Origin(run.player));
    }

    static boolean visit(EventRun run, BackroomsLevel target, boolean boiler, BackroomsReturns.Origin origin) {
        var player = run.player;
        if (!options().levels().contains(target.number) || boiler && !options().boiler())
            return run.fail("Level disabled.");
        var current = BackroomsLevel.current(player.level());
        if (current == target && (current != BackroomsLevel.HOTEL || boiler == (player.getY() < 1)))
            return run.fail("Already here. Use /horror backrooms next or /horror backrooms room.");
        if (!TravelSafety.ready(player)) return run.fail("Stand up and dismount before travelling.");
        var server = player.level().getServer();
        var destination = server.getLevel(target.key);
        if (destination == null || BackroomsLevel.current(destination) != target
                || ((BackroomsGenerator)destination.getChunkSource().getGenerator()).source == null)
            return run.fail("The world is unavailable.");
        var landing = landing(destination, target, 0, 0, boiler);
        if (landing == null) return run.fail(Text.tr(target.title) + Text.pick(" entrance blocked.", " · вход перекрыт."));
        boolean outside = !inside(player.level());
        if (!move(player, destination, landing, player.getYRot(), player.getXRot())) return run.fail("Teleport failed.");
        if (outside) server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).set(player, origin);
        String title = boiler ? "Level 5 - Boiler Room" : target.title;
        return run.success(Text.tr(title) + " · /horror backrooms next · /horror backrooms leave");
    }

    static String leave(ServerPlayer player) {
        if (!inside(player.level())) return "You are outside the Backrooms.";
        if (!TravelSafety.ready(player)) return "Stand up and dismount before travelling.";
        var server = player.level().getServer();
        var data = server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var saved = data.get(player);
        if (saved == null) return "No saved return point. Use /horror backrooms spawn.";
        var destination = server.getLevel(saved.dimension());
        if (destination == null || !TravelSafety.clear(destination, saved.pos(), player.getAbilities().flying))
            return "Return point blocked. Use /horror backrooms spawn.";
        if (!move(player, destination, saved.pos(), saved.yaw(), saved.pitch())) return "Teleport failed.";
        data.set(player, null);
        return null;
    }

    private static boolean move(ServerPlayer player, ServerLevel level, Vec3 target, float yaw, float pitch) {
        PlayerEvents.stop(player);
        if (!player.teleportTo(level, target.x, target.y, target.z, Set.of(), yaw, pitch, true)) return false;
        TravelSafety.stopMotion(player);
        return true;
    }
}
