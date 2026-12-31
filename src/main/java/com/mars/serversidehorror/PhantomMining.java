package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.mars.serversidehorror.PrivateSound.sound;

/** One private, two-block-high tunnel. Positions are never excavated. */
final class PhantomMining extends SessionPart {
    static final SessionKey<PhantomMining> KEY = new SessionKey<>(PhantomMining::new);
    private Tuning.Mining options = EventId.MINING.options(Tuning.Mining.class);
    private EventRun run;
    private net.minecraft.util.RandomSource random;
    private StepAudio.Sprint sprint;
    private int elapsed;
    private double watchCos;
    private final MiningTunnel tunnel;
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
        tunnel = new MiningTunnel(player);
        random = PlayerEvents.random(player);
    }

    boolean active() { return column != null; }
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

    boolean start(boolean preview) {
        if (busy()) return false;
        random = PlayerEvents.random(player);
        options = EventId.MINING.options(Tuning.Mining.class);
        elapsed = 0;
        watchCos = Math.cos(Math.toRadians(options.watchDegrees()));
        if (!player.isAlive() || player.hasDisconnected()
                || (!preview && tunnel.outsideByDay(options))) return false;
        manual = preview;
        column = tunnel.findStart(options, random, manual);
        if (column == null) return false;
        origin = player.position();
        trail.clear();
        awareness = Awareness.UNAWARE;
        upper = waitingForLookAway = rushing = digging = false;
        age = gap = gaze = pause = 0;
        return true;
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
        if (tunnel.reached(column)) {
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
        double distance = tunnel.distance2(column);
        if ((!manual && tunnel.outsideByDay(options)) || distance > max * max) { column = null; return; }
        if (investigating()) return;
        if (distance < 4) { column = null; return; }
        if (gap > 0 && --gap > 0) return;
        // The player may move during a pause or between one pair and the next.
        if (!upper && age == 0 && !trail.isEmpty()) {
            column = tunnel.nextColumn(trail.getLast(), trail, options.maxColumns());
        } else if (!tunnel.valid(column)) {
            column = tunnel.nextColumn(trail.isEmpty() ? column : trail.getLast(), trail, options.maxColumns());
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
        if (!tunnel.solid(pos)) { retreat = 0; return; }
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
