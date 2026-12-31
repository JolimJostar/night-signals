package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.PlayerSaveAccessor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.util.Util;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.Vec3;
import smoke.SavedWorld;

/** Start the same autosave in separate JVMs with and without the release installed. */
public final class RemovalCheck {
    private static final long NIGHT_START = 9321;

    /** Leave a real save, including a player file written during a shared visit, for a vanilla JVM. */
    static void prepare(ServerPlayer player) throws Exception {
        var level = player.level();
        var server = level.getServer();
        var at = player.blockPosition();
        prepareWorld(player, at);
        var clocks = server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK);
        var manager = server.clockManager();
        manager.setPaused(clocks.getOrThrow(WorldClocks.THE_END), true);
        manager.setRate(clocks.getOrThrow(WorldClocks.OVERWORLD), 1.25f);
        server.getWorldData().overworldData().setGameTime(NIGHT_START);
        SettingsCheck.require(NightClock.freeze(level, EventCause.MANUAL), "start Long Night for removal");
        var outsidePearl = new ThrownEnderpearl(level, player, new ItemStack(Items.ENDER_PEARL));
        player.registerEnderPearl(outsidePearl);
        SettingsCheck.require(BackroomsCheck.command(player, "") == 1 && Backrooms.inside(player.level()),
                "player enters temporary world before save");
        savePendingDeath(server, at);
        rejectTemporarySpawns(player);
        var insidePearl = new ThrownEnderpearl(player.level(), player, new ItemStack(Items.ENDER_PEARL));
        player.registerEnderPearl(insidePearl);
        player.addTag(BackroomsRecovery.RESPAWN);
        player.setDeltaMovement(0, -3, 0);
        player.fallDistance = 28;
        ((PlayerSaveAccessor) server.getPlayerList()).nightSignalsSave(player);
        SettingsCheck.require(player.getEnderPearls().containsAll(List.of(insidePearl, outsidePearl)),
                "player save leaves live pearls alone");
        player.deregisterEnderPearl(insidePearl);
        player.deregisterEnderPearl(outsidePearl);
        server.getWorldData().overworldData().setGameTime(NIGHT_START + 180);
        server.saveAllChunks(true, true, true);
        SettingsCheck.require(manager.getInstance(clocks.getOrThrow(WorldClocks.OVERWORLD)).isPaused()
                && Backrooms.inside(player.level()), "saving leaves the live encounter intact");
        System.out.println("NIGHTCHECK OK removal fixture saved inside the maze during Long Night");
    }

    private static void prepareWorld(ServerPlayer player, BlockPos at) throws Exception {
        var level = player.level();
        var server = level.getServer();
        var board = server.getScoreboard();
        board.addPlayerToTeam(player.getScoreboardName(), board.addPlayerTeam("fixture"));
        var other = new ServerPlayer(server, level, SavedWorld.NEIGHBOR, ClientInformation.createDefault());
        level.setBlock(at.west(3).below(), Blocks.STONE.defaultBlockState(), Placement.FLAGS);
        other.snapTo(Vec3.atBottomCenterOf(at.west(3)), 0, 0);
        other.getInventory().setItem(4, new ItemStack(Items.AMETHYST_SHARD));
        other.addTag("unchanged");
        ((PlayerSaveAccessor) server.getPlayerList()).nightSignalsSave(other);
        try (var settings = new TestSettings()) {
            settings.only().set("events.dungeon.tuning.floorY", 219)
                    .set("events.dungeon.tuning.maxCandidates", 1).apply();
            var op = server.createCommandSourceStack().withEntity(player);
            var commands = server.getCommands().getDispatcher();
            for (var command : List.of("horror dungeon", "horror bedrock")) {
                SettingsCheck.require(commands.execute(command, op) == 1 && commands.execute("horror back", op) == 1
                        && player.blockPosition().equals(at), "keep vanilla edit after " + command);
            }
        }
        Profiles.rememberSkin(player);
        bedSign(player, at);
        survivor(player, at.east(4).north(3));
        var chest = at.east(2);
        SettingsCheck.require(level.isEmptyBlock(chest), "unused chest fixture");
        level.setBlock(chest, Blocks.CHEST.defaultBlockState(), Placement.FLAGS);
        ((ChestBlockEntity) level.getBlockEntity(chest)).setItem(7, new ItemStack(Items.EMERALD, 13));
        player.getInventory().setItem(22, new ItemStack(Items.GOLD_INGOT, 11));
        player.getEnderChestInventory().setItem(8, new ItemStack(Items.DIAMOND, 7));
        player.giveExperiencePoints(329);
        player.setRespawnPosition(new ServerPlayer.RespawnConfig(
                LevelData.RespawnData.of(level.dimension(), at, 0, 0), true), false);
        var spawn = at.south(5);
        level.setBlock(spawn.below(), Blocks.STONE.defaultBlockState(), Placement.FLAGS);
        server.setRespawnData(LevelData.RespawnData.of(level.dimension(), spawn, 0, 0));
    }

    private static void rejectTemporarySpawns(ServerPlayer player) throws Exception {
        var server = player.level().getServer();
        var tempSpawn = LevelData.RespawnData.of(player.level().dimension(), player.blockPosition(), 0, 0);
        var outsideSpawn = server.getRespawnData();
        var home = player.getRespawnConfig();
        var source = server.createCommandSourceStack().withLevel(player.level()).withEntity(player);
        var commands = server.getCommands().getDispatcher();
        SettingsCheck.require(commands.execute("setworldspawn", source) == 0
                && commands.execute("spawnpoint", source) == 0, "no permanent spawn commands inside a visit");
        server.setRespawnData(tempSpawn);
        player.setRespawnPosition(new ServerPlayer.RespawnConfig(tempSpawn, true), false);
        SettingsCheck.require(home.equals(player.getRespawnConfig()) && outsideSpawn.equals(server.getRespawnData()),
                "permanent spawn points retained");
    }

    private static void bedSign(ServerPlayer player, BlockPos at) throws Exception {
        var world = player.level();
        var head = at.north(5);
        var source = at.east(5);
        var bed = Blocks.BED.red().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        for (var pos : List.of(head, head.south(), head.south(2), source))
            world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Placement.FLAGS);
        world.setBlock(head, bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD), Placement.FLAGS);
        world.setBlock(head.south(), bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT), Placement.FLAGS);
        player.setRespawnPosition(new ServerPlayer.RespawnConfig(
                LevelData.RespawnData.of(world.dimension(), head, 0, 0), false), false);
        world.setBlock(source, Blocks.OAK_SIGN.defaultBlockState(), Placement.FLAGS);
        var sign = (SignBlockEntity) world.getBlockEntity(source);
        sign.setAllowedPlayerEditor(player.getUUID());
        var blank = FilteredText.passThrough("");
        sign.updateSignText(player, SignTextSlot.FRONT, List.of(FilteredText.passThrough("Home"), blank, blank,
                FilteredText.fullyFiltered("Private")));
        var server = world.getServer();
        SettingsCheck.require(server.getCommands().getDispatcher().execute("horror bedsign",
                server.createCommandSourceStack().withEntity(player)) == 1, "save a shared sign with both text variants");
    }

    private static void survivor(ServerPlayer player, BlockPos pos) {
        var world = player.level();
        world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Placement.FLAGS);
        var mob = new Zombie(world);
        mob.setUUID(SavedWorld.SURVIVOR);
        mob.snapTo(Vec3.atBottomCenterOf(pos), 0, 0);
        mob.setPersistenceRequired();
        AttackWave.configure(mob);
        var data = world.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        SettingsCheck.require(data.hordes.enlist(player.getUUID(), mob, world::addFreshEntity), "save a surviving wave mob");
    }

    private static void savePendingDeath(MinecraftServer server, BlockPos at) throws Exception {
        var level = server.overworld();
        var home = at.west(5);
        level.setBlock(home.below(), Blocks.STONE.defaultBlockState(), Placement.FLAGS);
        var player = BackroomsCheck.player(server, SavedWorld.RESPAWNING, at);
        try {
            player.getInventory().setItem(9, new ItemStack(Items.COPPER_INGOT, 21));
            player.giveExperiencePoints(43);
            player.setRespawnPosition(new ServerPlayer.RespawnConfig(
                    LevelData.RespawnData.of(level.dimension(), home, 0, 0), true), false);
            SettingsCheck.require(BackroomsCheck.command(player, " 2") == 1, "second visitor in another level");
            player.kill(player.level());
            SettingsCheck.require(player.isAlive() && BackroomsRecovery.of(player).awaitingRespawn(),
                    "pending death just before saving");
            ((PlayerSaveAccessor) server.getPlayerList()).nightSignalsSave(player);
        } finally {
            PlayerEvents.stop(player);
            server.getPlayerList().getPlayers().remove(player);
            TestSettings.operator(player, false);
            player.level().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
    }

    public static void resume() throws Exception {
        String profile = System.getProperty("nightsignalsTest.profile");
        boolean enabled = "resume".equals(profile);
        try (var storage = LevelStorageSource.createDefault(Path.of("resume")).createAccess("gametestworld");
             var server = SavedWorld.reopen(storage)) {
            var world = server.overworld();
            var data = world.getDataStorage().get(SavedDataHorror.TYPE);
            var clocks = server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK);
            var clock = server.clockManager().getInstance(clocks.getOrThrow(WorldClocks.OVERWORLD));
            SettingsCheck.require(Settings.current().enabled == enabled && data != null
                    && data.getLongNight() == enabled && data.nightStart() == (enabled ? NIGHT_START : -1)
                    && world.getGameTime() >= NIGHT_START + 180
                    && clock.isPaused() == enabled && clock.rate() == 1.25f, "Long Night after " + profile);
            var at = new BlockPos(40, 80, 40);
            world.waitForEntities(world.getChunkAt(at).getPos(), 0);
            SettingsCheck.require(world.getEntity(SavedWorld.SURVIVOR) instanceof Zombie mob && data.resumeHorde(mob)
                    && data.hordes.survivors(SavedWorld.VISITOR.id()).contains(mob), "restore the saved mob to its owner");

            var saved = SavedWorld.read(storage, SavedWorld.VISITOR);
            var player = SavedWorld.load(server, SavedWorld.VISITOR, saved);
            SavedWorld.restorePearls(server, player, saved);
            var signs = SignHistory.of(player).messages(player.getUUID());
            SettingsCheck.require(signs.size() == 1 && signs.getFirst().lines().getLast().equals("Private")
                    && signs.getFirst().filtered().getLast().isEmpty()
                    && ProfileStore.of(server).known(SavedWorld.VISITOR.name()).isPresent(), "read filtered sign and profile");
            var returns = BackroomsReturns.of(player);
            SettingsCheck.require(returns.get(player) != null && saved.getBooleanOr(BackroomsRecovery.RETURN, false),
                    "visitor and origin survive shutdown");
            BackroomsRecovery.of(player).joined(player);
            SettingsCheck.require(returns.get(player) == null && player.level() == world
                    && player.position().equals(Vec3.atBottomCenterOf(at))
                    && player.entityTags().contains(BackroomsRecovery.RESPAWN), "consume return without touching player tags");
            SavedWorld.logout(server, player);
            SettingsCheck.require(!SavedWorld.read(storage, SavedWorld.VISITOR).contains(BackroomsRecovery.RETURN),
                    "subsequent outside save has no recovery marker");
            var other = SavedWorld.load(server, SavedWorld.RESPAWNING, SavedWorld.read(storage, SavedWorld.RESPAWNING));
            SavedWorld.attach(server, other);
            SettingsCheck.require(BackroomsRecovery.of(other).awaitingRespawn(), "pending death restored");
            BackroomsRecovery.of(other).joined(other);
            SettingsCheck.require(other.blockPosition().equals(at.west(5))
                    && returns.get(other) == null && !BackroomsRecovery.of(other).awaitingRespawn()
                    && other.getInventory().getItem(9).getCount() == 21 && other.totalExperience == 43,
                    "recover pending death at personal spawn even if disabled");
            SavedWorld.logout(server, other);
            NightClock.release(world);
            SettingsCheck.require(!clock.isPaused() && !data.getLongNight()
                    && server.clockManager().getInstance(clocks.getOrThrow(WorldClocks.THE_END)).isPaused(),
                    "release just the owned pause");
            if (enabled) {
                // Close the server while two levels are still registered. No retirement tick runs.
                var visits = BackroomsVisit.of(server);
                for (var area : List.of(BackroomsLevel.LOBBY, BackroomsLevel.HOTEL)) {
                    var maze = visits.open(area, player.getUUID());
                    SettingsCheck.require(maze != null, "live level before shutdown " + area);
                    maze.getChunkAt(BlockPos.ZERO);
                }
            }
        } finally {
            Util.shutdownExecutors();
        }
        try (var visits = Files.list(Path.of("resume", "gametestworld", "night-signals-visits"))) {
            SettingsCheck.require(visits.findAny().isEmpty(), "all temporary levels closed before visit deletion");
        }
        System.out.println("NIGHTCHECK RESUME PASS " + profile);
    }
}
