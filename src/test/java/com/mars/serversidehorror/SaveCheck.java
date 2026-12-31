package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

/** Persist current world data and reopen the files through Minecraft's storage. */
final class SaveCheck {
    private static final UUID ID = UUID.fromString("e9707784-dfed-4d0a-afab-776b4111be77");
    private static final SavedDataHorror.ScareCycle MASKS = new SavedDataHorror.ScareCycle(List.of(12, 17), 17);
    private static final long READY = 42000;

    private static ServerPlayer fixture(MinecraftServer server) {
        var player = new ServerPlayer(server, server.overworld(), new GameProfile(ID, "SeedProfile"),
                ClientInformation.createDefault());
        player.snapTo(13.5, 90, -8.5, 70, -14);
        return player;
    }

    private static void visitStorage(MinecraftServer server) throws IOException {
        var first = new VisitStorage(server);
        var other = new VisitStorage(server);
        var area = BackroomsLevel.LOBBY;
        var path = first.acquire(area).getLevelPath(LevelResource.ROOT).toRealPath();
        var retained = other.acquire(area).getLevelPath(LevelResource.ROOT).toRealPath();
        var root = server.getWorldPath(LevelResource.ROOT).toRealPath().resolve("night-signals-visits");
        SettingsCheck.require(!path.equals(retained) && path.getParent().equals(root)
                && retained.getParent().equals(root), "exclusive temporary visit roots");
        var sentinel = Files.writeString(retained.resolve("unrelated.dat"), "keep");
        first.closed(area);
        first.discard();
        SettingsCheck.require(Files.notExists(path) && Files.readString(sentinel).equals("keep"),
                "discard only own visit");
        // Simulate loss of ownership without moving an open session lock on Windows.
        try (var files = Files.list(retained)) {
            Files.delete(files.filter(p -> p.getFileName().toString().endsWith(".owner")).findFirst().orElseThrow());
        }
        other.closed(area);
        other.discard();
        SettingsCheck.require(Files.readString(sentinel).equals("keep"), "unverified visit retained");
        var failed = new VisitStorage(server);
        var open = failed.acquire(area).getLevelPath(LevelResource.ROOT).toRealPath();
        failed.acquire(BackroomsLevel.HOTEL);
        failed.closed(area);
        failed.discard();
        SettingsCheck.require(Files.isDirectory(open), "failed level close leaves the visit intact");
        System.out.println("NIGHTCHECK OK exclusive visit storage and refusal after lost ownership or failed close");
    }

    static void verify(MinecraftServer server) throws IOException {
        visitStorage(server);
        var player = fixture(server);
        var saves = server.overworld().getDataStorage();
        var data = saves.computeIfAbsent(SavedDataHorror.TYPE);
        data.saveCycle(ID, MASKS);
        data.setDoorReadyAt(ID, READY);
        var returns = saves.computeIfAbsent(BackroomsReturns.TYPE);
        returns.set(player, new BackroomsReturns.Origin(player));
        var profiles = ProfileStore.of(server);
        profiles.remember(player.getGameProfile());
        var memory = PlayerMemory.of(server);
        var when = java.time.LocalDateTime.of(2026, 12, 27, 21, 15);
        memory.login(ID, when, 0);
        memory.finishSession(ID, 60_000_000_000L);
        memory.append(ID, "приветик");
        var blank = net.minecraft.world.level.block.entity.SignText.EMPTY;
        var edited = blank.asMutable().setLine(1, net.minecraft.network.chat.Component.literal("Твой дом"),
                net.minecraft.network.chat.Component.literal("Дом")).asImmutable();
        EventCatalog.signEdited(player, blank, edited, true);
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
        var updated = new SavedDataHorror.ScareCycle(List.of(12, 17, 1), 1);
        data.saveCycle(ID, updated);
        data.beginNight(314);
        var origin = net.minecraft.core.GlobalPos.of(level.dimension(), bed);
        SettingsCheck.require(data.takeMimicReturn(ID) == null, "no pending mimic return");
        data.markMimicReturn(ID, origin);
        var isolated = new SavedDataHorror();
        var unowned = new net.minecraft.world.entity.monster.zombie.Zombie(level);
        unowned.addTag("unrelated");
        SettingsCheck.require(!isolated.hordes.enlist(ID, unowned, mob -> {
            SettingsCheck.require(AttackWave.marked(mob), "marked for spawn hooks");
            return false;
        }) && !isolated.isDirty() && isolated.hordes.survivors(ID).isEmpty()
                && unowned.entityTags().equals(java.util.Set.of("unrelated")), "rejected spawn has no ownership");
        for (int i = 1; i < net.minecraft.world.entity.Entity.MAX_ENTITY_TAG_COUNT - 1; i++) unowned.addTag("full" + i);
        for (int i = 0; i < 2; i++) {
            SettingsCheck.require(!isolated.hordes.enlist(ID, unowned, ignored -> true) && !isolated.isDirty()
                    && !unowned.entityTags().contains("night_signals.wave"), "no ownership on full tag list " + i);
            if (i == 0) unowned.addTag("last");
        }
        isolated.hordes.clear(ID);
        SettingsCheck.require(!unowned.isRemoved() && unowned.entityTags().contains("last"), "unowned mob untouched");
        var other = new net.minecraft.world.entity.monster.zombie.Zombie(level);
        other.addTag("night_signals.wave");
        other.addTag("night_signals.horde.unrelated");
        SettingsCheck.require(!AttackWave.marked(other) && isolated.resumeHorde(other)
                && !isolated.hordes.enlist(ID, other, ignored -> true)
                && other.entityTags().size() == 2 && !other.isRemoved(), "ambiguous tags left alone");
        System.out.println("NIGHTCHECK OK rejected spawns, tag limits and unrelated monsters");
        var survivor = new net.minecraft.world.entity.monster.zombie.Zombie(level);
        SettingsCheck.require(data.hordes.enlist(ID, survivor, ignored -> true), "associate survivor before save");
        var second = new GameProfile(UUID.randomUUID(), "NextProfile");
        profiles.remember(second);
        var shelf = bed.east(3);
        SettingsCheck.require(level.isEmptyBlock(shelf) && level.isEmptyBlock(shelf.above()),"empty archive fixture");
        try {
            for (var pos : List.of(shelf,shelf.above())) {
                level.setBlock(pos,net.minecraft.world.level.block.Blocks.BOOKSHELF.defaultBlockState(),Placement.FLAGS);
                BackroomsArchive.placed(player,pos);
            }
            saves.saveAndJoin();
        } finally {
            for (var pos : List.of(shelf,shelf.above()))
                level.setBlock(pos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),Placement.FLAGS);
        }
        var root = server.getWorldPath(LevelResource.ROOT);
        try (var files = Files.walk(root)) {
            var file = files.filter(p -> p.endsWith("serversidehorror/saved_data_horror.dat")).findFirst().orElseThrow();
            try (var reopened = new SavedDataStorage(file.getParent().getParent(), server.getFixerUpper(), server.registryAccess())) {
                var reloaded = reopened.get(SavedDataHorror.TYPE);
                SettingsCheck.require(origin.equals(reloaded.takeMimicReturn(ID)) && reloaded.takeMimicReturn(ID) == null,
                        "one-use mimic return reopened from disk");
                SettingsCheck.require(reloaded.resumeHorde(survivor), "horde ownership reopened");
                reloaded.hordes.clear(ID);
                var next = new net.minecraft.world.entity.monster.zombie.Zombie(level);
                SettingsCheck.require(survivor.isRemoved() && reloaded.hordes.enlist(ID, next, ignored -> true)
                        && !reloaded.resumeHorde(survivor) && reloaded.resumeHorde(next),
                        "unloaded survivor cannot join a later life");
                System.out.println("NIGHTCHECK OK horde ownership reopened and old life invalidated");
                var book = reopened.get(SignHistory.TYPE);
                SettingsCheck.require(book != null && book.messages(ID).size() == 1
                        && book.messages(ID).getFirst().lines().equals(List.of("", "Твой дом", "", ""))
                        && book.messages(ID).getFirst().filtered().equals(List.of("", "Дом", "", "")),
                        "sign edits and filtered lines persist by author");
                System.out.println("NIGHTCHECK OK sign history reopened from disk");
                var archive = reopened.get(BackroomsArchive.TYPE);
                var selection = archive.draw(second.id(),1234,LobbyFragments.EMPTY);
                SettingsCheck.require(selection.pieces().size()==1 && selection.pieces().getFirst().cells().size()==2
                        && selection.messages().size()==1 && selection.messages().getFirst().lines().get(1).equals("Твой дом")
                        && selection.messages().getFirst().filtered().get(1).equals("Дом")
                        && archive.draw(ID,1234,LobbyFragments.EMPTY).equals(LobbyFragments.EMPTY),
                        "persisted placements, messages and exclusion");
                System.out.println("NIGHTCHECK OK Overworld fragments and filtered signs reopened from disk");
                var remembered = reopened.get(PlayerMemory.TYPE);
                var record = remembered.get(ID);
                SettingsCheck.require(remembered.messages(ID).equals(List.of("приветик"))
                        && "приветик".equals(remembered.shared().pick(SharedChat.Kind.GREETING, false, 0, player.getRandom()))
                        && record.joinsAt(when) == 1 && record.averageSeconds() == 60
                        && record.bed().orElseThrow().pos().equals(bed)
                        && record.respawn().orElseThrow().equals(player.getRespawnConfig())
                        && record.disconnectedAt > 0 && record.logout().orElseThrow().position().equals(player.position()),
                        "reopen all four player memories");
                System.out.println("NIGHTCHECK OK player memory reopened from disk");
                SettingsCheck.require(reloaded != null && updated.equals(reloaded.cycle(ID)) && reloaded.nightStart() == 314
                        && reloaded.doorReadyAt(ID) == READY, "persist v2 clock, cycle and cooldown");
                SettingsCheck.require(new BackroomsReturns.Origin(player).equals(reopened.get(BackroomsReturns.TYPE).get(player)),
                        "persist return destination");
                var names = reopened.get(ProfileStore.TYPE);
                SettingsCheck.require(names.known("SeedProfile").isPresent()
                        && names.known("NextProfile").orElseThrow().id().equals(second.id()), "saved profiles");
            }
        }
        System.out.println("NIGHTCHECK OK save reopened, history, mask rotation, door cooldown, return and skin");
    }
}
