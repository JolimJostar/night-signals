package smoke;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.Util;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.phys.Vec3;

/** Reopen an existing save after removal. GameTestMain would erase its universe on startup. */
public final class VanillaReopen {
    public static void main(String[] args) throws Exception {
        require(ClassLoader.getSystemResource("com/mars/serversidehorror/ServersideHorror.class") == null
                && ClassLoader.getSystemResource("net/fabricmc/loader/api/FabricLoader.class") == null,
                "vanilla classpath");
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        reopen(Path.of("."));
    }

    public static void reopen(Path universe) throws Exception {
        require(VanillaReopen.class.getResource("/com/mars/serversidehorror/ServersideHorror.class") == null,
                "Night Signals absent");
        var world = universe.resolve("gametestworld");
        require(Files.isRegularFile(world.resolve("level.dat")), "modded save present");
        try (var visits = Files.list(world.resolve("night-signals-visits"))) {
            require(visits.findAny().isEmpty(), "temporary visit removed after shutdown");
        }
        try {
            for (int pass = 0; pass < 2; pass++) {
                try (var storage = LevelStorageSource.createDefault(universe).createAccess("gametestworld");
                     var server = SavedWorld.reopen(storage)) {
                    System.out.println(pass == 0 ? "VANILLA OK no Night Signals pack dependency"
                            : "VANILLA OK reopened world resaved without Night Signals");
                    var at = new BlockPos(40, 80, 40);
                    verifyWorld(server, at);
                    verifyNeighbors(server, storage, at);
                    verifyVisitor(server, storage, at);
                    verifyClocks(server);
                    require(server.saveAllChunks(true, true, true), "vanilla resave");
                }
            }
        } finally {
            Util.shutdownExecutors();
        }
        System.out.println("VANILLA REOPEN PASS");
    }

    private static void verifyWorld(GameTestServer server, BlockPos at) {
        require(server.levelKeys().equals(Set.of(Level.OVERWORLD, Level.NETHER, Level.END)), "vanilla dimensions");
        var world = server.overworld();
        require(world.getBlockState(at.below()).is(Blocks.STONE)
                && world.getBlockEntity(at.east(2)) instanceof ChestBlockEntity chest
                && chest.getItem(7).is(Items.EMERALD) && chest.getItem(7).getCount() == 13, "protected build and chest");
        require(world.getBlockState(at.atY(319)).is(Blocks.BEDROCK)
                && world.getBlockState(at.atY(219)).is(Blocks.DEEPSLATE_BRICKS)
                && world.getBlockState(at.atY(219).offset(2, 3, 2)).is(Blocks.IRON_CHAIN),
                "permanent vanilla platform and dungeon");
        for (var pos : List.of(at.east(5), at.north(3))) {
            if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) throw new AssertionError("Sign at " + pos);
            var front = sign.getText(SignTextSlot.FRONT);
            require(front.getMessages(false).getFirst().getString().equals("Home")
                    && front.getMessages(false).getLast().getString().equals("Private")
                    && front.getMessages(true).getLast().getString().isEmpty(), "original and filtered sign text");
        }
        // Entity I/O is separate from terrain. Wait as vanilla does, without advancing the world.
        world.waitForEntities(world.getChunkAt(at).getPos(), 0);
        require(world.getEntity(SavedWorld.SURVIVOR) instanceof Zombie mob && mob.isAlive() && !mob.isNoAi()
                && mob.entityTags().contains("night_signals.wave"), "wave survivor loads as a vanilla mob");
        var team = server.getScoreboard().getPlayerTeam("fixture");
        require(team != null && server.getScoreboard().getPlayersTeam(SavedWorld.VISITOR.name()) == team,
                "server scoreboard and team membership");
    }

    private static void verifyNeighbors(GameTestServer server, LevelStorageAccess storage, BlockPos at) {
        var other = SavedWorld.load(server, SavedWorld.NEIGHBOR, SavedWorld.read(storage, SavedWorld.NEIGHBOR));
        require(other.position().equals(Vec3.atBottomCenterOf(at.west(3)))
                && other.getInventory().getItem(4).is(Items.AMETHYST_SHARD)
                && other.entityTags().contains("unchanged"), "unrelated player data");
        var pending = SavedWorld.read(storage, SavedWorld.RESPAWNING);
        var recovered = SavedWorld.load(server, SavedWorld.RESPAWNING, pending);
        // GameTestServer.startTests relocates world spawn to its random test grid after the player save.
        require(server.getRespawnData().dimension() == Level.OVERWORLD
                && pending.getStringOr("Dimension", "").equals("minecraft:overworld")
                && recovered.position().equals(Vec3.atBottomCenterOf(at.south(5)))
                && recovered.getRespawnConfig().respawnData().pos().equals(at.west(5)),
                "visitor mid-death at the world spawn used during save, personal spawn retained");
        require(recovered.isAlive() && recovered.totalExperience == 43
                && recovered.getInventory().getItem(9).is(Items.COPPER_INGOT)
                && recovered.getInventory().getItem(9).getCount() == 21,
                "visitor mid-death alive with inventory and XP preserved");
    }

    private static void verifyVisitor(GameTestServer server, LevelStorageAccess storage, BlockPos at) {
        var saved = SavedWorld.read(storage, SavedWorld.VISITOR);
        require(saved.getStringOr("Dimension", "").equals("minecraft:overworld"), "outside dimension");
        var pearls = saved.getListOrEmpty("ender_pearls");
        require(pearls.size() == 1 && pearls.getCompoundOrEmpty(0).getStringOr("ender_pearl_dimension", "")
                .equals("minecraft:overworld"), "only the outside pearl was serialized");
        var player = SavedWorld.load(server, SavedWorld.VISITOR, saved);
        SavedWorld.restorePearls(server, player, saved);
        require(player.entityTags().contains("serversidehorror.backrooms_respawn"), "unrelated player tag retained");
        require(player.position().equals(Vec3.atBottomCenterOf(at)) && player.getDeltaMovement().equals(Vec3.ZERO)
                && player.fallDistance == 0 && player.getRespawnConfig().respawnData().pos().equals(at),
                "position, motion, fall distance and respawn");
        var gold = player.getInventory().getItem(22);
        var gems = player.getEnderChestInventory().getItem(8);
        require(player.totalExperience == 329 && gold.is(Items.GOLD_INGOT) && gold.getCount() == 11
                && gems.is(Items.DIAMOND) && gems.getCount() == 7, "XP, inventory and ender chest");
        SavedWorld.logout(server, player);
        var rewritten = SavedWorld.read(storage, SavedWorld.VISITOR);
        var reloaded = SavedWorld.load(server, SavedWorld.VISITOR, rewritten);
        require(!rewritten.contains("serversidehorror.backrooms_return")
                && rewritten.getListOrEmpty("ender_pearls").size() == 1
                && reloaded.position().equals(player.position())
                && reloaded.totalExperience == player.totalExperience
                && reloaded.getInventory().getItem(22).getCount() == 11
                && reloaded.getEnderChestInventory().getItem(8).getCount() == 7, "vanilla player resave and reload");
    }

    private static void verifyClocks(GameTestServer server) {
        var clocks = server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK);
        var manager = server.clockManager();
        var clock = manager.getInstance(clocks.getOrThrow(WorldClocks.OVERWORLD));
        require(manager.getInstance(clocks.getOrThrow(WorldClocks.THE_END)).isPaused(), "unrelated pause");
        require(!clock.isPaused() && clock.rate() == 1.25f, "Long Night must not leave vanilla time frozen");
        long before = clock.totalTicks();
        manager.tick();
        require(clock.totalTicks() > before, "vanilla daylight advances");
    }

    private static void require(boolean ok, String check) {
        if (!ok) throw new AssertionError(check);
        System.out.println("VANILLA OK " + check);
    }
}
