package com.mars.serversidehorror;

import java.util.LinkedHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.EventId.*;

/** Two independent jobs with a common loaded-terrain search and edit cadence. */
final class TorchEdits extends TerrainJob {
    private static final SessionKey<TorchEdits> BREAK = new SessionKey<>(TorchEdits::new);
    private static final SessionKey<TorchEdits> REPLACE = new SessionKey<>(TorchEdits::new);
    private final ServerPlayer owner;
    private final LinkedHashSet<BlockPos> queue = new LinkedHashSet<>();
    private Tuning.Torches options;
    private BlockPos center, chosen;
    private int minSquared, seen, remaining, cooldown;
    private boolean hidden, choosing;

    private TorchEdits(ServerPlayer owner) { this.owner = owner; }

    static boolean request(EventRun run) {
        var options = run.id.options(Tuning.Torches.class);
        if (run.cause == EventCause.MANUAL)
            return search(run, run.player.blockPosition(), 0, options.manualRadius(), options.manualHeight(), false);
        return request(run, options.radius().min(), options.radius().max());
    }

    static boolean request(EventRun run, int min, int max) {
        return search(run, run.player.getOnPos(), min, max, max, true);
    }

    static boolean search(EventRun run, BlockPos center, int min, int max, int height, boolean hidden) {
        if (!ScanBudget.radius(min, max) || !ScanBudget.radius(0, height)) return run.fail("Invalid torch radius.");
        var job = (run.id == BREAK_TORCHES ? BREAK : REPLACE).of(run.player);
        if (job.run != null) return run.fail("This torch edit is already running.");
        var options = run.id.options(Tuning.Torches.class);
        job.options = options;
        job.center = center.immutable();
        job.minSquared = min * min;
        job.cooldown = job.seen = 0;
        job.chosen = null;
        job.hidden = job.choosing = hidden;
        job.remaining = Settings.current().limits.maxQueuedEdits();
        if (!hidden) job.remaining = Math.min(job.remaining, options.manualLimit());
        job.begin(run, new BlockSearch(run.player.level(), job.center, max, height, TorchEdits::normal));
        job.scan();
        if (job.search == null && job.queue.isEmpty()) {
            job.clear();
            return run.fail("No suitable torches in loaded terrain.");
        }
        run.queue();
        return run.success(job.search == null ? "Queued " + job.queue.size() + " torches." : "Searching for torches.");
    }

    private static boolean normal(BlockState state) { return state.is(Blocks.TORCH) || state.is(Blocks.WALL_TORCH); }

    private boolean consider(BlockPos pos, BlockState state) {
        if (choosing && pos.distSqr(center) < minSquared || hidden && run.scans.visible(owner, pos)) return true;
        if (choosing) {
            if (run.random.nextInt(++seen) == 0) chosen = pos.immutable();
        } else if (!pos.equals(chosen) && queue.add(pos.immutable())) remaining--;
        return remaining > 0;
    }

    private void scan() {
        if (search == null || !search.advance(run.scans, hidden ? 1 : 0, this::consider) && remaining > 0) return;
        search = null;
        if (choosing && chosen != null) {
            choosing = false;
            queue.add(chosen);
            int radius = Math.min(options.clusterRadius(), Settings.current().limits.maxRadius());
            if (--remaining > 0 && radius > 0) search = new BlockSearch(owner.level(), chosen, radius, radius, TorchEdits::normal);
        }
    }

    private boolean edit(BlockPos pos) {
        var level = owner.level();
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var state = level.getBlockState(pos);
        if (!normal(state) || hidden && canSeeBlock(owner, pos)) return false;
        if (run.id == BREAK_TORCHES) return level.destroyBlock(pos, options.drops());
        var block = state.is(Blocks.WALL_TORCH) ? Blocks.REDSTONE_WALL_TORCH : Blocks.REDSTONE_TORCH;
        if (!level.setBlock(pos, block.withPropertiesOf(state), 3)) return false;
        PrivateSound.sound(owner, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, options.volume(), options.pitch());
        return true;
    }

    @Override void advance() {
        scan();
        if (cooldown > 0) cooldown--;
        if (cooldown == 0 && !queue.isEmpty() && edit(queue.removeFirst())) {
            if (!run.started()) run.start();
            cooldown = options.intervalTicks();
        }
        if (queue.isEmpty() && search == null) {
            if (run.started()) run.complete();
            else run.cancel("No torch edited.");
        }
    }

    @Override void clear() {
        super.clear();
        queue.clear();
    }
}
