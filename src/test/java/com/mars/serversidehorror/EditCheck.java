package com.mars.serversidehorror;

import java.util.HashSet;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;
import static com.mars.serversidehorror.SettingsCheck.require;

final class EditCheck {
    static void run(CommandSourceStack op, BlockPos at) throws Exception {
        var player = op.getPlayerOrException();
        player.snapTo(at, 0, 0);
        try (var config = new TestSettings()) {
            config.only().set("limits.scanBlocksPerTick", 256).set("limits.scanBlocksPerServerTick", 512).apply();
            cursor(player.level());
            visibility(player, at.above(6));
            torches(player, at, config);
            foliage(player, at, config);
            controls(op, at, config);
        } finally {
            PlayerEvents.stop(player);
            ScanBudget.beginTick();
        }
        System.out.println("NIGHTCHECK OK budgets negative chunks, shared and per-viewer caps, stale targets, independent edits and no-op failures");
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
            subject.request(SIGN, MANUAL, run -> true);
            require(receipts.size() == 2 && subject.owns(receipts.getFirst()), "cross-viewer subscription");
            unsubscribe.run();
            for (var player : List.of(first, second)) {
                var runtime = EventRuntime.of(player);
                for (var key : List.of(one, two)) {
                    var probe = key.of(player);
                    jobs.add(probe);
                    var run = runtime.request(key == one ? SIGN : HEAD, MANUAL, EventRun::queue);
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
        require(!CommonClass.loadedArea(level, missing.getX(), missing.getZ(), missing.getX()-16, missing.getZ()-16)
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

    private static void torches(ServerPlayer player, BlockPos at, TestSettings config) {
        var level = player.level();
        var target = at.east(6);
        var other = at.west(5);
        var wall = at.east(3);
        try {
            config.only("break_torches").set("families.watchers", false)
                    .set("events.break_torches.tuning.minRadius", 3).set("events.break_torches.tuning.maxRadius", 7)
                    .set("events.break_torches.tuning.clusterRadius", 0).set("events.break_torches.tuning.drops", false)
                    .set("events.break_torches.startsEscalation", false).apply();
            for (int h = 0; h < 3; h++) level.setBlockAndUpdate(wall.above(h), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(target, Blocks.TORCH.defaultBlockState());
            var runtime = EventRuntime.of(player);
            ScanBudget.beginTick();
            var stale = runtime.request(BREAK_TORCHES, NATURAL);
            require(stale.queued() && runtime.escalation.available(), "torch search is not a start");
            level.setBlockAndUpdate(target, Blocks.STONE.defaultBlockState());
            drain(stale, 50);
            require(stale.phase() == CANCELLED && level.getBlockState(target).is(Blocks.STONE)
                    && runtime.escalation.available(), "invalidated torch never spends grace or replaces stone");
            level.setBlockAndUpdate(target, Blocks.TORCH.defaultBlockState());
            var valid = runtime.request(BREAK_TORCHES, NATURAL);
            drain(valid, 50);
            require(valid.phase() == COMPLETED && level.isEmptyBlock(target) && runtime.escalation.graceTicks() > 0
                    && !runtime.has(WATCHER) && WatcherSession.KEY.find(player) == null, "torch starts alone on first edit");
            level.setBlockAndUpdate(target, Blocks.TORCH.defaultBlockState());
            level.setBlockAndUpdate(other, Blocks.TORCH.defaultBlockState());
            ScanBudget.beginTick();
            var first = runtime.request(BREAK_TORCHES, MANUAL, r -> TorchEdits.search(r, target, 0, 0, 0, false));
            var second = runtime.request(REPLACE_TORCHES, MANUAL, r -> TorchEdits.search(r, other, 0, 0, 0, false));
            require(first.queued() && second.queued(), "concurrent torch jobs");
            PlayerEvents.tick();
            require(first.phase() == COMPLETED && second.phase() == COMPLETED && level.isEmptyBlock(target)
                    && level.getBlockState(other).is(Blocks.REDSTONE_TORCH), "distinct torch operations");
            level.setBlockAndUpdate(target, Blocks.TORCH.defaultBlockState());
            var interrupted = runtime.request(BREAK_TORCHES, MANUAL, r -> TorchEdits.search(r, target, 0, 0, 0, false));
            PlayerEvents.stop(player);
            PlayerEvents.tick();
            require(interrupted.phase() == CANCELLED && level.getBlockState(target).is(Blocks.TORCH), "logout discards pending edits");
        } finally {
            for (int h = 0; h < 3; h++) level.setBlockAndUpdate(wall.above(h), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(other, Blocks.AIR.defaultBlockState());
            PlayerEvents.stop(player);
        }
    }

    private static void drain(EventRun run, int limit) {
        for (int i = 0; run.live() && i < limit; i++) {
            PlayerEvents.tick();
            require(run.scans.used() <= 256 && ScanBudget.total() <= 512, "scan over budget");
        }
        require(!run.live(), "job failed to finish " + run.id);
    }

    private static void foliage(ServerPlayer player, BlockPos at, TestSettings config) {
        var level = player.level();
        config.only().set("events.leaves.tuning.manualRadius", 5).set("events.leaves.tuning.perTick", 1)
                .set("events.leaves.tuning.maxBlocks", 2).apply();
        var leaves = List.of(at.south(1), at.south(2), at.south(3), at.south(4));
        var state = Blocks.OAK_LEAVES.defaultBlockState();
        try {
            for (var pos : leaves) level.setBlock(pos, state, Block.UPDATE_NONE);
            level.setBlock(leaves.getFirst(), state.setValue(LeavesBlock.PERSISTENT, true), Block.UPDATE_NONE);
            var job = EventRuntime.of(player).request(LEAVES, MANUAL);
            long previous = 0;
            for (int i = 0; job.live() && i < 24; i++) {
                PlayerEvents.tick();
                long total = leaves.stream().filter(level::isEmptyBlock).count();
                require(total - previous <= 1 && job.scans.used() <= 256, "leaf edit budget");
                previous = total;
            }
            require(job.phase() == COMPLETED && previous == 2 && level.getBlockState(leaves.getFirst()).is(Blocks.OAK_LEAVES),
                    "natural leaves only with a hard lifetime limit");
            for (var pos : leaves) level.setBlock(pos, state, Block.UPDATE_NONE);
            config.set("limits.scanTimeoutTicks", 1).apply();
            var timeout = EventRuntime.of(player).request(LEAVES, MANUAL);
            PlayerEvents.tick();
            PlayerEvents.tick();
            require(timeout.phase() == EXPIRED && leaves.stream().filter(level::isEmptyBlock).count() <= 1,
                    "search time limit drops outstanding writes");
            config.set("limits.scanTimeoutTicks", 7200).apply();
        } finally {
            for (var pos : leaves) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            PlayerEvents.stop(player);
        }
    }

    private static void controls(CommandSourceStack op, BlockPos at, TestSettings config) throws Exception {
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var player = op.getPlayerOrException();
        config.set("events.sign.tuning.texts", List.of()).set("events.head.tuning.names", List.of())
                .set("limits.maxRadius", 10).apply();
        for (String command : List.of("horror sign", "placeSign @s 5 1", "horror head", "placeHead @s Alex 1 2",
                "breakTorches @s 10 1", "replaceTorches @s 1 11", "removeLeaves @s 11 0", "startRandomFire @s 999999",
                "playScarySound @s 2147483647")) {
            require(dispatcher.execute(command, op) == 0, "unsafe or empty request " + command);
        }
        PlayerEvents.tick();
        for (var pos : BlockPos.betweenClosed(at.offset(-6, 0, -6), at.offset(6, 1, 6)))
            require(player.level().isEmptyBlock(pos), "unexpected block at " + pos);
    }
}
