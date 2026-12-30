package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.CombatAccessor;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import static com.mars.serversidehorror.EventId.STUCK_DOOR;

/** Reject one viewer's door uses briefly, leaving the actual blocks alone. */
final class StuckDoor extends SessionPart {
    static final SessionKey<StuckDoor> KEY = new SessionKey<>(StuckDoor::new);
    private static Tuning.Stuck options() { return STUCK_DOOR.options(Tuning.Stuck.class); }
    private EventRun run;
    // Both halves of these vanilla 26.3 textures are opaque.
    private static final Set<Block> SOLID = Set.of(Blocks.SPRUCE_DOOR,Blocks.DARK_OAK_DOOR,
            Blocks.BIRCH_DOOR,Blocks.MANGROVE_DOOR,Blocks.PALE_OAK_DOOR,Blocks.CRIMSON_DOOR,Blocks.WARPED_DOOR);
    private final ServerPlayer player;
    private final ServerLevel level;
    private int armed, age;
    private Leaf first, second;
    private DoorTarget target;
    private boolean locked, directInput;
    private int digDelay;
    private BlockPos released, releasedPartner;
    private Boolean nextRoll;

    StuckDoor(ServerPlayer player) {
        this.player=player;
        level=player.level();
    }

    private static StuckDoor heldByOther(ServerPlayer player, BlockPos pos) {
        return PlayerEvents.first(KEY, door -> door.player != player && door.level == player.level() && door.holds(pos));
    }

    static boolean blockDoor(ServerPlayer player, BlockPos pos, BlockState state, BooleanSupplier startNatural) {
        if (state.getValue(DoorBlock.OPEN) || !((DoorBlock)state.getBlock()).type().canOpenByHand()) return false;
        var lower = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER ? pos : pos.below();
        var other = heldByOther(player, lower);
        if (other != null) {
            other.cancel();
            return false;
        }
        var door = KEY.find(player);
        return door != null && door.use(lower, startNatural);
    }

    static boolean request(EventRun run) {
        var door = KEY.of(run.player);
        if (run.manual()) return door.arm(run);
        if (door.locked || door.first == null || !door.valid()) return false;
        var world = run.player.level().getServer().overworld();
        var saved = world.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        long now = world.getLevelData().getGameTime();
        saved.setDoorReadyAt(run.player.getUUID(), now + 20L * run.id.rule().cooldownSeconds());
        door.engage(run);
        return true;
    }

    private void engage(EventRun request) {
        locked = true;
        nextRoll = null;
        age = armed = 0;
        run = request;
        run.start();
    }

    private static boolean solid(BlockState state) {
        if (!SOLID.contains(state.getBlock())) return false;
        var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return options().materials().contains(id.substring(0, id.length() - "_door".length()));
    }

    private record Leaf(BlockPos pos,BlockState state) {
        boolean valid(ServerLevel level) {
            if (!level.isLoaded(pos) || !solid(state) || state.getValue(DoorBlock.OPEN)
                    || state.getValue(DoorBlock.POWERED) || state.getValue(DoorBlock.HALF)!=DoubleBlockHalf.LOWER
                    || level.getBlockState(pos)!=state) return false;
            var top=pos.above();
            return level.getBlockState(top)==state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER)
                    && !level.hasNeighborSignal(pos) && !level.hasNeighborSignal(top);
        }

        void correct(ServerPlayer viewer) {
            viewer.connection.send(new ClientboundBlockUpdatePacket(viewer.level(),pos));
            viewer.connection.send(new ClientboundBlockUpdatePacket(viewer.level(),pos.above()));
        }
    }

    private boolean arm(EventRun request) {
        if (active() || armed > 0) return request.fail("A door is already stuck or armed.");
        digDelay = 0;
        released = releasedPartner = null;
        armed = options().armTicks();
        run = request;
        run.queue();
        return run.success(Text.pick("Try a closed, unpowered opaque door within " + armed + " ticks.",
                "Попробуйте открыть закрытую непрозрачную дверь без сигнала редстоуна в течение " + armed + " тактов."));
    }

    boolean active() { return locked; }

    boolean holds(BlockPos lower) {
        return locked && covers(lower);
    }

    private boolean covers(BlockPos lower) {
        return first!=null && (first.pos.equals(lower) || second!=null && second.pos.equals(lower));
    }

    @Override void stop(boolean connected) {
        if (connected && target != null) target.remove(player);
        target = null;
        locked = false;
        armed = 0;
        first = second = null;
        run = null;
    }

    void cancel() {
        if (locked && run != null) { run.cancel("Lock interrupted."); run = null; }
        if (target!=null) target.remove(player);
        target=null;
        first=second=null;
        locked=false;
    }

    private boolean combat() {
        return ((CombatAccessor)player.getCombatTracker()).nightSignalsInCombat()
                || player.getLastHurtByMob()!=null && player.tickCount-player.getLastHurtByMobTimestamp()<100
                || player.getLastHurtMob()!=null && player.tickCount-player.getLastHurtMobTimestamp()<100;
    }

    private boolean valid() {
        return player.isAlive() && player.level()==level && !player.isSpectator() && !combat()
                && first.pos.closerToCenterThan(player.position(),6)
                && first.valid(level) && (second==null || second.valid(level));
    }

    private boolean available() {
        if (armed > 0) return run != null && run.valid();
        return EventPolicy.blocked(player, STUCK_DOOR, EventCause.NATURAL) == null;
    }

    // Touch clients can send a block use without ever targeting a Java Interaction.
    // Detection may lag login. Remember a positive match only for this player session.
    private boolean usesBlockInput() {
        if (!directInput) directInput = player.getGameProfile().name().startsWith(".")
                || GeyserPlayers.isBedrock(player.getUUID());
        return directInput;
    }

    private boolean use(BlockPos lower, BooleanSupplier startNatural) {
        if (locked) {
            if (!valid()) { cancel(); return false; }
            if (!covers(lower)) return false;
        } else {
            boolean retry = lower.equals(released) || lower.equals(releasedPartner);
            released = releasedPartner = null;
            if (retry || !eligible(lower) || !available()) return false;
            var roll = nextRoll;
            nextRoll = null;
            cancel();
            // A Java block click that beat the target packets must still open normally.
            if (!usesBlockInput() || !selectLeaves(lower)) return false;
            if (armed > 0) engage(run);
            else {
                boolean won = roll != null ? roll : CommonClass.chanceOneIn(
                        PlayerEvents.random(player), STUCK_DOOR.rule().oneIn());
                if (!won || !startNatural.getAsBoolean()) { cancel(); return false; }
            }
        }
        // Correct any locally predicted opening for this player, including the other leaf.
        first.correct(player);
        if (second != null) second.correct(player);
        return true;
    }

    private boolean eligible(BlockPos lower) {
        return player.isAlive() && !player.isSpectator() && !combat()
                && lower.closerToCenterThan(player.position(),6)
                && new Leaf(lower,level.getBlockState(lower)).valid(level);
    }

    private BlockPos aimedDoor() {
        if (!(player.pick(Math.min(player.blockInteractionRange(),player.entityInteractionRange()),1,false)
                instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK) return null;
        var pos=hit.getBlockPos();
        var state=level.getBlockState(pos);
        if (!solid(state)) return null;
        return state.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER ? pos : pos.below();
    }

    private void prepare() {
        // Cache one result per eligible attempt. Looking around never rerolls it.
        if (armed==0) {
            if (Boolean.FALSE.equals(nextRoll)) return;
            if (!available()) { cancel(); return; }
            if (nextRoll==null) nextRoll=CommonClass.chanceOneIn(PlayerEvents.random(player), STUCK_DOOR.rule().oneIn());
            if (!nextRoll) { cancel(); return; }
        }
        var lower=aimedDoor();
        if (lower==null || !eligible(lower) || heldByOther(player,lower) != null
                || player.isSecondaryUseActive() && (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty())) {
            cancel();
            return;
        }
        if (covers(lower) && valid()) return;
        cancel();
        if (!usesBlockInput() && selectLeaves(lower))
            target=new DoorTarget(player,lower,second==null ? null : second.pos);
    }

    private boolean selectLeaves(BlockPos lower) {
        var leaf=new Leaf(lower,level.getBlockState(lower));
        var facing=leaf.state.getValue(DoorBlock.FACING);
        var hinge=leaf.state.getValue(DoorBlock.HINGE);
        var across=lower.relative(hinge==DoorHingeSide.LEFT ? facing.getClockWise() : facing.getCounterClockWise());
        if (!level.isLoaded(across)) return false;
        var neighbor=level.getBlockState(across);
        Leaf partner=null;
        if (neighbor.getBlock() instanceof DoorBlock && neighbor.getValue(DoorBlock.FACING)==facing
                && neighbor.getValue(DoorBlock.HINGE)!=hinge) {
            partner=new Leaf(across,neighbor);
            if (!options().doubleDoors() || !partner.valid(level)) return false;
        }

        first=leaf;
        second=partner;
        return true;
    }

    /** True only when a new natural request is needed for the prepared target. */
    boolean interact(int id,boolean attack) {
        if (target==null || locked) return false;
        int index=target.leaf(id);
        if (index<0) return false;
        if (attack) {
            cancel();
            digDelay=40;
            return false;
        }
        if (!valid() || !available() || !covers(aimedDoor()) || heldByOther(player,first.pos) != null) {
            cancel();
            return false;
        }
        if (index==1) {
            Leaf old=first;
            first=second;
            second=old;
        }
        if (armed == 0) return true;
        engage(run);
        return false;
    }

    @Override void tick() {
        if (run != null && !run.valid()) {
            run = null;
            armed = 0;
            cancel();
            return;
        }
        if (armed > 0 && --armed == 0) {
            run.expire("No eligible door use.");
            run = null;
            cancel();
        }
        if (digDelay>0) { digDelay--; return; }
        if (!locked) {
            // Bedrock taps identify their own block, independently of the camera or Java entity reach.
            if (directInput) {
                if (released != null && !released.closerToCenterThan(player.position(), 6))
                    released = releasedPartner = null;
                return;
            }
            // Even a forced 100% roll with no cooldown must allow the next click.
            if (released!=null) {
                var aim=aimedDoor();
                if (released.equals(aim) || releasedPartner!=null && releasedPartner.equals(aim)) return;
                released=releasedPartner=null;
            }
            prepare();
            return;
        }
        if (!valid()) { cancel(); return; }
        if (++age >= options().durationTicks()) {
            run.complete();
            run = null;
            released=first.pos;
            releasedPartner=second==null ? null : second.pos;
            cancel();
            return;
        }
        int knock = options().knockTicks().indexOf(age);
        if (knock >= 0) {
            PrivateSound.sound(player,first.pos.above(),SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR,
                    SoundSource.BLOCKS,options().volume(),knock % 2 == 1 ? options().alternatePitch() : options().pitch());
        }
    }
}
