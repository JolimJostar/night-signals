package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Only short, loaded searches. Candidates for a response are collected at delivery time. */
final class KnockSites {
    record Source(BlockPos pos, BlockState state, boolean door) {
        boolean matches(BlockPos at) {
            return pos.equals(at) || door && pos.below().equals(at);
        }

        boolean intact(ServerLevel level) {
            if (!level.isLoaded(pos) || level.getBlockState(pos) != state) return false;
            return !door || DoorAccess.intact(level, pos.below(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        }

        boolean near(ServerPlayer player) {
            // Standing exactly three blocks away still counts despite the small eye-height offset.
            var delta = Vec3.atCenterOf(pos).subtract(player.getEyePosition());
            return Math.abs(delta.y) <= 3 && delta.horizontalDistanceSqr() <= 9;
        }

        boolean investigating(ServerPlayer player) {
            var eye = player.getEyePosition();
            double distance = eye.distanceTo(Vec3.atCenterOf(pos));
            if (distance > 16) return false;
            var end = eye.add(player.getLookAngle().scale(distance + 1.5));
            var to = BlockPos.containing(end);
            if (!CommonClass.loadedArea(player.level(), player.getBlockX(), player.getBlockZ(), to.getX(), to.getZ()))
                return false;
            var hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK) return false;
            var at = hit.getBlockPos();
            // Looking through the neighboring pane of a wide window also counts.
            return matches(at) || !door && pos.distManhattan(at) == 1 && glass(player.level().getBlockState(at));
        }
    }

    record Furniture(BlockPos pos, BlockState state, BlockPos partner, BlockState partnerState) {
        boolean valid(ServerLevel level) {
            if (!level.isLoaded(pos) || level.getBlockState(pos) != state) return false;
            if (state.is(BlockTags.WOODEN_DOORS)) return DoorAccess.intact(level, pos, state);
            return idle(level, pos) && (partner == null || level.isLoaded(partner)
                    && level.getBlockState(partner) == partnerState && idle(level, partner));
        }

        private static boolean idle(ServerLevel level, BlockPos pos) {
            return level.getBlockState(pos).is(Blocks.CHEST) && level.getBlockEntity(pos) instanceof ChestBlockEntity
                    && ChestBlockEntity.getOpenCount(level, pos) == 0 && !ChestBlock.isChestBlockedAt(level, pos);
        }
    }

    private final ServerPlayer player;
    private final ServerLevel level;
    private final Vec3 eye;
    private Source door, window;
    private double bestDoor = Double.MAX_VALUE, bestWindow = Double.MAX_VALUE;
    Furniture chest, otherDoor;
    Source second;

    KnockSites(ServerPlayer player) {
        this.player = player;
        level = player.level();
        eye = player.getEyePosition();
    }

    private static boolean glass(BlockState state) {
        return state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE) || state.is(Blocks.TINTED_GLASS)
                || state.getBlock() instanceof StainedGlassBlock || state.getBlock() instanceof StainedGlassPaneBlock;
    }

    private static boolean surface(BlockState state) {
        return state.is(BlockTags.WOODEN_DOORS) || glass(state);
    }

    private boolean stand(BlockPos feet) {
        return level.isLoaded(feet) && level.getBlockState(feet).isAir() && level.getBlockState(feet.above()).isAir()
                && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP);
    }

    private boolean window(BlockPos pos) {
        // A vertical opening needs dry space on both sides and room for a visitor at head height.
        for (var dir : Direction.Plane.HORIZONTAL) {
            var inside = pos.relative(dir);
            if (level.isLoaded(inside) && level.getBlockState(inside).isAir()
                    && stand(pos.relative(dir.getOpposite()).below())) return true;
        }
        return false;
    }

    private Source source(BlockPos pos, BlockState state) {
        if (state.is(BlockTags.WOODEN_DOORS)) {
            if (!DoorAccess.eligible(state) || !DoorAccess.intact(level, pos, state)) return null;
            var facing = state.getValue(DoorBlock.FACING);
            if (!stand(pos.relative(facing)) && !stand(pos.relative(facing.getOpposite()))) return null;
            return new Source(pos.above().immutable(), level.getBlockState(pos.above()), true);
        }
        return glass(state) && state.getFluidState().isEmpty() && window(pos)
                ? new Source(pos.immutable(), state, false) : null;
    }

    Source find(EventRun run, Knocking.Source mode, Tuning.Range range) {
        if (!ScanBudget.radius(range.min(), range.max())) return null;
        var search = new BlockSearch(level, player.blockPosition(), range.max(), 2, KnockSites::surface);
        search.advance(run.scans, (pos, state) -> {
            boolean wood = state.is(BlockTags.WOODEN_DOORS);
            if (mode == Knocking.Source.DOOR && !wood || mode == Knocking.Source.WINDOW && wood) return true;
            var candidate = source(pos, state);
            if (candidate == null) return true;
            var delta = Vec3.atCenterOf(candidate.pos).subtract(eye);
            double distance = delta.length();
            if (distance < range.min() || distance > range.max()) return true;
            double score = distance + run.random.nextDouble() * 3 + (delta.normalize().dot(player.getLookAngle()) > .85 ? 4 : 0);
            if (wood && score < bestDoor) { door = candidate; bestDoor = score; }
            if (!wood && score < bestWindow) { window = candidate; bestWindow = score; }
            return true;
        });
        return window == null || door != null && run.random.nextInt(100) < 65 ? door : window;
    }

    private boolean unseen(BlockPos pos) {
        var delta = Vec3.atCenterOf(pos).subtract(eye);
        var gaze = player.getLookAngle();
        return delta.lengthSqr() <= 81 && delta.dot(gaze) < -1 && delta.x * gaze.x + delta.z * gaze.z < -.8;
    }

    void alternatives(EventRun run, Source original) {
        int radius = Math.min(9, Settings.current().limits.maxRadius());
        var search = new BlockSearch(level, player.blockPosition(), radius, 2, s -> surface(s) || s.is(Blocks.CHEST));
        search.advance(run.scans, (at, state) -> {
            if (original.matches(at) || !unseen(at)) return true;
            var pos = at.immutable();
            if (state.is(Blocks.CHEST)) {
                var partner = state.getValue(ChestBlock.TYPE) == ChestType.SINGLE ? null :
                        ChestBlock.getConnectedBlockPos(pos, state);
                if (partner != null && (!level.isLoaded(partner) || !unseen(partner))) return true;
                var lid = new Furniture(pos, state, partner, partner == null ? null : level.getBlockState(partner));
                if (lid.valid(level) && nearer(pos, chest)) chest = lid;
            } else {
                if (state.is(BlockTags.WOODEN_DOORS) && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
                        && !state.getValue(DoorBlock.POWERED) && unseen(pos.above()) && nearer(pos, otherDoor)
                        && pos.distToCenterSqr(player.position()) > 4 && DoorAccess.intact(level, pos, state))
                    otherDoor = new Furniture(pos, state, null, null);
                if (second == null && pos.distSqr(original.pos) >= 9) {
                    var next = source(pos, state);
                    if (next != null && unseen(next.pos)) second = next;
                }
            }
            return true;
        });
    }

    private boolean nearer(BlockPos pos, Furniture best) {
        return best == null || pos.distToCenterSqr(eye) < best.pos.distToCenterSqr(eye);
    }

    BlockPos mining() {
        for (int depth = 3; depth <= 6; depth++) {
            var at = player.blockPosition().below(depth);
            if (level.isLoaded(at) && level.getBlockState(at).isSolidRender()
                    && level.getBlockState(at.above()).isSolidRender() && !level.getBlockState(at).is(Blocks.BEDROCK))
                return at;
        }
        return null;
    }

    // Choose a straight route once. Turning around cannot move the sound source with the listener.
    java.util.List<BlockPos> walk(int length) {
        var back = player.getDirection().getOpposite();
        var best = new java.util.ArrayList<BlockPos>();
        for (var dir : new Direction[]{back, back.getClockWise(), back.getCounterClockWise()}) {
            var path = new java.util.ArrayList<BlockPos>();
            var feet = player.blockPosition().relative(back);
            for (int i = 0; i < length && stand(feet); i++, feet = feet.relative(dir)) path.add(feet.below());
            if (path.size() > best.size()) best = path;
            if (best.size() == length) break;
        }
        return best;
    }
}
