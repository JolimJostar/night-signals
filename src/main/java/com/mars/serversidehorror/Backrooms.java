package com.mars.serversidehorror;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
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
        for (var level : BackroomsLevel.values()) {
            var stem = ResourceKey.create(Registries.LEVEL_STEM, level.key.identifier());
            if (original.stream().anyMatch(e -> e.getKey().equals(stem))) continue;
            var generator = new BackroomsGenerator(registries, seed, level, ServersideHorrorConfig.backrooms_extra_layouts);
            levels.add(Map.entry(stem, new LevelStem(type, generator)));
        }
        return levels;
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        var root = literal("backrooms")
                .executes(c -> visit(c.getSource().getPlayerOrException(), BackroomsLevel.LOBBY))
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
        return root.then(selector);
    }

    private static int advance(ServerPlayer player) {
        var level = BackroomsLevel.current(player.level());
        if (level == null) return fail(player, "Enter with /horror backrooms first.");
        return visit(player, level.next());
    }

    private static int nextRoom(ServerPlayer player) {
        var level = player.level();
        var current = BackroomsLevel.current(level);
        if (current == null) return fail(player, "Enter with /horror backrooms first.");
        if (!ready(player)) return fail(player, "Stand up and dismount before travelling.");

        // Skip the entrance's already generated surroundings once, then explore adjacent rooms.
        int side = current == BackroomsLevel.LOBBY ? BackroomsLayout.SIDE : BackroomsRooms.SIDE;
        int x = Math.floorDiv(player.getBlockX(), side);
        int z = Math.floorDiv(player.getBlockZ(), side);
        int next = Math.abs(x) < 16 && Math.abs(z) < 16 ? 16 : x + 1;
        var target = entrance(level, current).add(next * side, 0, z * side);
        if (!clear(level, target, false)) return fail(player, "The next doorway is blocked or outside the border.");
        if (!move(player, level, target, 0, 0)) return fail(player, "Teleport failed.");
        player.sendSystemMessage(Component.literal(current.title + " · room " + next + ", " + z + " · /horror backrooms leave to return"));
        return 1;
    }

    private static boolean ready(ServerPlayer player) {
        return player.isAlive() && !player.isSleeping() && !player.isPassenger() && !player.isVehicle();
    }

    private static int escape(ServerPlayer player) {
        if (BackroomsLevel.current(player.level()) == null || !player.isAlive())
            return fail(player, "Emergency exit is only available in the Backrooms.");
        var spawn = TeleportTransition.createDefault(player, TeleportTransition.DO_NOTHING);
        if (BackroomsLevel.current(spawn.newLevel()) != null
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

    private static Vec3 entrance(ServerLevel level, BackroomsLevel area) {
        int y = level.getMinY() + 2;
        return area == BackroomsLevel.LOBBY ? new Vec3(8.5, y, 1.5) : new Vec3(15.5, y, 2.5);
    }

    private static int visit(ServerPlayer player, BackroomsLevel target) {
        var current = BackroomsLevel.current(player.level());
        if (current == target) return fail(player, "Already here. Use /horror backrooms next or /horror backrooms room.");
        if (!ready(player)) return fail(player, "Stand up and dismount before travelling.");
        var server = player.level().getServer();
        var destination = server.getLevel(target.key);
        if (destination == null || BackroomsLevel.current(destination) != target)
            return fail(player, target.title + " is unavailable.");
        var landing = entrance(destination, target);
        if (!clear(destination, landing, false)) return fail(player, target.title + " entrance blocked.");
        var origin = new BackroomsReturns.Origin(player);
        // Face the machinery and the office bays instead of looking straight down every aisle.
        float yaw = switch (target) {
            case STATION, OFFICE, BOILER -> 44;
            case HOTEL, GARAGE -> 18;
            default -> 0;
        };
        if (!move(player, destination, landing, yaw, target == BackroomsLevel.BOILER ? -16 : 0))
            return fail(player, "Teleport failed.");
        // The first outside location remains the return point for the entire tour.
        if (current == null)
            server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).set(player, origin);
        player.sendSystemMessage(Component.literal(target.title + " · /horror backrooms next · /horror backrooms leave"));
        return 1;
    }

    private static int leave(ServerPlayer player) {
        if (BackroomsLevel.current(player.level()) == null) return fail(player, "You are outside the Backrooms.");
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
