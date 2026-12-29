package com.mars.serversidehorror;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static net.minecraft.commands.Commands.literal;

public final class Backrooms {

    // Supply a runtime level to vanilla's creation loop without changing saved generator codecs.
    public static Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> levels(MinecraftServer server,
            Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> original) {
        var levels = new LinkedHashSet<>(original);
        var registries = server.registryAccess();
        var type = registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD);
        long seed = server.getWorldGenSettings().options().seed();
        var source = VanillaBackrooms.load();
        var root = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(Constants.MOD_ID);
        for (var level : BackroomsLevel.values()) {
            var id = level.key.identifier();
            var stem = ResourceKey.create(Registries.LEVEL_STEM, id);
            if (original.stream().anyMatch(e -> e.getKey().equals(stem))) continue;
            if (source != null || Files.isDirectory(root.resolve(id.getPath())))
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

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = literal("backrooms")
                .executes(c -> visit(c.getSource().getPlayerOrException(), BackroomsLevel.LOBBY))
                .then(literal("boiler").executes(c -> visit(c.getSource().getPlayerOrException(), BackroomsLevel.HOTEL, true)))
                .then(literal("next").executes(c -> advance(c.getSource().getPlayerOrException())))
                .then(literal("room").executes(c -> nextRoom(c.getSource().getPlayerOrException())))
                .then(literal("leave").executes(c -> leave(c.getSource().getPlayerOrException())))
                .then(literal("spawn").executes(c -> escape(c.getSource().getPlayerOrException())));
        var selector = literal("level");
        for (var level : BackroomsLevel.values()) {
            var child = literal(level.command).executes(c -> visit(c.getSource().getPlayerOrException(), level));
            root.then(child);
            selector.then(child);
        }
        selector.then(literal("boiler").executes(c -> visit(c.getSource().getPlayerOrException(), BackroomsLevel.HOTEL, true)));
        return root.then(selector);
    }

    private static int advance(ServerPlayer player) {
        var level = BackroomsLevel.current(player.level());
        if (level == null && inside(player.level())) return visit(player, BackroomsLevel.LOBBY);
        if (level == null) return fail(player, "Enter with /horror backrooms first.");
        if (level == BackroomsLevel.HOTEL && player.getY() >= 1)
            return visit(player, level, true);
        return visit(player, level.next());
    }

    private static int nextRoom(ServerPlayer player) {
        var level = player.level();
        var current = BackroomsLevel.current(level);
        if (current == null) return fail(player, "Enter with /horror backrooms first.");
        if (!ready(player)) return fail(player, "Stand up and dismount before travelling.");

        // Skip the entrance's already generated surroundings once, then explore adjacent rooms.
        var generator = (BackroomsGenerator)level.getChunkSource().getGenerator();
        if (generator.source == null) return missing(player);
        int side = VanillaBackrooms.SIDE;
        int x = Math.floorDiv(player.getBlockX(), side);
        int z = Math.floorDiv(player.getBlockZ(), side);
        int next = Math.abs(x) < 16 && Math.abs(z) < 16 ? 16 : x + 1;
        var target = landing(level, current, next, z, current == BackroomsLevel.HOTEL && player.getY() < 1);
        if (target == null) return fail(player, "The next doorway is blocked or outside the border.");
        if (!move(player, level, target, 0, 0)) return fail(player, "Teleport failed.");
        player.sendSystemMessage(Component.literal(current.title + " · room " + next + ", " + z + " · /horror backrooms leave to return"));
        return 1;
    }

    private static boolean ready(ServerPlayer player) {
        return player.isAlive() && !player.isSleeping() && !player.isPassenger() && !player.isVehicle();
    }

    private static int escape(ServerPlayer player) {
        if (!inside(player.level()) || !player.isAlive())
            return fail(player, "Emergency exit is only available in the Backrooms.");
        var spawn = TeleportTransition.createDefault(player, TeleportTransition.DO_NOTHING);
        if (inside(spawn.newLevel())
                || !move(player, spawn.newLevel(), spawn.position(), spawn.yRot(), spawn.xRot()))
            return fail(player, "World spawn unavailable.");
        player.level().getServer().overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).set(player, null);
        player.sendSystemMessage(Component.literal("Left the Backrooms for world spawn."));
        return 1;
    }

    private static int fail(ServerPlayer player, String reason) {
        player.sendSystemMessage(Component.literal(reason));
        return 0;
    }

    private static boolean inside(ServerLevel level) {
        return level.getChunkSource().getGenerator() instanceof BackroomsGenerator;
    }

    private static int missing(ServerPlayer player) {
        return fail(player, "Vanilla Backrooms data unavailable. Check config/" + VanillaBackrooms.FILE + " and restart.");
    }

    // Find a real walkway in the selected room. Do not cut a hole or replace the authored floor.
    static Vec3 landing(ServerLevel world, BackroomsLevel level, int rx, int rz, boolean boiler) {
        boolean start = rx == 0 && rz == 0;
        if (start && !boiler && clear(world, level.start, false)) return level.start;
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
                    if (clear(world, target, false)) return target;
                }
            }
        }
        return null;
    }

    private static int visit(ServerPlayer player, BackroomsLevel target) {
        return visit(player, target, false);
    }

    private static int visit(ServerPlayer player, BackroomsLevel target, boolean boiler) {
        var current = BackroomsLevel.current(player.level());
        if (current == target && (current != BackroomsLevel.HOTEL || boiler == (player.getY() < 1)))
            return fail(player, "Already here. Use /horror backrooms next or /horror backrooms room.");
        if (!ready(player)) return fail(player, "Stand up and dismount before travelling.");
        var server = player.level().getServer();
        var destination = server.getLevel(target.key);
        if (destination == null || BackroomsLevel.current(destination) != target
                || ((BackroomsGenerator)destination.getChunkSource().getGenerator()).source == null)
            return missing(player);
        var landing = landing(destination, target, 0, 0, boiler);
        if (landing == null) return fail(player, target.title + " entrance blocked.");
        boolean outside = !inside(player.level());
        var origin = new BackroomsReturns.Origin(player);
        if (!move(player, destination, landing, 0, 0)) return fail(player, "Teleport failed.");
        if (outside) server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).set(player, origin);
        String title = boiler ? "Level 5 - Boiler Room" : target.title;
        player.sendSystemMessage(Component.literal(title + " · /horror backrooms next · /horror backrooms leave"));
        return 1;
    }

    private static int leave(ServerPlayer player) {
        if (!inside(player.level())) return fail(player, "You are outside the Backrooms.");
        if (!ready(player)) return fail(player, "Stand up and dismount before travelling.");
        var server = player.level().getServer();
        var data = server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var saved = data.get(player);
        if (saved == null) return fail(player, "No saved return point. Use /horror backrooms spawn.");
        var destination = server.getLevel(saved.dimension());
        if (destination == null || !clear(destination, saved.pos(), player.getAbilities().flying))
            return fail(player, "Return point blocked. Use /horror backrooms spawn.");
        if (!move(player, destination, saved.pos(), saved.yaw(), saved.pitch())) return fail(player, "Teleport failed.");
        data.set(player, null);
        player.sendSystemMessage(Component.literal("Returned from the Backrooms."));
        return 1;
    }

    private static boolean clear(ServerLevel level, Vec3 target, boolean flying) {
        var pos = BlockPos.containing(target);
        if (!level.getWorldBorder().isWithinBounds(pos) || level.isOutsideBuildHeight(pos)) return false;
        level.getChunkAt(pos);
        var bounds = new AABB(target.x - .3, target.y, target.z - .3, target.x + .3, target.y + 1.8, target.z + .3);
        return level.noCollision(bounds)
                && level.getFluidState(pos).isEmpty() && level.getFluidState(pos.above()).isEmpty()
                && (flying || !level.noCollision(bounds.move(0, -.1, 0)));
    }

    private static boolean move(ServerPlayer player, ServerLevel level, Vec3 target, float yaw, float pitch) {
        PlayerEvents.stop(player);
        if (!player.teleportTo(level, target.x, target.y, target.z, Set.of(), yaw, pitch, true)) return false;
        player.resetFallDistance();
        player.setDeltaMovement(Vec3.ZERO);
        return true;
    }
}
