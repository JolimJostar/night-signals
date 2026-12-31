package smoke;

import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.commands.Commands;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.Util;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.TagValueInput;

/** Shared disk loader for the isolated modded restart and the independent vanilla process. */
public final class SavedWorld {
    public static final UUID SURVIVOR = UUID.fromString("a181cc72-3460-4c7d-98b8-2fa2ea7051be");
    public static final GameProfile VISITOR = new GameProfile(
            UUID.fromString("edd4bd43-6cd1-42a0-9ae0-6de6a824e741"), "ProfileTester");
    public static final GameProfile NEIGHBOR = new GameProfile(
            UUID.fromString("d66d6704-c2d9-4749-aecd-6e2579cdea94"), "Neighbor");
    public static final GameProfile RESPAWNING = new GameProfile(
            UUID.fromString("8193cea7-38ec-4a64-a391-5abfba7de74d"), "Returning");

    public static CompoundTag read(LevelStorageAccess storage, GameProfile profile) {
        return storage.createPlayerStorage().load(new NameAndId(profile)).orElseThrow();
    }

    public static ServerPlayer load(GameTestServer server, GameProfile profile, CompoundTag saved) {
        var player = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault());
        player.load(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), saved));
        return player;
    }

    public static void attach(GameTestServer server, ServerPlayer player) {
        var players = server.getPlayerList();
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false));
        players.getPlayers().add(player);
        players.getPlayersByUUID().put(player.getUUID(), player);
        player.level().addNewPlayer(player);
    }

    /** Pearls resolve their owner through the live entity lookup during player login. */
    public static void restorePearls(GameTestServer server, ServerPlayer player, CompoundTag saved) {
        attach(server, player);
        player.loadAndSpawnEnderPearls(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), saved));
        if (player.getEnderPearls().size() != 1) throw new AssertionError("Pearl ownership after player login");
    }

    /** The vanilla logout saves the player and unloads their pearls before the world is saved. */
    public static void logout(GameTestServer server, ServerPlayer player) {
        var pearls = List.copyOf(player.getEnderPearls());
        server.getPlayerList().remove(player);
        for (var pearl : pearls)
            if (!pearl.isRemoved()) throw new AssertionError("Pearl left in the world after logout");
    }

    public static GameTestServer reopen(LevelStorageAccess storage) throws Exception {
        // Use the dedicated server's existing-world loader, including its saved packs and worldgen.
        var tag = storage.getUnfixedDataTag(false);
        var packs = ServerPacksSource.createPackRepository(storage);
        var data = LevelStorageSource.readDataConfig(tag);
        if (data.dataPacks().getEnabled().contains("serversidehorror"))
            throw new AssertionError("Unexpected Night Signals pack dependency");
        var config = new WorldLoader.PackConfig(packs, data, false, false);
        var init = new WorldLoader.InitConfig(config, Commands.CommandSelection.DEDICATED, LevelBasedPermissionSet.OWNER);
        var stem = Util.<WorldStem>blockUntilDone(executor -> WorldLoader.load(init, context -> {
            var registries = context.datapackWorldRegistries();
            // Fail on a bad generator even if Minecraft would otherwise choose fallback terrain.
            LevelStorageSource.readExistingSavedData(storage, registries, WorldGenSettings.TYPE).getOrThrow();
            var loaded = LevelStorageSource.getLevelDataAndDimensions(storage, tag, context.dataConfiguration(),
                    context.datapackDimensions().lookupOrThrow(Registries.LEVEL_STEM), registries);
            return new WorldLoader.DataLoadOutput<>(loaded.worldDataAndGenSettings(),
                    loaded.dimensions().dimensionsRegistryAccess());
        }, WorldStem::new, Util.backgroundExecutor(), executor)).get();

        // The public GameTest factory always creates fresh world data. Supply the real disk stem.
        var ctor = GameTestServer.class.getDeclaredConstructor(Thread.class, LevelStorageAccess.class,
                PackRepository.class, WorldStem.class, Optional.class, boolean.class, int.class);
        ctor.setAccessible(true);
        var server = ctor.newInstance(Thread.currentThread(), storage, packs, stem,
                Optional.of("minecraft:always_pass"), false, 1);
        var start = GameTestServer.class.getDeclaredMethod("initServer");
        start.setAccessible(true);
        if (!(boolean) start.invoke(server)) throw new AssertionError("Server initialization failed");
        return server;
    }
}
