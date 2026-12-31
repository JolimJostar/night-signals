package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

/** This same test driver runs in two separate JVMs against real release JARs and the same disposable save. */
public final class SaveUpgradeCheck {
    private static final UUID ID = UUID.fromString("e9707784-dfed-4d0a-afab-776b4111be77");
    private static final SavedDataHorror.ScareCycle MASKS = new SavedDataHorror.ScareCycle(List.of(3, 6), 6);
    private static final long READY = 42000;
    private static final BlockPos LAMP = new BlockPos(-75, 120, 53);

    private static ServerPlayer fixture(MinecraftServer server) {
        var player = new ServerPlayer(server, server.overworld(), new GameProfile(ID, "SeedProfile"),
                ClientInformation.createDefault());
        player.snapTo(13.5, 90, -8.5, 70, -14);
        return player;
    }

    // Use only classes and signatures present in 0.4.53. The old skin helper moved in v2.
    public static void seed(MinecraftServer server) throws Exception {
        var version = FabricLoader.getInstance().getModContainer("serversidehorror").orElseThrow()
                .getMetadata().getVersion().getFriendlyString();
        if (!version.equals("0.4.53+26.3")) throw new AssertionError("Unexpected seed JAR " + version);
        var player = fixture(server);
        var saves = server.overworld().getDataStorage();
        var data = saves.computeIfAbsent(SavedDataHorror.TYPE);
        data.addMessage("test-only synthetic line");
        data.saveCycle(ID, MASKS);
        data.setDoorReadyAt(ID, READY);
        saves.computeIfAbsent(BackroomsReturns.TYPE).set(player, new BackroomsReturns.Origin(player));
        CommonClass.class.getMethod("rememberSkin", ServerPlayer.class).invoke(null, player);
        saves.saveAndJoin();
        // Seed a real old village piece in an otherwise empty, negative-coordinate test chunk.
        var world = server.overworld();
        var lamp = server.getStructureTemplateManager().get(
                Identifier.parse("serversidehorror:village_old/plains/decor/lamp")).orElseThrow();
        for (var pos : BlockPos.betweenClosed(LAMP, LAMP.offset(lamp.getSize()).offset(-1,-1,-1)))
            if (!world.isEmptyBlock(pos)) throw new AssertionError("Expected air for old village fixture");
        var placement = new StructurePlaceSettings().addProcessor(JigsawReplacementProcessor.INSTANCE);
        if (!lamp.placeInWorld(world, LAMP, LAMP, placement, world.getRandom(), Block.UPDATE_NONE)
                || !world.getBlockState(LAMP.above(4)).is(Blocks.LANTERN)) throw new AssertionError("old village lamp");
        world.getChunkSource().save(true);
        System.out.println("NIGHTCHECK OK saved 0.4.53 data");
        System.out.println("NIGHTCHECK PASS");
    }

    static void verify(MinecraftServer server) throws IOException {
        var player = fixture(server);
        var saves = server.overworld().getDataStorage();
        var world = server.overworld();
        SettingsCheck.require(world.getBlockState(LAMP).is(Blocks.STONE_BRICKS)
                && world.getBlockState(LAMP.above()).is(Blocks.OAK_FENCE)
                && world.getBlockState(LAMP.above(4)).is(Blocks.LANTERN), "old village blocks survived upgrade");
        System.out.println("NIGHTCHECK OK old village lamp preserved after upgrade");
        var data = saves.get(SavedDataHorror.TYPE);
        SettingsCheck.require(data != null && data.nightStart() == -1 && MASKS.equals(data.cycle(ID))
                && data.doorReadyAt(ID) == READY && data.getPlayerMessages().equals(List.of("test-only synthetic line")),
                "preserve flat save records and initialize optional clock field");
        SettingsCheck.require(CommonClass.historyEnabled(),
                "upgrade records new public chat");
        var returns = saves.get(BackroomsReturns.TYPE);
        SettingsCheck.require(returns != null && new BackroomsReturns.Origin(player).equals(returns.get(player)),
                "preserve saved dimension, position and rotation");
        var profiles = saves.get(ProfileStore.TYPE);
        SettingsCheck.require(profiles != null && profiles.known("SeedProfile").orElseThrow().id().equals(ID),
                "old skin data available through the shared store");
        // Old anonymous lines have no reliable UUID. Start a separate history and reopen all records.
        var memory = PlayerMemory.of(server);
        SettingsCheck.require(memory.get(ID) == null, "never attribute old chat to a known player");
        var when = java.time.LocalDateTime.of(2026, 12, 27, 21, 15);
        memory.login(ID, when, 0);
        memory.finishSession(ID, 60_000_000_000L);
        memory.append(ID, "приветик");
        var blank = net.minecraft.world.level.block.entity.SignText.EMPTY;
        var edited = blank.asMutable().setLine(1, net.minecraft.network.chat.Component.literal("Твой дом"),
                net.minecraft.network.chat.Component.literal("Дом")).asImmutable();
        SignHistory.edited(player, blank, edited);
        var bed = player.blockPosition();
        var level = player.level();
        var previous = level.getBlockState(bed);
        try {
            level.setBlock(bed, net.minecraft.world.level.block.Blocks.BED.blue().defaultBlockState(),
                    net.minecraft.world.level.block.Block.UPDATE_NONE);
            player.setRespawnPosition(new ServerPlayer.RespawnConfig(
                    net.minecraft.world.level.storage.LevelData.RespawnData.of(level.dimension(), bed, 0, 0), false), false);
            PlayerMemory.leave(player);
        } finally {
            level.setBlock(bed, previous, net.minecraft.world.level.block.Block.UPDATE_NONE);
        }
        var updated = new SavedDataHorror.ScareCycle(List.of(3, 6, 1), 1);
        data.saveCycle(ID, updated);
        data.setNightStart(314);
        var origin = net.minecraft.core.GlobalPos.of(level.dimension(), bed);
        SettingsCheck.require(data.takeMimicReturn(ID) == null, "no old mimic return");
        data.markMimicReturn(ID, origin);
        returns.set(player, null);
        var second = new GameProfile(UUID.randomUUID(), "NextProfile");
        profiles.remember(second);
        saves.saveAndJoin();
        var root = server.getWorldPath(LevelResource.ROOT);
        try (var files = Files.walk(root)) {
            var file = files.filter(p -> p.endsWith("serversidehorror/saved_data_horror.dat")).findFirst().orElseThrow();
            try (var reopened = new SavedDataStorage(file.getParent().getParent(), server.getFixerUpper(), server.registryAccess())) {
                var reloaded = reopened.get(SavedDataHorror.TYPE);
                SettingsCheck.require(origin.equals(reloaded.takeMimicReturn(ID)) && reloaded.takeMimicReturn(ID) == null,
                        "one-use mimic return reopened from disk");
                var book = reopened.get(SignHistory.TYPE);
                SettingsCheck.require(book != null && book.messages(ID).size() == 1
                        && book.messages(ID).getFirst().lines().equals(List.of("", "Твой дом", "", ""))
                        && book.messages(ID).getFirst().filtered().equals(List.of("", "Дом", "", "")),
                        "sign edits and filtered lines persist by author");
                System.out.println("NIGHTCHECK OK sign history reopened from disk");
                var remembered = reopened.get(PlayerMemory.TYPE);
                var record = remembered.get(ID);
                SettingsCheck.require(remembered.messages(ID).equals(List.of("приветик"))
                        && "приветик".equals(remembered.shared().pick(SharedChat.Kind.GREETING, false, 0, player.getRandom()))
                        && record.joinsAt(when) == 1 && record.averageSeconds() == 60
                        && record.bed().orElseThrow().pos().equals(bed)
                        && record.respawn().orElseThrow().equals(player.getRespawnConfig())
                        && record.logout().orElseThrow().position().equals(player.position()),
                        "reopen all four player memories after upgrade");
                System.out.println("NIGHTCHECK OK player memory reopened from disk");
                SettingsCheck.require(reloaded != null && updated.equals(reloaded.cycle(ID)) && reloaded.nightStart() == 314
                        && reloaded.doorReadyAt(ID) == READY, "persist v2 clock, cycle and old cooldown");
                SettingsCheck.require(reopened.get(BackroomsReturns.TYPE).get(player) == null, "persist completed return");
                var names = reopened.get(ProfileStore.TYPE);
                SettingsCheck.require(names.known("SeedProfile").isPresent()
                        && names.known("NextProfile").orElseThrow().id().equals(second.id()), "saved profiles after upgrade");
            }
        }
        System.out.println("NIGHTCHECK OK 0.4.53 save upgraded and reopened, history, mask rotation, door cooldown, return and skin");
    }
}
