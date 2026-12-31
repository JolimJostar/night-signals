package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.PlayerSaveAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Validate the live player, save through vanilla and consume the pending return exactly once. */
final class MimicReturn {
    enum Footing { ROUTE, SURROUNDINGS }

    private static final int ORIGIN_RADIUS = 4;
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2};
    private static final int[][] RING = {{10,0},{10,2},{9,4},{8,6},{7,7},{6,8},{4,9},{2,10}};

    static boolean clearOfLava(EventRun run) {
        return safeArea(run.player.level(), run.player.blockPosition(), ORIGIN_RADIUS, run.scans, Footing.ROUTE);
    }

    static boolean safeOrigin(EventRun run, Footing footing) {
        var p = run.player;
        return TravelSafety.ready(p) && !p.isSpectator() && !p.getAbilities().instabuild && !p.wonGame
                && !p.isChangingDimension() && !p.isFallFlying() && p.onGround() && !p.isOnFire()
                && !p.isUsingItem() && p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty()
                && p.inventoryMenu.getCraftSlots().isEmpty()
                && ScanBudget.radius(0, ORIGIN_RADIUS)
                && SafeFooting.clear(p.level(), p.blockPosition())
                && safeArea(p.level(), p.blockPosition(), ORIGIN_RADIUS, run.scans, footing);
    }

    static SavedDataHorror save(ServerPlayer p) {
        // Save through vanilla, including stats and advancements, before any simulated hit.
        var server = p.level().getServer();
        ((PlayerSaveAccessor)server.getPlayerList()).nightSignalsSave(p);
        var saved = server.overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        saved.markMimicReturn(p.getUUID(), GlobalPos.of(p.level().dimension(), p.blockPosition()));
        return saved;
    }

    static GlobalPos take(ServerPlayer player) {
        var saved = player.level().getServer().overworld().getDataStorage().get(SavedDataHorror.TYPE);
        return saved == null ? null : saved.takeMimicReturn(player.getUUID());
    }

    // Both attacks check lava through walls. Only standalone deaths and login landings need a wide floor.
    private static boolean safeArea(ServerLevel level, BlockPos center, int r, ScanBudget scans, Footing footing) {
        int x = center.getX(), z = center.getZ();
        boolean wide = footing == Footing.SURROUNDINGS;
        if ((wide && center.getY() <= level.getMinY() + 5) || !level.isInWorldBounds(center.above())
                || !LoadedTerrain.area(level, x-r, z-r, x+r, z+r)) return false;
        int bottom = Math.max(-5, level.getMinY() - center.getY());
        var pos = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            boolean supported = false;
            for (int dy = bottom; dy <= r; dy++) {
                if (!scans.take()) return false;
                pos.set(x+dx, center.getY()+dy, z+dz);
                var state = level.getBlockState(pos);
                if (state.getFluidState().is(FluidTags.LAVA) || state.is(Blocks.LAVA_CAULDRON)) return false;
                if (wide && dy < 0 && !state.getCollisionShape(level, pos).isEmpty()) supported = true;
            }
            if (wide && !supported) return false;
        }
        return true;
    }

    private static BlockPos landing(ServerPlayer p, RandomSource random, ScanBudget scans) {
        if (!ScanBudget.radius(0, 10)) return null;
        var level = p.level();
        int first = random.nextInt(32);
        for (int n = 0; n < 32; n++) {
            int index = (first + n) % 32;
            int[] offset = RING[index % 8];
            int x = offset[0], z = offset[1];
            for (int turns = index / 8; turns > 0; turns--) {
                int old = x;
                x = -z;
                z = old;
            }
            var base = p.blockPosition().offset(x, 0, z);
            if (!level.getWorldBorder().isWithinBounds(base) || !level.isLoaded(base)) continue;
            for (int dy : HEIGHTS) {
                if (!scans.take()) return null;
                var pos = base.above(dy);
                if (!level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above()) || !SafeFooting.floor(level, pos.below())
                        || !safeArea(level, pos, 2, scans, Footing.SURROUNDINGS)
                        || TravelSafety.occupied(level, pos, pos.above())) continue;
                var box = new AABB(pos).expandTowards(0, 1, 0);
                if (level.noCollision(box) && level.getEntities(p, box).isEmpty()) return pos;
            }
        }
        return null;
    }

    /** Vanilla has loaded the player's original chunks and data. Consume once, even if the terrain changed. */
    static boolean rejoin(ServerPlayer p) {
        var origin = take(p);
        if (origin == null) return false;
        // Saturation is capped by hunger. Refill both even if the landing is no longer safe.
        var food = p.getFoodData();
        food.setFoodLevel(FoodConstants.MAX_FOOD);
        food.setSaturation(FoodConstants.MAX_SATURATION);
        if (origin.dimension() == p.level().dimension() && origin.pos().equals(p.blockPosition()) && TravelSafety.ready(p)) {
            var pos = landing(p, PlayerEvents.random(p), new ScanBudget());
            if (pos != null) {
                TravelSafety.stopMotion(p);
                p.connection.teleport(pos.getX()+.5, pos.getY(), pos.getZ()+.5, Mth.wrapDegrees(p.getYRot()+180), 0);
            }
        }
        return true;
    }
}
