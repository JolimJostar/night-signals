package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.StructureTemplateAccessor;
import java.util.HashSet;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureEntityInfo;
import net.minecraft.world.phys.Vec3;
import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class EditCheck {
    static void run(CommandSourceStack op, BlockPos at) throws Exception {
        var player = op.getPlayerOrException();
        player.snapTo(at, 0, 0);
        try (var config = new TestSettings()) {
            config.only().set("limits.scanBlocksPerTick", 256).set("limits.scanBlocksPerServerTick", 512).apply();
            cursor(player.level());
            visibility(player, at.above(6));
            protectedBlocks(op, at);
            dungeonTemplate(op);
            controls(op, at, config);
        } finally {
            PlayerEvents.stop(player);
            ScanBudget.beginTick();
        }
        System.out.println("NIGHTCHECK OK budgets negative chunks, shared and per-viewer caps, stale targets, protected blocks and no-op failures");
    }

    /** Force both viewers and two distinct modules to contend for exactly one slice per tick. */
    static void fairness(ServerPlayer first, ServerPlayer second) {
        class Probe extends TerrainJob {
            int slices;
            Probe(ServerPlayer owner) {}
            @Override void advance() { if (run.scans.reserve(256) == 256) slices++; }
        }
        var one = new SessionKey<>(Probe::new);
        var two = new SessionKey<>(Probe::new);
        var jobs = new java.util.ArrayList<Probe>();
        try (var config = new TestSettings()) {
            config.only().set("limits.scanBlocksPerTick", 256).set("limits.scanBlocksPerServerTick", 256).apply();
            var subject = EventRuntime.of(first);
            var neighbor = EventRuntime.of(second);
            var receipts = new java.util.ArrayList<EventOutcome>();
            var unsubscribe = subject.observe(notice -> {
                receipts.add(notice);
                try {
                    neighbor.request(STEPS, MANUAL, EventRun::start);
                    throw new AssertionError("cross-viewer listener dispatch");
                } catch (IllegalStateException expected) {
                    require(!neighbor.owns(notice) && !neighbor.has(STEPS), "cross-viewer attribution");
                }
            });
            subject.request(SPLASH, MANUAL, run -> true);
            require(receipts.size() == 2 && subject.owns(receipts.getFirst()), "cross-viewer subscription");
            unsubscribe.run();
            for (var player : List.of(first, second)) {
                var runtime = EventRuntime.of(player);
                for (var key : List.of(one, two)) {
                    var probe = key.of(player);
                    jobs.add(probe);
                    var run = runtime.request(key == one ? SPLASH : LIGHTNING, MANUAL, EventRun::queue);
                    probe.begin(run, new BlockSearch(player.level(), player.blockPosition(), 1, 1, state -> true));
                }
            }
            for (int i = 0; i < 8; i++) {
                PlayerEvents.tick();
                require(ScanBudget.total() == 256, "exact shared terrain budget");
            }
            require(jobs.stream().allMatch(job -> job.slices == 2), "fair shares across players and jobs");
        } finally {
            PlayerEvents.stop(first);
            PlayerEvents.stop(second);
            ScanBudget.beginTick();
        }
    }

    private static void cursor(ServerLevel level) {
        ScanBudget.beginTick();
        for (int i = 0; i < 3; i++) {
            var budget = new ScanBudget();
            for (int n = 0; n < 300; n++) budget.take();
            require(budget.used() == (i < 2 ? 256 : 0), "per-player and global scan quotas");
        }
        var origin = new BlockPos(-16, 144, -16);
        // Explicit fixture loads only. Pause inside a section including its final element.
        var expected = new HashSet<BlockPos>();
        for (var pos : BlockPos.betweenClosed(origin.offset(-1,-1,-1), origin.offset(1,1,1))) {
            level.setBlock(pos, Blocks.DIAMOND_BLOCK.defaultBlockState(), Block.UPDATE_NONE);
            expected.add(pos.immutable());
        }
        var seen = new HashSet<BlockPos>();
        var cursor = new BlockSearch(level, origin, 6, 6, s -> s.is(Blocks.DIAMOND_BLOCK));
        var budget = new ScanBudget();
        int slices = 0;
        boolean done;
        do {
            ScanBudget.beginTick();
            done = cursor.advance(budget, (pos, state) -> {
                require(seen.add(pos.immutable()), "cursor duplicate " + pos);
                return seen.size() % 3 != 0;
            });
            require(budget.used() <= 256 && ++slices < 64, "cursor failed to progress");
        } while (!done);
        require(seen.equals(expected) && slices > 9, "negative chunk and section clipping " + seen.size());
        for (var pos : expected) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
        var missing = new BlockPos(4_800_000, 80, -4_800_000);
        var chunks = level.getChunkSource();
        int cx = missing.getX() >> 4, cz = missing.getZ() >> 4;
        require(chunks.getChunkNow(cx, cz) == null, "unloaded fixture");
        var window = LoadedTerrain.window(level, missing, 17);
        require(window.at(missing.getX(), missing.getZ()) == null && !window.cover(missing).isSolidRender()
                && window.at(0, 0) == null && chunks.getChunkNow(cx, cz) == null,
                "unknown and out-of-window cells cannot provide cover or pull in terrain");
        require(!LoadedTerrain.area(level, missing.getX(), missing.getZ(), missing.getX()-16, missing.getZ()-16)
                && chunks.getChunkNow(cx, cz) == null, "visibility rejected without loading distant chunks");
        ScanBudget.beginTick();
        var remote = new BlockSearch(level, missing, 32, 32, s -> true);
        require(remote.advance(budget, (pos, state) -> { throw new AssertionError("loaded remote terrain"); })
                && chunks.getChunkNow(cx, cz) == null, "no synchronous chunk loads");
    }

    private static void visibility(ServerPlayer player, BlockPos center) {
        var world = player.level();
        var expected = new HashSet<BlockPos>();
        var seen = new HashSet<BlockPos>();
        var before = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        try (var config = new TestSettings()) {
            config.set("limits.scanRaysPerTick", 6).set("limits.scanRaysPerServerTick", 9).apply();
            for (var pos : BlockPos.betweenClosed(center.offset(-2, 0, -2), center.offset(2, 0, 2))) {
                before.put(pos.immutable(), world.getBlockState(pos));
                world.setBlock(pos, Blocks.DIAMOND_BLOCK.defaultBlockState(), Block.UPDATE_NONE);
                expected.add(pos.immutable());
            }
            var cursor = new BlockSearch(world, center, 2, 0, s -> s.is(Blocks.DIAMOND_BLOCK));
            var one = new ScanBudget();
            var two = new ScanBudget();
            BlockSearch.Visitor probe = (pos, state) -> {
                one.visible(player, pos);
                require(seen.add(pos.immutable()), "repeated visibility candidate");
                return true;
            };
            ScanBudget.beginTick();
            require(!cursor.advance(one, 1, probe) && seen.size() == 6 && one.rays() == 6 && !one.canTrace(1),
                    "pause before the seventh match");
            for (int i = 0; i < 3; i++) two.visible(player, center);
            require(two.rays() == 3 && !two.canTrace(1) && ScanBudget.totalRays() == 9, "server-wide ray limit");
            // The seventh block is still unread by the visitor and must be checked afresh.
            var changed = center.offset(-1, 0, -1);
            require(!seen.contains(changed), "visibility fixture order");
            expected.remove(changed);
            world.setBlock(changed, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            boolean done = false;
            for (int tick = 0; tick < 6 && !done; tick++) {
                ScanBudget.beginTick();
                require(one.canTrace(6) && two.rays() == 0, "new visibility slice");
                done = cursor.advance(one, 1, probe);
                require(one.rays() <= 6, "visibility slice cap");
            }
            require(done && seen.equals(expected), "resume without skipping or reusing a stale block");
            ScanBudget.beginTick();
            var fuel = new BlockSearch(world, center, 0, 0, s -> s.is(Blocks.DIAMOND_BLOCK));
            one.visible(player, center);
            require(!fuel.advance(one, 6, (p, s) -> { throw new AssertionError("partial fuel check"); }),
                    "reserve a complete candidate");
            ScanBudget.beginTick();
            require(fuel.advance(one, 6, (p, s) -> { one.visible(player, p); return true; })
                    && one.rays() == 1, "charge only actual rays");
        } finally {
            before.forEach((pos, state) -> world.setBlock(pos, state, Block.UPDATE_NONE));
            ScanBudget.beginTick();
        }
        System.out.println("NIGHTCHECK OK visibility budget, pause before match, stale recheck and exact resume");
    }

    private static void protectedBlocks(CommandSourceStack op, BlockPos at) throws Exception {
        var player = op.getPlayerOrException();
        var level = player.level();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var fixture = java.util.Map.of(
                at.east(3), Blocks.TORCH.defaultBlockState(),
                at.west(3), Blocks.OAK_PLANKS.defaultBlockState(),
                at.west(3).south(), Blocks.WALL_TORCH.defaultBlockState().setValue(
                        net.minecraft.world.level.block.WallTorchBlock.FACING, net.minecraft.core.Direction.SOUTH),
                at.south(3), Blocks.OAK_LEAVES.defaultBlockState(),
                at.south(4), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        var before = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        try (var config = new TestSettings()) {
            fixture.forEach((pos, state) -> {
                before.put(pos, level.getBlockState(pos));
                level.setBlock(pos, state, Block.UPDATE_NONE);
            });
            config.only().apply();
            for (var key : List.of("torches", "redstone", "leaves", "fire"))
                require(dispatcher.getRoot().getChild("horror").getChild(key) == null, "unexpected command " + key);
            NaturalEvents.tick(player);
            for (int tick = 0; tick < 25; tick++) PlayerEvents.tick();
            fixture.forEach((pos, state) -> require(level.getBlockState(pos) == state, "preserve " + pos));
            for (var pos : BlockPos.betweenClosed(at.offset(-8,-1,-8), at.offset(8,4,8)))
                require(!level.getBlockState(pos).is(Blocks.FIRE), "no fire");
            System.out.println("NIGHTCHECK OK standing and wall torches, leaves and fire protected");
        } finally {
            PlayerEvents.stop(player);
            before.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_NONE));
        }
    }

    private static void dungeonTemplate(CommandSourceStack op) throws Exception {
        var player = op.getPlayerOrException();
        var world = player.level();
        var template = op.getServer().getStructureTemplateManager()
                .get(Identifier.parse("serversidehorror:rejoin_dungeon")).orElseThrow();
        var contents = (StructureTemplateAccessor) template;
        require(DungeonTemplate.safe(template, true), "bundled dungeon is safe");
        var blocks = contents.nightSignalsPalettes().getFirst().blocks();
        var first = blocks.getFirst();
        var origin = player.position();
        var site = player.blockPosition().atY(236);
        try (var config = new TestSettings()) {
            config.only().set("events.dungeon.tuning.floorY", site.getY())
                    .set("events.dungeon.tuning.maxCandidates", 1).apply();
            for (var p : BlockPos.betweenClosed(site.offset(-1, -1, -1), site.offset(5, 5, 5)))
                require(world.isEmptyBlock(p), "empty template test site " + p);
            for (var block : List.of(Blocks.TNT, Blocks.FIRE, Blocks.LAVA, Blocks.CHEST, Blocks.SAND)) {
                blocks.set(0, new StructureBlockInfo(first.pos(), block.defaultBlockState(), null));
                require(!DungeonTemplate.safe(template, false), "reject unsafe block " + block);
            }
            blocks.set(0, new StructureBlockInfo(first.pos(), first.state(), new CompoundTag()));
            require(!DungeonTemplate.safe(template, true), "no embedded block data");
            blocks.set(0, new StructureBlockInfo(new BlockPos(5, 0, 0), first.state(), null));
            require(!DungeonTemplate.safe(template, true), "reject writes outside the footprint");
            blocks.set(0, blocks.getLast());
            require(!DungeonTemplate.safe(template, true), "reject duplicate writes");
            require(op.getServer().getCommands().getDispatcher().execute("horror dungeon", op) == 0
                    && "Unsafe dungeon template.".equals(EventRuntime.of(player).lastFailure(DUNGEON))
                    && player.position().equals(origin), "unsafe replacement cannot teleport");
            for (var p : BlockPos.betweenClosed(site, site.offset(4, 4, 4)))
                require(world.isEmptyBlock(p), "no partial dungeon placement");
        } finally {
            blocks.set(0, first);
        }
        var data = new CompoundTag();
        data.putString("id", "minecraft:tnt");
        var entity = new StructureEntityInfo(new Vec3(1.5, 1, 1.5), new BlockPos(1, 1, 1), data);
        contents.nightSignalsEntities().add(entity);
        try {
            require(!DungeonTemplate.safe(template, true) && DungeonTemplate.safe(template, false),
                    "exclude hazardous entities or suppress entity placement");
            data.putString("id", "minecraft:armor_stand");
            require(DungeonTemplate.safe(template, true), "allow an inert decoration");
            data.put("Passengers", new net.minecraft.nbt.ListTag());
            require(!DungeonTemplate.safe(template, true), "no nested entities");
        } finally {
            contents.nightSignalsEntities().remove(entity);
        }
        System.out.println("NIGHTCHECK OK dungeon palette, volume, block data, entities and safe rejection");
    }

    private static void controls(CommandSourceStack op, BlockPos at, TestSettings config) throws Exception {
        var player = op.getPlayerOrException();
        config.set("limits.maxRadius", 10).apply();
        require(ScanBudget.radius(1, 10) && !ScanBudget.radius(1, 11) && !ScanBudget.radius(10, 1),
                "reject excessive or inverted ranges");
        PlayerEvents.tick();
        for (var pos : BlockPos.betweenClosed(at.offset(-6, 0, -6), at.offset(6, 1, 6)))
            require(player.level().isEmptyBlock(pos), "unexpected block at " + pos);
    }
}
