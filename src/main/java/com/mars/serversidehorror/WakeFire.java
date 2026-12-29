package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;

import static com.mars.serversidehorror.CommonClass.*;

/** Choose a flammable surface without loading new chunks. */
final class WakeFire extends TerrainJob {
    private static final Direction[] SIDES = Direction.values();
    private static final SessionKey<WakeFire> FIRE = new SessionKey<>(WakeFire::new);
    private final ServerPlayer player;
    private final ServerLevel level;
    private BlockPos center, chosen;
    private int radius, seen;

    private WakeFire(ServerPlayer player) {
        this.player = player;
        this.level = player.level();
    }

    static boolean request(EventRun run) { return request(run, run.id.options(Tuning.Fire.class).radius()); }

    static boolean request(EventRun run, int radius) {
        if (!ScanBudget.radius(0, radius)) return run.fail("Invalid fire radius.");
        var part = FIRE.of(run.player);
        if (part.run != null) return run.fail("Fire search already running.");
        part.center = run.player.getOnPos().immutable();
        part.radius = radius;
        part.seen = 0;
        part.chosen = null;
        // Search only sections containing flammable blocks, including neighbors just outside the cube.
        int edge = Math.min(256, radius + 1);
        part.begin(run, new BlockSearch(part.level, part.center, edge, edge, BlockState::ignitedByLava));
        if (part.search.advance(run.scans, SIDES.length, part::consider)) {
            boolean placed = part.place(run);
            part.clear();
            return placed;
        }
        run.queue();
        return run.success("Searching for a concealed flammable surface.");
    }

    private boolean consider(BlockPos fuel, BlockState state) {
        for (var side : SIDES) {
            var pos = fuel.relative(side);
            if (pos.distManhattan(center) > 3 * radius || Math.abs(pos.getX() - center.getX()) > radius
                    || Math.abs(pos.getY() - center.getY()) > radius || Math.abs(pos.getZ() - center.getZ()) > radius)
                continue;
            if (clear(pos) && !run.scans.visible(player, pos) && run.random.nextInt(++seen) == 0) chosen = pos.immutable();
        }
        return true;
    }

    private boolean clear(BlockPos pos) {
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
                && CommonClass.loadedArea(level, pos.getX() - 1, pos.getZ() - 1, pos.getX() + 1, pos.getZ() + 1)
                && level.isEmptyBlock(pos);
    }

    private boolean place(EventRun request) {
        var pos = chosen;
        search = null;
        chosen = null;
        if (pos == null || !clear(pos) || canSeeBlock(player, pos) || TravelSafety.occupied(level, pos, pos))
            return request.fail("No concealed air beside a flammable block.");
        boolean flammable = false;
        for (var side : SIDES) if (level.getBlockState(pos.relative(side)).ignitedByLava()) {
            flammable = true;
            break;
        }
        if (!flammable || !level.setBlockAndUpdate(pos, BaseFireBlock.getState(level, pos)))
            return request.fail("No eligible flammable surface.");
        var options = request.id.options(Tuning.Fire.class);
        if (options.volume() > 0)
            level.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.NEUTRAL, options.volume(), options.pitch());
        return true;
    }

    @Override void advance() {
        if (!search.advance(run.scans, SIDES.length, this::consider)) return;
        if (place(run)) run.complete();
        else run.cancel(run.message());
    }
}
