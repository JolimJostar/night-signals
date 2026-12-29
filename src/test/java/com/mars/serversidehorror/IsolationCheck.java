package com.mars.serversidehorror;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;

import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.SettingsCheck.require;

/** Exercise each player handler without its siblings on a separate floor in the disposable GameTest world. */
public final class IsolationCheck {
    public static void run(ServerPlayer player, BlockPos at) throws Exception {
        var world = player.level();
        var server = world.getServer();
        var old = player.position();
        var id = UUID.randomUUID();
        var file = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat");
        Files.createDirectories(file.getParent());
        Files.createFile(file);
        try {
            net.minecraft.nbt.NbtIo.writeCompressed(new net.minecraft.nbt.CompoundTag(), file);
            server.services().nameToIdCache().add(new NameAndId(id, "OldGuest"));
            Profiles.reset();
            PlayerEvents.stop(player);
            for (var b : BlockPos.betweenClosed(at.offset(-55,-3,-55), at.offset(55,-1,55)))
                world.setBlock(b, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
            WatcherCheck.trunks(player, at, true);
            // The dedicated fixtures exercise these nine effects in isolation via their real hooks.
            var tested = EnumSet.of(CHEST, SPLASH, STUCK_DOOR, DOOR_REOPEN, DOOR_UNLOAD, BACKROOMS,
                    OLD_VILLAGES, WORLD_TRAPS, STRUCTURE_MARKERS);
            for (var event : ALL) {
                if (tested.contains(event)) continue;
                check(player, at, event);
                tested.add(event);
            }
            require(tested.size() == ALL.size(), "missing event isolation fixture");
            System.out.println("NIGHTCHECK OK isolated event handlers, world hooks and preview dependency veto");
        } finally {
            PlayerEvents.stop(player);
            NightClock.release(world);
            Jumpscares.disconnected(player);
            Profiles.reset();
            Files.deleteIfExists(file);
            player.snapTo(old.x, old.y, old.z, 0, 0);
        }
    }

    private static void check(ServerPlayer player, BlockPos at, EventId id) {
        var world = player.level();
        player.snapTo(at, 0, 0);
        ScanBudget.beginTick();
        try (var config = new TestSettings()) {
            config.isolate(id).set("graceDays", -1).set("privacy.resolveTextures", false)
                    .set("escalation.enabled", false);
            switch (id) {
                case BREAK_TORCHES, REPLACE_TORCHES -> world.setBlock(at.east(3), Blocks.TORCH.defaultBlockState(), Block.UPDATE_NONE);
                case LEAVES -> world.setBlock(at.east(5), Blocks.OAK_LEAVES.defaultBlockState(), Block.UPDATE_NONE);
                case RANDOM_HEAD, FIRE -> {
                    for (var pos : BlockPos.betweenClosed(at.offset(-3, 0, -2), at.offset(3, 3, -2)))
                        world.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
                    if (id == FIRE) world.setBlock(at.north(5), Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_NONE);
                    else config.set("events.random_head.tuning.minRadius", 4).set("events.random_head.tuning.maxRadius", 8);
                }
                case DUNGEON -> {
                    config.set("events.dungeon.tuning.floorY", -24);
                    var floor = new BlockPos(at.getX(), -24, at.getZ());
                    for (var pos : BlockPos.betweenClosed(floor, floor.offset(4, 4, 4)))
                        world.setBlock(pos, Blocks.DEEPSLATE.defaultBlockState(), Block.UPDATE_NONE);
                }
                case LEGACY_SOUND -> config.set("events.legacy_sound.tuning.sounds", List.of("minecraft:block.stone.step"));
                case TRAP -> config.set("events.trap.tuning.templates", List.of(1));
                default -> {}
            }
            config.apply();
            var state = PlayerEvents.of(player);
            state.random = RandomSource.create(4921);
            var runtime = state.runtime;
            var outcomes = new ArrayList<EventOutcome>();
            runtime.observe(outcomes::add);
            var cause = id.command != null ? EventCause.MANUAL : id.operator != null ? EventCause.OPERATOR : EventCause.NATURAL;
            var run = runtime.request(id, cause);
            for (int i = 0; i < 180 && run.queued(); i++) PlayerEvents.tick();
            if (id == PREVIEW) {
                require(!run.accepted(), "preview cannot force a disabled child");
            } else {
                require(run.started(), "isolated " + id + " failed, " + run.phase() + " " + run.message());
                if (id.travels()) require(ManualTravel.back(player) == null, "isolated return " + id);
            }
            PlayerEvents.stop(player);
            require(!outcomes.isEmpty() && outcomes.stream().allMatch(outcome -> outcome.id() == id)
                    && !run.live(), "sibling action or incomplete cleanup " + id);
        } finally {
            PlayerEvents.stop(player);
            if (id == LONG_NIGHT) NightClock.release(world);
        }
    }
}
