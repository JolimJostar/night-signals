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
            protectedBlocks(op, at);
            occupiedSites(op, at);
            pendingDecoration(player);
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
            var retired = List.of(BREAK_TORCHES, REPLACE_TORCHES, LEAVES, FIRE);
            config.only("break_torches", "replace_torches", "leaves", "fire")
                    .set("events.trap.tuning.templates", List.of(4));
            for (var id : retired) {
                String key = "events." + id.key;
                config.set(key + ".enabled", true).set(key + ".manual", true).set(key + ".oneIn", 1)
                        .set(key + ".selfCommand", true).set(key + ".operatorCommand", true);
            }
            config.apply();
            var runtime = EventRuntime.of(player);
            var notices = new java.util.ArrayList<EventOutcome>();
            runtime.observe(notices::add);
            NaturalEvents.tick(player);
            NaturalEvents.wake(player);
            require(notices.isEmpty(), "retired effects excluded before automatic rolls");
            for (var id : retired) for (var cause : EventCause.values()) {
                var run = runtime.request(id, cause);
                require(run.phase() == REJECTED && EventPolicy.RETIRED.equals(run.message()) && !runtime.has(id),
                        "hard protection " + id + " " + cause);
            }
            for (var cmd : List.of("horror torches", "horror redstone", "horror leaves", "horror fire",
                    "breakTorches @s 0 8", "replaceTorches @s 0 8", "removeLeaves @s 8 0", "startRandomFire @s 8",
                    "horror trap", "horror trap 4", "setupNewTrap @s"))
                require(dispatcher.execute(cmd, op) == 0, "unsafe command " + cmd);
            Settings.install(ConfigFile.parse("""
                    {"grace_period":-1,"break_torches_enable":true,"replace_torches_enable":true,
                     "removing_leaves_enable":true,"burn_down_house_enable":true}
                    """).settings());
            for (var id : retired) require(!runtime.request(id, NATURAL).accepted(), "legacy veto " + id);
            for (int tick = 0; tick < 25; tick++) PlayerEvents.tick();
            require(notices.stream().allMatch(n -> n.phase() == REJECTED) && runtime.escalation.available(),
                    "no queued edits or grace");
            fixture.forEach((pos, state) -> require(level.getBlockState(pos) == state, "preserve " + pos));
            for (var pos : BlockPos.betweenClosed(at.offset(-8,-1,-8), at.offset(8,4,8)))
                require(!level.getBlockState(pos).is(Blocks.FIRE), "no fire");
            System.out.println("NIGHTCHECK OK standing and wall torches, leaves, fire and explosive traps protected");
        } finally {
            PlayerEvents.stop(player);
            before.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_NONE));
        }
    }

    private static void occupiedSites(CommandSourceStack op, BlockPos at) throws Exception {
        var player = op.getPlayerOrException();
        var level = player.level();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        // The first and only candidate is the southwest corner of the search ring.
        var first = at.offset(-4, 0, 4);
        var ground = level.getBlockState(first.below());
        var center = at.relative(player.getDirection(), 4);
        var before = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        try (var config = new TestSettings()) {
            config.only().set("events.trap.tuning.manualRadius", 4)
                    .set("events.trap.tuning.maxCandidates", 1).apply();
            level.setBlock(first.below(), Blocks.TNT.defaultBlockState(), Block.UPDATE_NONE);
            require(dispatcher.execute("horror trap 1", op) == 0 && level.isEmptyBlock(first)
                    && level.getBlockState(first.below()).is(Blocks.TNT), "no pressure plates over explosives");
            level.setBlock(first.below(), ground, Block.UPDATE_NONE);
            before.put(first, level.getBlockState(first));
            level.setBlock(first, Blocks.TORCH.defaultBlockState(), Block.UPDATE_NONE);
            require(dispatcher.execute("horror trap 1", op) == 0 && level.getBlockState(first).is(Blocks.TORCH),
                    "a torch blocks the entire trap");
            for (var pos : BlockPos.betweenClosed(center.offset(-3,0,-3), center.offset(3,0,3))) {
                before.putIfAbsent(pos.immutable(), level.getBlockState(pos));
                level.setBlock(pos, Blocks.TORCH.defaultBlockState(), Block.UPDATE_NONE);
            }
            for (var cmd : List.of("horror sign", "horror head Alex", "horror myhead"))
                require(dispatcher.execute(cmd, op) == 0, "no available floor for " + cmd);
            for (var pos : before.keySet()) require(level.getBlockState(pos).is(Blocks.TORCH), "torch intact " + pos);
            System.out.println("NIGHTCHECK OK blocked trap and decoration sites preserve existing blocks");
        } finally {
            level.setBlock(first.below(), ground, Block.UPDATE_NONE);
            before.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_NONE));
            PlayerEvents.stop(player);
        }
    }

    private static void pendingDecoration(ServerPlayer player) {
        try (var config = new TestSettings()) {
            config.only().set("limits.scanBlocksPerTick", 256).set("limits.scanTimeoutTicks", 1).apply();
            var runtime = EventRuntime.of(player);
            var search = runtime.request(EventCatalog.ranged(SIGN, 0, 16, null), OPERATOR);
            require(search.queued(), "delayed sign scan");
            PlayerEvents.tick();
            PlayerEvents.tick();
            require(search.phase() == EXPIRED && !search.started(), "scan deadline before placement");
            var cancelled = runtime.request(EventCatalog.ranged(HEAD, 0, 16, "Alex"), OPERATOR);
            require(cancelled.queued(), "delayed head scan");
            PlayerEvents.stop(player);
            PlayerEvents.tick();
            require(cancelled.phase() == CANCELLED && !cancelled.started(), "logout discards pending decoration");
        } finally {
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
