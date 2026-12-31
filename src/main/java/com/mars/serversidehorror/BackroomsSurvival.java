package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.EventId.BACKROOMS;

/** Observe a physical encounter once. Never teleport from inside damage processing. */
final class BackroomsSurvival extends SessionPart {
    private static final SessionKey<BackroomsSurvival> KEY = new SessionKey<>(p -> new BackroomsSurvival());
    private int hits, escapeTicks;
    private boolean ready;

    private static Tuning.Travel options() { return BACKROOMS.options(Tuning.Travel.class); }

    private static boolean survival(ServerPlayer player) {
        return TravelSafety.ready(player) && !player.isSpectator() && !player.getAbilities().instabuild
                && !player.isChangingDimension();
    }

    static void hit(ServerPlayer player) {
        if (player.level().dimension() != Level.OVERWORLD || !options().noclip()
                || !options().levels().contains(0) || !survival(player)) return;
        var state = KEY.of(player);
        if (++state.hits == options().suffocationHits()) state.ready = true;
    }

    private static boolean touchingExit(ServerPlayer player) {
        if (!TravelSafety.ready(player) || player.isSpectator() || player.isChangingDimension()) return false;
        var world = player.level();
        var generator = (BackroomsGenerator)world.getChunkSource().getGenerator();
        for (var pos : BlockPos.betweenClosed(player.getBoundingBox().deflate(1.0E-7))) {
            if (world.isLoaded(pos) && world.getBlockState(pos).is(Blocks.STRUCTURE_VOID)
                    && generator.exitAt(pos)) return true;
        }
        return false;
    }

    static boolean tickPlayer(ServerPlayer player) {
        var world = player.level();
        if (!Backrooms.inside(world)) {
            var state = KEY.find(player);
            if (state == null || state.hits == 0) return false;
            if (!survival(player) || !player.isInWall()) {
                state.hits = 0;
                state.ready = false;
            }
            if (!state.ready) return false;
            state.ready = false;
            return CommonClass.chanceOneIn(PlayerEvents.random(player), BACKROOMS.rule().oneIn());
        }
        var state = KEY.of(player);
        // The emergency gesture is only for trips where normal progression is unavailable.
        if (player.isShiftKeyDown() && player.getXRot() <= -80 && TravelSafety.ready(player)) {
            if (++state.escapeTicks == 100 && (!options().automaticTransitions() || options().levels().size() < 6
                    || ((BackroomsGenerator)world.getChunkSource().getGenerator()).source == null
                    || EventPolicy.blocked(player, BACKROOMS, EventCause.NATURAL) != null)) {
                String error = Backrooms.leave(player);
                if (error != null) error = Backrooms.escape(player);
                if (error != null) player.sendSystemMessage(Text.component(error));
                return false;
            }
        } else state.escapeTicks = 0;
        return options().automaticTransitions() && touchingExit(player);
    }

    static boolean start(EventRun run) {
        var player = run.player;
        var here = BackroomsLevel.current(player.level());
        var travel = options();
        if (here == null) {
            var state = KEY.find(player);
            if (!survival(player) || player.level().dimension() != Level.OVERWORLD || state == null || !travel.noclip()
                    || state.hits != travel.suffocationHits() || !player.isInWall()) return false;
            var origin = safeOrigin(player);
            return origin != null && Backrooms.visit(run, BackroomsLevel.LOBBY, false, origin);
        }
        if (!travel.automaticTransitions() || !touchingExit(player)) return false;
        int destination = here.exit(run.random, travel.levels());
        if (destination >= 0) return Backrooms.visit(run, BackroomsLevel.values()[destination], false);
        String error = Backrooms.respawn(player);
        return error == null || run.fail(error);
    }

    // A suffocating player cannot return to the original block. Search loaded footing nearby.
    private static BackroomsReturns.Origin safeOrigin(ServerPlayer player) {
        var world = player.level();
        var here = player.blockPosition();
        for (int dy : new int[]{0,1,2,-1}) for (int r=0; r<=3; r++) for (int dx=-r;dx<=r;dx++) for (int dz=-r;dz<=r;dz++) {
            if (Math.max(Math.abs(dx),Math.abs(dz))!=r) continue;
            var feet = here.offset(dx,dy,dz);
            if (!world.isLoaded(feet) || !world.isInWorldBounds(feet.above())) continue;
            var ground = world.getBlockState(feet.below());
            if (!ground.isFaceSturdy(world,feet.below(),net.minecraft.core.Direction.UP)
                    || ground.is(Blocks.MAGMA_BLOCK) || ground.is(Blocks.CACTUS)
                    || !world.isEmptyBlock(feet) || !world.isEmptyBlock(feet.above())) continue;
            var target = Vec3.atBottomCenterOf(feet);
            if (TravelSafety.clear(world,target,false))
                return new BackroomsReturns.Origin(world.dimension(),target,player.getYRot(),player.getXRot());
        }
        return null;
    }
}
