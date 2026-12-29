package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Edits only non-persistent foliage, with separate read and write quotas. */
final class LeafRemoval extends TerrainJob {
    static final SessionKey<LeafRemoval> KEY = new SessionKey<>(LeafRemoval::new);
    private final ServerPlayer owner;
    private BlockPos center;
    private int minSquared, removed, slice;
    private Tuning.Leaves options;

    private LeafRemoval(ServerPlayer owner) { this.owner = owner; }

    static boolean request(EventRun run) {
        var config = run.id.options(Tuning.Leaves.class);
        if (run.cause == EventCause.MANUAL) return request(run, 0, config.manualRadius());
        return request(run, config.radius().min(), config.radius().max());
    }

    static boolean request(EventRun run, int min, int max) {
        if (!ScanBudget.radius(min, max)) return run.fail("Invalid leaf radius.");
        var part = KEY.of(run.player);
        if (part.run != null) return run.fail("Leaf removal already running.");
        part.options = run.id.options(Tuning.Leaves.class);
        part.minSquared = min * min;
        part.center = run.player.getOnPos().immutable();
        part.removed = 0;
        part.begin(run, new BlockSearch(run.player.level(), part.center, max, max, LeafRemoval::natural));
        run.queue();
        return run.success("Searching loaded terrain for natural leaves.");
    }

    private static boolean natural(BlockState state) {
        return state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT);
    }

    private boolean remove(BlockPos pos, BlockState state) {
        if (pos.distSqr(center) < minSquared) return true;
        if (owner.level().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState())) {
            if (removed++ == 0) run.start();
            slice++;
        }
        return slice < options.perTick() && removed < options.maxBlocks();
    }

    @Override void advance() {
        slice = 0;
        boolean done = search.advance(run.scans, this::remove);
        if (!done && removed < options.maxBlocks()) return;
        if (removed > 0) run.complete();
        else run.cancel("No natural leaves found.");
    }
}
