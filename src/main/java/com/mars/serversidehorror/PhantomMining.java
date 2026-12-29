package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.PriorityQueue;

import static com.mars.serversidehorror.CommonClass.random;
import static com.mars.serversidehorror.PlayerEvents.sound;

/** One private, two-block-high tunnel. Positions are never excavated. */
public final class PhantomMining {
    private static final int WATCH_TICKS = 10;
    private static final double WATCH_COS = Math.cos(Math.toRadians(30));
    private static final double STOP_DISTANCE_SQ = 2.75 * 2.75;
    // Bound pursuit if the listener keeps moving.
    private static final int MAX_COLUMNS = 18;
    private final ServerPlayer player;
    private final ServerLevel level;
    private final List<BlockPos> trail = new ArrayList<>();
    private BlockPos column, torch;
    private Vec3 origin;
    private BlockState material;
    private enum Awareness { UNAWARE, SUSPICIOUS, DISCOVERED }
    private Awareness awareness;
    private boolean manual, upper, waitingForLookAway, rushing, digging;
    private int torchDelay;
    private int age, duration, gap, gaze, pause, torchTicks, retreat;

    PhantomMining(ServerPlayer player) {
        this.player = player;
        this.level = player.level();
    }

    public boolean active() { return column != null; }
    boolean busy() { return active() || retreat > 0 || torchDelay > 0; }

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

    // Only faces on the viewer's side can be visible. Require a full layer
    // over those faces, including when the player is looking elsewhere.
    private boolean covered(BlockPos pos) {
        var toEye = player.getEyePosition().subtract(Vec3.atCenterOf(pos));
        for (Direction side : Direction.values()) {
            double toward = toEye.x*side.getStepX()+toEye.y*side.getStepY()+toEye.z*side.getStepZ();
            if (toward <= 0.5) continue;
            var cover = pos.relative(side);
            if (!level.isLoaded(cover) || !level.getBlockState(cover).isSolidRender()) return false;
        }
        return true;
    }

    private boolean valid(BlockPos base) {
        return solid(base) && solid(base.above()) && covered(base) && covered(base.above())
                && !CommonClass.canSeeBlock(player,base) && !CommonClass.canSeeBlock(player,base.above());
    }

    private boolean natural(BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(Blocks.DIRT) || state.is(Blocks.GRAVEL) || state.is(Blocks.END_STONE);
    }

    private boolean reached(BlockPos pos) {
        double dx = pos.getX()+0.5-player.getX(), dz = pos.getZ()+0.5-player.getZ();
        return dx*dx+dz*dz <= STOP_DISTANCE_SQ && distance2(pos) <= 12.25;
    }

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
            int weight = natural(pos) ? 3 : 1;
            count += weight;
            if (random.nextInt(count)<weight) chosen = pos.immutable();
        }
        return chosen;
    }

    public boolean start(boolean preview) {
        if (busy() || !player.isAlive() || player.hasDisconnected()
                || (!preview && outsideByDay())) return false;
        manual = preview;
        column = findStart();
        if (column == null) return false;
        origin = player.position();
        trail.clear();
        awareness = Awareness.UNAWARE;
        upper = waitingForLookAway = rushing = digging = false;
        age = gap = gaze = pause = 0;
        return true;
    }

    private record Node(BlockPos pos, BlockPos first, int length, double cost, double priority)
            implements Comparable<Node> {
        public int compareTo(Node other) { return Double.compare(priority,other.priority); }
    }

    // A bounded A* search returns only the first step. Replan each section
    // against live terrain. Never cross air or revisit a completed section.
    private BlockPos nextColumn(BlockPos from) {
        var open = new PriorityQueue<Node>();
        var cost = new HashMap<BlockPos,Double>();
        var blocked = new HashSet<>(trail);
        open.add(new Node(from,null,0,0,0));
        cost.put(from,0.0);
        double startDistance = Math.sqrt(distance2(from));
        double closest = startDistance;
        BlockPos fallback = null;
        for (int visited=0; visited<128 && !open.isEmpty(); visited++) {
            var node = open.remove();
            if (node.cost > cost.get(node.pos)) continue;
            if (node.first != null && reached(node.pos)) return node.first;
            if (node.length >= Math.min(16,MAX_COLUMNS-trail.size())) continue;
            for (var dir : Direction.Plane.HORIZONTAL) {
                var pos = node.pos.relative(dir);
                if (blocked.contains(pos)) continue;
                double d = Math.sqrt(distance2(pos));
                if (d < 2 || d > Math.min(14,startDistance+2)) continue;
                double nextCost = node.cost + 1;
                if (cost.getOrDefault(pos,Double.MAX_VALUE) <= nextCost) continue;
                if (!valid(pos)) { blocked.add(pos); continue; }
                if (!natural(pos)) nextCost += 0.6;
                if (cost.getOrDefault(pos,Double.MAX_VALUE) <= nextCost) continue;
                var first = node.first == null ? pos : node.first;
                cost.put(pos,nextCost);
                open.add(new Node(pos,first,node.length+1,nextCost,nextCost+d));
                if (d < closest) { closest = d; fallback = first; }
            }
        }
        return fallback;
    }

    // Same destroy progress as a grounded, dry player without effects. Vanilla
    // Efficiency V adds 5^2 + 1 only when the axe or pickaxe is effective on this block.
    static int breakTicks(BlockState state, ServerLevel level, BlockPos pos) {
        boolean shovel = state.is(Blocks.DIRT) || state.is(Blocks.GRAVEL)
                || state.is(BlockTags.SAND) || state.is(Blocks.CLAY);
        boolean shears = state.is(BlockTags.WOOL);
        boolean axe = state.is(BlockTags.LOGS) || state.is(BlockTags.PLANKS);
        var tool = new ItemStack(shovel ? Items.DIAMOND_SHOVEL : shears ? Items.SHEARS
                : axe ? Items.DIAMOND_AXE : Items.DIAMOND_PICKAXE);
        float speed = tool.getDestroySpeed(state);
        if (!shovel && !shears && speed > 1) speed += 26;
        int divisor = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state) ? 30 : 100;
        float progress = speed / state.getDestroySpeed(level,pos) / divisor;
        return Math.max(1,(int)Math.ceil(1.0 / progress));
    }

    private Vec3 source() { return Vec3.atCenterOf(column).add(0,0.5,0); }

    void dugAt(BlockPos pos) {
        if (!active() || awareness == Awareness.DISCOVERED) return;
        var eye = player.getEyePosition();
        var target = Vec3.atCenterOf(pos).subtract(eye);
        if (target.lengthSqr() <= 36 && target.normalize().dot(source().subtract(eye).normalize()) > 0.85)
            digging = true;
    }

    private boolean lookingAtMiner() {
        // The tunnel is deliberately hidden. Accept both direct aim and a level
        // look along the sound's bearing without requiring a view through stone.
        Vec3 toward = source().subtract(player.getEyePosition());
        Vec3 view = player.getLookAngle();
        if (view.dot(toward) >= WATCH_COS*toward.length()) return true;
        double horizontal = toward.horizontalDistance();
        return horizontal > 0 && Math.abs(view.y) <= 0.5
                && view.x*toward.x + view.z*toward.z >= WATCH_COS*view.horizontalDistance()*horizontal;
    }

    private boolean investigating() {
        if (digging) {
            awareness = Awareness.DISCOVERED;
            int roll = random.nextInt(100);
            if (roll >= 90) Footsteps.sprintBehind(player);
            else if (roll >= 75) scheduleTorch();
            else if (roll >= 50) beginRetreat();
            column = null;
            return true;
        }
        boolean looking = lookingAtMiner();
        gaze = looking ? Math.min(WATCH_TICKS,gaze+1) : 0;
        if (waitingForLookAway) {
            waitingForLookAway = looking;
            return looking;
        }
        if (pause > 0) { pause--; return true; }
        // Check every time the player watches, even after an earlier approach
        // made the miner hurry or the timed pause has already expired.
        if (gaze >= WATCH_TICKS) {
            awareness = Awareness.SUSPICIOUS;
            return true;
        }
        if (awareness != Awareness.UNAWARE) return false;
        // Only player motion counts. The miner's own approach must not trigger a reaction.
        double approach = player.position().subtract(origin).dot(source().subtract(origin).normalize());
        if (approach < 1.5) return false;
        awareness = Awareness.SUSPICIOUS;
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
        if (reached(column)) {
            column = null;
            finish(random.nextInt(100));
        } else {
            if (trail.size() >= MAX_COLUMNS) column = null;
        }
    }

    void tick() {
        if (torch != null && (--torchTicks <= 0 || !level.isLoaded(torch) || !level.isEmptyBlock(torch)
                || !Blocks.REDSTONE_TORCH.defaultBlockState().canSurvive(level,torch))) clearTorch();
        if (torchDelay > 0 && --torchDelay == 0) placeTorch();
        if (retreat > 0) { retreatStep(); return; }
        if (!active()) return;
        if ((!manual && outsideByDay()) || distance2(column) > 14*14) { column = null; return; }
        if (investigating()) return;
        if (distance2(column) < 4) { column = null; return; }
        if (gap > 0 && --gap > 0) return;
        // The player may move during a pause or between one pair and the next.
        if (!upper && age == 0 && !trail.isEmpty()) {
            column = nextColumn(trail.getLast());
        } else if (!valid(column)) {
            column = nextColumn(trail.isEmpty() ? column : trail.getLast());
            upper = false;
            age = 0;
        }
        if (column != null) mineBlock();
    }

    void finish(int roll) {
        if (roll < 55) return;
        if (roll < 80) scheduleTorch();
        else if (roll < 95) beginRetreat();
        else Footsteps.sprintBehind(player);
    }

    private void scheduleTorch() { torchDelay = 8 + random.nextInt(9); }

    private void beginRetreat() {
        if (column != null && !trail.contains(column)) trail.add(column);
        retreat = Math.min(5,trail.size());
        gap = 4;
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
