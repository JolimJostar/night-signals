package com.mars.serversidehorror;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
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
    private static final Identifier ID = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "backrooms");
    static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION, ID);
    private static final ResourceKey<LevelStem> STEM = ResourceKey.create(Registries.LEVEL_STEM, ID);

    // Supply a runtime level to vanilla's creation loop without changing saved generator codecs.
    public static Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> levels(MinecraftServer server,
            Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> original) {
        if (original.stream().anyMatch(e -> e.getKey().equals(STEM))) return original;
        var levels = new LinkedHashSet<>(original);
        var registries = server.registryAccess();
        var type = registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD);
        var generator = new BackroomsGenerator(registries, server.getWorldGenSettings().options().seed(),
                ServersideHorrorConfig.backrooms_extra_layouts);
        levels.add(Map.entry(STEM, new LevelStem(type, generator)));
        return levels;
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return literal("backrooms")
                .executes(c -> travel(c.getSource().getPlayerOrException(), false))
                .then(literal("next").executes(c -> nextRoom(c.getSource().getPlayerOrException())))
                .then(literal("leave").executes(c -> travel(c.getSource().getPlayerOrException(), true)))
                .then(literal("spawn").executes(c -> escape(c.getSource().getPlayerOrException())));
    }

    private static int nextRoom(ServerPlayer player) {
        var level = player.level();
        if (!level.dimension().equals(LEVEL) || !(level.getChunkSource().getGenerator() instanceof BackroomsGenerator))
            return fail(player, "Enter Level 0 with /horror backrooms first.");
        if (!ready(player)) return fail(player, "Stand up and dismount before travelling.");

        // Skip the entrance's already generated surroundings once, then explore adjacent rooms.
        int side = BackroomsLayout.SIDE;
        int x = Math.floorDiv(player.getBlockX(), side);
        int z = Math.floorDiv(player.getBlockZ(), side);
        int next = Math.abs(x) < 16 && Math.abs(z) < 16 ? 16 : x + 1;
        var target = new Vec3(next * side + 8.5, level.getMinY() + 2, z * side + 1.5);
        if (!clear(level, target, false)) return fail(player, "The next doorway is blocked or outside the border.");
        if (!move(player, level, target, 0, 0)) return fail(player, "Teleport failed.");
        player.sendSystemMessage(Component.literal("Level 0 · room " + next + ", " + z + " · /horror backrooms leave to return"));
        return 1;
    }

    private static boolean ready(ServerPlayer player) {
        return player.isAlive() && !player.isSleeping() && !player.isPassenger() && !player.isVehicle();
    }

    private static int escape(ServerPlayer player) {
        if (!player.level().dimension().equals(LEVEL) || !player.isAlive())
            return fail(player, "Emergency exit is only available in Level 0.");
        var spawn = TeleportTransition.createDefault(player, TeleportTransition.DO_NOTHING);
        if (spawn.newLevel().dimension().equals(LEVEL)
                || !move(player, spawn.newLevel(), spawn.position(), spawn.yRot(), spawn.xRot()))
            return fail(player, "World spawn unavailable.");
        player.level().getServer().overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE).set(player, null);
        player.sendSystemMessage(Component.literal("Left Level 0 for world spawn."));
        return 1;
    }

    private static int fail(ServerPlayer player, String reason) {
        player.sendSystemMessage(Component.literal(reason));
        return 0;
    }

    private static int travel(ServerPlayer player, boolean leaving) {
        var server = player.level().getServer();
        if (player.level().dimension().equals(LEVEL) != leaving)
            return fail(player, leaving ? "You are outside Level 0." : "Already in Level 0. Use /horror backrooms next or /horror backrooms leave.");
        if (!ready(player)) return fail(player, "Stand up and dismount before travelling.");

        var data = server.overworld().getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var previous = new BackroomsReturns.Origin(player);
        var saved = data.get(player);
        ServerLevel destination;
        Vec3 target;
        float yaw = 0, pitch = 0;
        if (leaving) {
            if (saved == null) return fail(player, "No saved return point. Use /horror backrooms spawn.");
            destination = server.getLevel(saved.dimension());
            target = saved.pos();
            yaw = saved.yaw();
            pitch = saved.pitch();
        } else {
            destination = server.getLevel(LEVEL);
            if (destination == null || !(destination.getChunkSource().getGenerator() instanceof BackroomsGenerator))
                return fail(player, "Night Signals Level 0 is unavailable.");
            target = new Vec3(8.5, destination.getMinY() + 2, 1.5);
        }
        if (destination == null || !clear(destination, target, leaving && player.getAbilities().flying))
            return fail(player, leaving ? "Return point blocked. Use /horror backrooms spawn." : "Level 0 entrance blocked.");
        if (!move(player, destination, target, yaw, pitch)) return fail(player, "Teleport failed.");
        data.set(player, leaving ? null : previous);
        player.sendSystemMessage(Component.literal(leaving ? "Returned from Level 0." : "Level 0 · /horror backrooms next to explore · /horror backrooms leave to return"));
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
