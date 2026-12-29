package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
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
        boolean allowNew = settings.enabled && settings.manual && settings.family(EventId.Family.TRAVEL)
                && settings.capabilities.travel() && rule.enabled() && rule.manual();
        var options = (Tuning.Travel)rule.tuning();
        var source = allowNew && !options.levels().isEmpty() ? VanillaBackrooms.load() : null;
        var root = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(Constants.MOD_ID);
        for (var level : BackroomsLevel.values()) {
            var id = level.key.identifier();
            var stem = ResourceKey.create(Registries.LEVEL_STEM, id);
            if (original.stream().anyMatch(e -> e.getKey().equals(stem))) continue;
            if (source != null && options.levels().contains(level.number) || Files.isDirectory(root.resolve(id.getPath())))
                levels.add(Map.entry(stem, new LevelStem(type, new BackroomsGenerator(registries, seed, level, source))));
        }
        // Keep old saves available for players who logged out there. No command targets these keys.
        for (String path : java.util.List.of("backrooms", "backrooms_1", "backrooms_2", "backrooms_3",
                "backrooms_4", "backrooms_5", "backrooms_boiler")) {
            if (!Files.isDirectory(root.resolve(path))) continue;
            var stem = ResourceKey.create(Registries.LEVEL_STEM, Identifier.fromNamespaceAndPath(Constants.MOD_ID, path));
            if (original.stream().noneMatch(e -> e.getKey().equals(stem)))
                levels.add(Map.entry(stem, new LevelStem(type, new BackroomsGenerator(registries, seed, null, null))));
        }
        return levels;
    }

    static boolean request(EventRun run) { return visit(run, BackroomsLevel.LOBBY, false); }

    private static Tuning.Travel options() { return EventId.BACKROOMS.options(Tuning.Travel.class); }

    static boolean advance(EventRun run) {
        var player = run.player;
        if (!options().next()) return run.fail("Next level disabled.");
        var level = BackroomsLevel.current(player.level());
        if (level == null && inside(player.level())) return visit(run, BackroomsLevel.LOBBY, false);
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
        if (!options().levels().contains(current.number)
                || current == BackroomsLevel.HOTEL && player.getY() < 1 && !options().boiler())
            return run.fail("Level disabled. Use /horror backrooms leave.");
        if (!TravelSafety.ready(player)) return run.fail("Stand up and dismount before travelling.");

        // Skip the entrance's already generated surroundings once, then explore adjacent rooms.
        var generator = (BackroomsGenerator)level.getChunkSource().getGenerator();
        if (generator.source == null) return run.fail(missingData());
        int side = VanillaBackrooms.SIDE;
        int x = Math.floorDiv(player.getBlockX(), side);
        int z = Math.floorDiv(player.getBlockZ(), side);
        int next = Math.abs(x) < 16 && Math.abs(z) < 16 ? 16 : x + 1;
        var target = landing(level, current, next, z, current == BackroomsLevel.HOTEL && player.getY() < 1);
        if (target == null) return run.fail("The next doorway is blocked or outside the border.");
        if (!move(player, level, target, 0, 0)) return run.fail("Teleport failed.");
        return run.success(Text.tr(current.title) + Text.pick(" · room ", " · комната ") + next + ", " + z + Text.pick(" · /horror backrooms leave to return", " · для возврата введите /horror backrooms leave"));
    }

    private static String missingData() {
        return Text.pick("Vanilla Backrooms data unavailable. Check config/", "Нет данных Vanilla Backrooms. Проверьте config/")
                + VanillaBackrooms.FILE + Text.pick(" and restart.", " и перезапустите сервер.");
    }

    static int escape(ServerPlayer player) {
        if (!inside(player.level()) || !player.isAlive())
            return fail(player, "Emergency exit is only available in the Backrooms.");
        var spawn = TeleportTransition.createDefault(player, TeleportTransition.DO_NOTHING);
        if (inside(spawn.newLevel())
                || !move(player, spawn.newLevel(), spawn.position(), spawn.yRot(), spawn.xRot()))
            return fail(player, "World spawn unavailable.");
        player.level().getServer().overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).set(player, null);
        player.sendSystemMessage(Text.component("Left the Backrooms for world spawn."));
        return 1;
    }

    private static int fail(ServerPlayer player, String reason) {
        player.sendSystemMessage(Text.component(reason));
        return 0;
    }

    private static boolean inside(ServerLevel level) {
        return level.getChunkSource().getGenerator() instanceof BackroomsGenerator;
    }

    // Find a real walkway in the selected room. Do not cut a hole or replace the authored floor.
    static Vec3 landing(ServerLevel world, BackroomsLevel level, int rx, int rz, boolean boiler) {
        boolean start = rx == 0 && rz == 0;
        if (start && !boiler && TravelSafety.clear(world, level.start, false)) return level.start;
        int x = rx * VanillaBackrooms.SIDE + 24, z = rz * VanillaBackrooms.SIDE + 24;
        int floor = boiler ? -4 : (start && level == BackroomsLevel.GARAGE ? 14 : 2);
        for (int radius = 0; radius <= 18; radius++) {
            for (int i = -radius; i <= radius; i++) for (int j = -radius; j <= radius; j++) {
                if (Math.max(Math.abs(i), Math.abs(j)) != radius) continue;
                for (int h = 0; h <= 2; h++) {
                    int y = floor + h;
                    var feet = new BlockPos(x+i,y,z+j);
                    world.getChunkAt(feet);
                    if (world.getBlockState(feet.below()).is(Blocks.BEDROCK)) continue;
                    var target = Vec3.atBottomCenterOf(feet);
                    if (TravelSafety.clear(world, target, false)) return target;
                }
            }
        }
        return null;
    }

    static boolean visit(EventRun run, BackroomsLevel target, boolean boiler) {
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
            return run.fail(missingData());
        var landing = landing(destination, target, 0, 0, boiler);
        if (landing == null) return run.fail(Text.tr(target.title) + Text.pick(" entrance blocked.", " · вход перекрыт."));
        boolean outside = !inside(player.level());
        var origin = new BackroomsReturns.Origin(player);
        if (!move(player, destination, landing, 0, 0)) return run.fail("Teleport failed.");
        if (outside) server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).set(player, origin);
        String title = boiler ? "Level 5 - Boiler Room" : target.title;
        return run.success(Text.tr(title) + " · /horror backrooms next · /horror backrooms leave");
    }

    static int leave(ServerPlayer player) {
        if (!inside(player.level())) return fail(player, "You are outside the Backrooms.");
        if (!TravelSafety.ready(player)) return fail(player, "Stand up and dismount before travelling.");
        var server = player.level().getServer();
        var data = server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var saved = data.get(player);
        if (saved == null) return fail(player, "No saved return point. Use /horror backrooms spawn.");
        var destination = server.getLevel(saved.dimension());
        if (destination == null || !TravelSafety.clear(destination, saved.pos(), player.getAbilities().flying))
            return fail(player, "Return point blocked. Use /horror backrooms spawn.");
        if (!move(player, destination, saved.pos(), saved.yaw(), saved.pitch())) return fail(player, "Teleport failed.");
        data.set(player, null);
        player.sendSystemMessage(Text.component("Returned from the Backrooms."));
        return 1;
    }

    private static boolean move(ServerPlayer player, ServerLevel level, Vec3 target, float yaw, float pitch) {
        PlayerEvents.stop(player);
        if (!player.teleportTo(level, target.x, target.y, target.z, Set.of(), yaw, pitch, true)) return false;
        TravelSafety.stopMotion(player);
        return true;
    }
}
