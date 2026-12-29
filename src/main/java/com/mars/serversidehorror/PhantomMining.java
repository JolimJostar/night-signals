package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.mars.serversidehorror.CommonClass.random;
import static com.mars.serversidehorror.PlayerEvents.sound;

/** One private, two-block-high tunnel. Positions are never excavated. */
public final class PhantomMining {
    private static final double STOP_DISTANCE_SQ = 2.75 * 2.75;
    // Bound pursuit if the listener keeps moving.
    private static final int MAX_COLUMNS = 18;
    private final ServerPlayer player;
    private final ServerLevel level;
    private final List<BlockPos> trail = new ArrayList<>();
    private BlockPos column, torch;
    private Vec3 origin;
    private BlockState material;
    private boolean manual, upper, reacted, waitingForLookAway, rushing, digging;
    private int age, duration, gap, gaze, pause, torchTicks, retreat;

    PhantomMining(ServerPlayer player) {
        this.player = player;
        this.level = player.level();
    }

    public boolean active() { return column != null; }

    private boolean outsideByDay() {
        if (level.dimension() != Level.OVERWORLD) return false;
        long time = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (time >= 13000 && time < 23000) return false;
        var pos = player.blockPosition();
        // Glass roofs count as shelter, individual tree leaves do not.
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ())
                <= player.getEyeY();
    }

    private boolean solid(BlockPos pos) {
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var state = level.getBlockState(pos);
        return !state.isAir() && state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(level,pos)
                && state.getDestroySpeed(level,pos) >= 0;
    }

    private boolean valid(BlockPos base) { return solid(base) && solid(base.above()); }

    private double distance2(BlockPos base) {
        return Vec3.atCenterOf(base).add(0,0.5,0).distanceToSqr(player.position());
    }

    private BlockPos findStart() {
        var at = player.blockPosition();
        if (manual) {
            var behind = at.relative(player.getDirection().getOpposite(),7);
            for (int dy : new int[]{-2, -3, 0, -1, 1}) {
                var candidate = behind.above(dy);
                if (valid(candidate)) return candidate;
            }
        }
        // Reservoir sampling avoids a large list and still finds rare valid starts.
        BlockPos chosen = null;
        int count = 0;
        for (var pos : BlockPos.betweenClosed(at.offset(-12,-3,-12),at.offset(12,1,12))) {
            double d = distance2(pos);
            if (d < 36 || d > 144 || !valid(pos)) continue;
            if (random.nextInt(++count)==0) chosen = pos.immutable();
        }
        return chosen;
    }

    public boolean start(boolean preview) {
        if (active() || retreat > 0 || !player.isAlive() || player.hasDisconnected()
                || (!preview && outsideByDay())) return false;
        manual = preview;
        column = findStart();
        if (column == null) return false;
        origin = player.position();
        trail.clear();
        upper = reacted = waitingForLookAway = rushing = digging = false;
        age = gap = gaze = pause = 0;
        return true;
    }

    private BlockPos nextColumn(BlockPos from) {
        BlockPos best = null;
        double nearest = distance2(from);
        for (var dir : Direction.Plane.HORIZONTAL) {
            var pos = from.relative(dir);
            double d = distance2(pos);
            if (d < 4 || d >= nearest || trail.contains(pos) || !valid(pos)) continue;
            nearest = d;
            best = pos;
        }
        return best;
    }

    // Same destroy progress as a grounded, dry player without effects. Vanilla
    // Efficiency V adds 5^2 + 1 only when the pickaxe is effective on this block.
    static int breakTicks(BlockState state, ServerLevel level, BlockPos pos) {
        boolean shovel = state.is(Blocks.DIRT) || state.is(Blocks.GRAVEL);
        var tool = new ItemStack(shovel ? Items.DIAMOND_SHOVEL : Items.DIAMOND_PICKAXE);
        float speed = tool.getDestroySpeed(state);
        if (!shovel && speed > 1) speed += 26;
        int divisor = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state) ? 30 : 100;
        float progress = speed / state.getDestroySpeed(level,pos) / divisor;
        return Math.max(1,(int)Math.ceil(1.0 / progress));
    }

    private Vec3 source() { return Vec3.atCenterOf(column).add(0,0.5,0); }

    void dugAt(BlockPos pos) {
        if (!active() || reacted) return;
        var eye = player.getEyePosition();
        var target = Vec3.atCenterOf(pos).subtract(eye);
        if (target.lengthSqr() <= 36 && target.normalize().dot(source().subtract(eye).normalize()) > 0.85)
            digging = true;
    }

    private boolean investigating() {
        var direction = source().subtract(player.getEyePosition()).normalize();
        boolean looking = player.getLookAngle().dot(direction) >= 0.94;
        if (waitingForLookAway) {
            waitingForLookAway = looking;
            return looking;
        }
        if (pause > 0) { pause--; return true; }
        if (reacted) return false;
        gaze = looking ? gaze + 1 : 0;
        // Only player motion counts. The miner's own approach must not trigger a reaction.
        double approach = player.position().subtract(origin).dot(source().subtract(origin).normalize());
        if (gaze < 20 && approach < 1.5 && !digging) return false;
        reacted = true;
        int roll = random.nextInt(100);
        if (roll < 35) column = null;
        else if (roll < 65) pause = 79 + random.nextInt(101);
        else if (roll < 90) waitingForLookAway = true;
        else { rushing = true; gap = Math.min(gap,1); return false; }
        return true;
    }

    private float pitch() { return 0.95f + random.nextFloat()*0.1f; }

    private void mineBlock() {
        var pos = upper ? column.above() : column;
        var state = level.getBlockState(pos);
        if (age == 0 || material != state) {
            age = 0;
            material = state;
            duration = breakTicks(state,level,pos);
        }
        var type = material.getSoundType();
        if (age < duration) {
            if (age % 4 == 0)
                sound(player,pos,type.getHitSound(),SoundSource.BLOCKS,
                        (type.getVolume()+1f)/8f,type.getPitch()*0.5f*pitch());
            age++;
            return;
        }
        sound(player,pos,type.getBreakSound(),SoundSource.BLOCKS,1f,pitch());
        age = 0;
        gap = rushing ? 1 : 2 + random.nextInt(3);
        if (!upper) {
            upper = true;
            return;
        }
        upper = false;
        trail.add(column);
        if (distance2(column) <= STOP_DISTANCE_SQ) {
            column = null;
            finish(random.nextInt(100));
        } else {
            column = trail.size() < MAX_COLUMNS ? nextColumn(column) : null;
        }
    }

    void tick() {
        if (torch != null && (--torchTicks <= 0 || !level.isLoaded(torch) || !level.isEmptyBlock(torch)
                || !Blocks.REDSTONE_TORCH.defaultBlockState().canSurvive(level,torch))) clearTorch();
        if (retreat > 0) { retreatStep(); return; }
        if (!active()) return;
        if ((!manual && outsideByDay()) || distance2(column) > 14*14) { column = null; return; }
        if (!valid(column)) {
            column = nextColumn(trail.isEmpty() ? column : trail.getLast());
            upper = false;
            age = 0;
            if (column == null) return;
        }
        if (investigating()) return;
        if (distance2(column) < 4) { column = null; return; }
        if (gap > 0 && --gap > 0) return;
        // The player may move during a pause or between one pair and the next.
        if (!upper && age == 0 && !trail.isEmpty()) {
            column = nextColumn(trail.getLast());
            if (column == null) return;
        }
        mineBlock();
    }

    void finish(int roll) {
        if (roll < 55) return;
        if (roll < 80) placeTorch();
        else if (roll < 95) retreat = Math.min(5,trail.size());
        else Footsteps.sprintBehind(player);
    }

    private void retreatStep() {
        if (--gap > 0) return;
        BlockPos pos = trail.removeLast();
        retreat--;
        gap = 8;
        if (!solid(pos)) { retreat = 0; return; }
        var type = level.getBlockState(pos).getSoundType();
        sound(player,pos,type.getStepSound(),SoundSource.BLOCKS,type.getVolume()*1.35f,type.getPitch());
    }

    private void placeTorch() {
        var state = Blocks.REDSTONE_TORCH.defaultBlockState();
        var behind = player.getDirection().getOpposite();
        for (int distance : new int[]{2, 3, 1}) {
            var pos = player.blockPosition().relative(behind,distance);
            if (!level.isLoaded(pos) || !level.isEmptyBlock(pos) || !state.canSurvive(level,pos)) continue;
            clearTorch();
            torch = pos;
            torchTicks = 600;
            player.connection.send(new ClientboundBlockUpdatePacket(pos,state));
            sound(player,pos,state.getSoundType().getPlaceSound(),SoundSource.BLOCKS,1,1);
            return;
        }
    }

    void clearTorch() {
        if (torch != null && level == player.level() && level.isLoaded(torch) && !player.hasDisconnected())
            player.connection.send(new ClientboundBlockUpdatePacket(level,torch));
        torch = null;
    }
}
