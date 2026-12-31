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

import static com.mars.serversidehorror.PrivateSound.sound;

/** One private, two-block-high tunnel. Positions are never excavated. */
public final class PhantomMining extends SessionPart {
    static final SessionKey<PhantomMining> KEY = new SessionKey<>(PhantomMining::new);
    private Tuning.Mining options = EventId.MINING.options(Tuning.Mining.class);
    private EventRun run;
    private net.minecraft.util.RandomSource random;
    private StepAudio.Sprint sprint;
    private int elapsed;
    private double watchCos;
    private static final double STOP_DISTANCE_SQ = 2.75 * 2.75;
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
        random = PlayerEvents.random(player);
    }

    public boolean active() { return column != null; }
    boolean busy() { return active() || retreat > 0 || torchDelay > 0 || sprint != null; }
    boolean sprinting() { return sprint != null; }

    static boolean request(EventRun run) {
        var mining = KEY.of(run.player);
        if (mining.busy()) return run.fail("Mining is already active. Wait for it to finish.");
        if (!mining.start(run.cause == EventCause.MANUAL))
            return run.fail("No concealed tunnel nearby. Try standing on solid ground or near a hillside.");
        mining.run = run;
        // Commit the command's first swing before reporting success. Movement or a dig packet
        // between the command and the next server tick must not swallow the opening sound.
        if (mining.manual) {
            mining.mineBlock(true);
            run.success("Phantom mining started. Check the Blocks sound volume.");
        }
        return run.start();
    }

    private boolean outsideByDay() {
        if (!options.avoidDaylight() || level.dimension() != Level.OVERWORLD) return false;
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
                && (state.getDestroySpeed(level,pos) >= 0 || state.is(Blocks.BEDROCK)
                    && EventPolicy.maze(level.dimension().identifier().toString()));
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
            var behind = at.relative(player.getDirection().getOpposite(), options.manualDistance());
            for (int dy : new int[]{-2, -3, 0, -1, 1}) {
                var candidate = behind.above(dy);
                if (audible(candidate) && valid(candidate)) return candidate;
            }
        }
        // Reservoir sampling avoids a large list and still finds rare valid starts.
        BlockPos chosen = null;
        int count = 0;
        int max = options.distance().max(), min = options.distance().min();
        for (var pos : BlockPos.betweenClosed(at.offset(-max, -3, -max), at.offset(max, 1, max))) {
            double d = distance2(pos);
            if (d < min * min || d > max * max || (manual && !audible(pos)) || !valid(pos)) continue;
            int weight = natural(pos) ? 3 : 1;
            count += weight;
            if (random.nextInt(count)<weight) chosen = pos.immutable();
        }
        if (chosen != null || !manual) return chosen;
        // A deck, snow layer or raised floor can leave the entire shallow slice exposed.
        // Probe four short lines below it. Keep both blocks hidden and within hearing range.
        var behind = player.getDirection().getOpposite();
        for (int depth = 4; depth <= 11; depth++) {
            for (int radius = Math.min(12, options.manualDistance()); radius >= 3; radius--) {
                var side = behind;
                for (int i = 0; i < 4; i++, side = side.getClockWise()) {
                    var base = at.relative(side, radius).below(depth);
                    double d = distance2(base);
                    if (d >= min * min && d <= max * max && audible(base) && valid(base)) return base;
                }
            }
        }
        return null;
    }

    private boolean audible(BlockPos base) {
        return player.getEyePosition().distanceToSqr(Vec3.atCenterOf(base)) <= 13 * 13;
    }

    boolean start(boolean preview) {
        if (busy()) return false;
        random = PlayerEvents.random(player);
        options = EventId.MINING.options(Tuning.Mining.class);
        elapsed = 0;
        watchCos = Math.cos(Math.toRadians(options.watchDegrees()));
        if (!player.isAlive() || player.hasDisconnected()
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
            if (node.length >= Math.min(16,options.maxColumns()-trail.size())) continue;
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
        if (options.digRange() > 0 && target.lengthSqr() <= options.digRange() * options.digRange()
                && target.normalize().dot(source().subtract(eye).normalize()) > options.digAlignment())
            digging = true;
    }

    private boolean lookingAtMiner() {
        // The tunnel is deliberately hidden. Accept both direct aim and a level
        // look along the sound's bearing without requiring a view through stone.
        Vec3 toward = source().subtract(player.getEyePosition());
        Vec3 view = player.getLookAngle();
        if (view.dot(toward) >= watchCos*toward.length()) return true;
        double horizontal = toward.horizontalDistance();
        return horizontal > 0 && Math.abs(view.y) <= 0.5
                && view.x*toward.x + view.z*toward.z >= watchCos*view.horizontalDistance()*horizontal;
    }

    private boolean investigating() {
        if (digging) {
            awareness = Awareness.DISCOVERED;
            switch (options.interrupt().roll(random::nextInt)) {
                case 1 -> beginRetreat();
                case 2 -> scheduleTorch();
                case 3 -> sprint();
            }
            column = null;
            return true;
        }
        boolean looking = lookingAtMiner();
        gaze = looking ? Math.min(options.watchTicks(),gaze+1) : 0;
        if (waitingForLookAway) {
            waitingForLookAway = looking;
            return looking;
        }
        if (pause > 0) { pause--; return true; }
        // Check every time the player watches, even after an earlier approach
        // made the miner hurry or the timed pause has already expired.
        if (gaze >= options.watchTicks()) {
            awareness = Awareness.SUSPICIOUS;
            return true;
        }
        if (awareness != Awareness.UNAWARE) return false;
        // Only player motion counts. The miner's own approach must not trigger a reaction.
        double approach = player.position().subtract(origin).dot(source().subtract(origin).normalize());
        if (approach < options.approach()) return false;
        awareness = Awareness.SUSPICIOUS;
        switch (options.investigate().roll(random::nextInt)) {
            case 1 -> pause = options.pause().roll(random::nextInt) - 1;
            case 2 -> waitingForLookAway = true;
            case 3 -> { rushing = true; gap = Math.min(gap,1); return false; }
            default -> column = null;
        }
        return true;
    }

    private float pitch() {
        return options.pitch() * (1 - options.pitchVariation() + random.nextFloat() * 2 * options.pitchVariation());
    }

    private void mineBlock(boolean opening) {
        var pos = upper ? column.above() : column;
        var state = level.getBlockState(pos);
        if (age == 0 || material != state) {
            age = 0;
            material = state;
            // Level 0 has a bedrock subfloor. Simulate a stone pick rhythm below it, sound only.
            duration = breakTicks(state.is(Blocks.BEDROCK) ? Blocks.STONE.defaultBlockState() : state,level,pos);
        }
        var type = material.getSoundType();
        if (age < duration) {
            if (age % options.hitIntervalTicks() == 0)
                sound(player,pos,type.getHitSound(),SoundSource.BLOCKS,
                        options.volume()*options.hitVolume()*(type.getVolume()+1f)/(opening ? 2f : 8f),type.getPitch()*0.5f*pitch());
            age++;
            return;
        }
        sound(player,pos,type.getBreakSound(),SoundSource.BLOCKS,options.volume()*options.breakVolume(),pitch());
        age = 0;
        gap = rushing ? 1 : options.gap().roll(random::nextInt);
        if (!upper) {
            upper = true;
            return;
        }
        upper = false;
        trail.add(column);
        if (reached(column)) {
            column = null;
            ending(options.endings().roll(random::nextInt));
        } else {
            if (trail.size() >= options.maxColumns()) column = null;
        }
    }

    @Override void tick() {
        if (run != null && !run.valid()) { stop(true); run = null; return; }
        if (busy() && ++elapsed > options.timeoutTicks()) {
            if (run != null) run.expire("Mining timed out.");
            stop(true);
            run = null;
            return;
        }
        advance();
        if (!busy() && run != null) {
            run.complete();
            run = null;
        }
    }

    @Override void stop(boolean connected) {
        column = null;
        retreat = torchDelay = 0;
        sprint = null;
        if (connected) clearTorch();
        torch = null;
    }

    private void advance() {
        if (sprint != null && sprint.advance(player)) sprint = null;
        if (torch != null && (--torchTicks <= 0 || !level.isLoaded(torch) || !level.isEmptyBlock(torch)
                || !Blocks.REDSTONE_TORCH.defaultBlockState().canSurvive(level,torch))) clearTorch();
        if (torchDelay > 0 && --torchDelay == 0) placeTorch();
        if (retreat > 0) { retreatStep(); return; }
        if (!active()) return;
        int max = Math.max(options.distance().max(), manual ? options.manualDistance() : 0) + 2;
        if ((!manual && outsideByDay()) || distance2(column) > max * max) { column = null; return; }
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
        if (column != null) mineBlock(false);
    }

    void ending(int outcome) {
        switch (outcome) {
            case 1 -> scheduleTorch();
            case 2 -> beginRetreat();
            case 3 -> sprint();
        }
    }

    private void sprint() {
        if (options.sprint().allowed()) sprint = new StepAudio.Sprint(options.sprint());
    }

    private void scheduleTorch() {
        if (options.torchTicks() > 0) torchDelay = options.torchDelay().roll(random::nextInt);
    }

    private void beginRetreat() {
        if (column != null && !trail.contains(column)) trail.add(column);
        retreat = Math.min(options.retreatSteps(),trail.size());
        gap = options.retreatDelayTicks();
    }

    private void retreatStep() {
        if (--gap > 0) return;
        BlockPos pos = trail.removeLast();
        retreat--;
        gap = options.retreatIntervalTicks();
        if (!solid(pos)) { retreat = 0; return; }
        var type = level.getBlockState(pos).getSoundType();
        sound(player,pos,type.getStepSound(),SoundSource.BLOCKS,type.getVolume()*options.retreatVolume()*options.volume(),type.getPitch());
    }

    private void placeTorch() {
        var state = Blocks.REDSTONE_TORCH.defaultBlockState();
        var behind = player.getDirection().getOpposite();
        for (int distance : new int[]{2, 3, 1}) {
            var pos = player.blockPosition().relative(behind,distance);
            if (!level.isLoaded(pos) || !level.isEmptyBlock(pos) || !state.canSurvive(level,pos)) continue;
            clearTorch();
            torch = pos;
            torchTicks = options.torchTicks();
            player.connection.send(new ClientboundBlockUpdatePacket(pos,state));
            sound(player,pos,state.getSoundType().getPlaceSound(),SoundSource.BLOCKS,options.volume()*options.torchVolume(),1);
            return;
        }
    }

    void clearTorch() {
        if (torch != null && level == player.level() && level.isLoaded(torch) && !player.hasDisconnected())
            player.connection.send(new ClientboundBlockUpdatePacket(level,torch));
        torch = null;
    }
}
