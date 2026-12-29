package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.CombatAccessor;
import java.util.Set;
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

import static com.mars.serversidehorror.ServersideHorrorConfig.*;

/** Reject one viewer's door uses for 42 ticks, leaving the actual blocks alone. */
final class StuckDoor {
    // Both halves of these vanilla 26.3 textures are opaque.
    private static final Set<Block> SOLID = Set.of(Blocks.SPRUCE_DOOR,Blocks.DARK_OAK_DOOR,
            Blocks.BIRCH_DOOR,Blocks.MANGROVE_DOOR,Blocks.PALE_OAK_DOOR,Blocks.CRIMSON_DOOR,Blocks.WARPED_DOOR);
    private static final int RELEASE = 42;
    private final ServerPlayer player;
    private final ServerLevel level;
    private int armed, age;
    private Leaf first, second;
    private DoorTarget target;
    private boolean locked;
    private int digDelay;
    private BlockPos released, releasedPartner;
    private Boolean nextRoll;

    StuckDoor(ServerPlayer player) {
        this.player=player;
        level=player.level();
    }

    private record Leaf(BlockPos pos,BlockState state) {
        boolean valid(ServerLevel level) {
            if (!level.isLoaded(pos) || !SOLID.contains(state.getBlock()) || state.getValue(DoorBlock.OPEN)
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

    boolean arm() {
        if (active()) return false;
        digDelay=0;
        released=releasedPartner=null;
        armed=600;
        return true;
    }

    boolean active() { return locked; }

    boolean holds(BlockPos lower) {
        return locked && covers(lower);
    }

    private boolean covers(BlockPos lower) {
        return first!=null && (first.pos.equals(lower) || second!=null && second.pos.equals(lower));
    }

    void cancel() {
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

    private boolean available(PlayerEvents session) {
        if (armed>0) return true;
        if (!stuck_door_enable || stuck_door_chance<=0 || !CommonClass.isGracePeriodUp(level)
                || !session.events.canStartDoor()) return false;
        var world=level.getServer().overworld();
        var saved=world.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        return saved.doorReadyAt(player.getUUID())<=world.getLevelData().getGameTime();
    }

    // A block packet means vanilla already predicted an opening. Never start a
    // scare on that path. Keep a server guard for stray packets during a lock.
    boolean use(PlayerEvents session,BlockPos lower) {
        if (locked) {
            if (!valid()) { cancel(); return false; }
            if (!covers(lower)) return false;
            first.correct(player);
            if (second!=null) second.correct(player);
            return true;
        }
        released=releasedPartner=null;
        if (eligible(lower) && available(session)) {
            nextRoll=null;
            cancel();
        }
        return false;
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
        if (!SOLID.contains(state.getBlock())) return null;
        return state.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER ? pos : pos.below();
    }

    private void prepare(PlayerEvents session) {
        // Cache one result per eligible attempt. Looking around never rerolls it.
        if (armed==0) {
            if (Boolean.FALSE.equals(nextRoll)) return;
            if (!available(session)) { cancel(); return; }
            if (nextRoll==null) nextRoll=CommonClass.chanceOneIn(stuck_door_chance);
            if (!nextRoll) { cancel(); return; }
        }
        var lower=aimedDoor();
        if (lower==null || !eligible(lower) || PlayerEvents.heldByOther(player,lower)
                || player.isSecondaryUseActive() && (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty())) {
            cancel();
            return;
        }
        if (covers(lower) && valid()) return;
        cancel();
        var leaf=new Leaf(lower,level.getBlockState(lower));
        var facing=leaf.state.getValue(DoorBlock.FACING);
        var hinge=leaf.state.getValue(DoorBlock.HINGE);
        var across=lower.relative(hinge==DoorHingeSide.LEFT ? facing.getClockWise() : facing.getCounterClockWise());
        if (!level.isLoaded(across)) return;
        var neighbor=level.getBlockState(across);
        Leaf partner=null;
        if (neighbor.getBlock() instanceof DoorBlock && neighbor.getValue(DoorBlock.FACING)==facing
                && neighbor.getValue(DoorBlock.HINGE)!=hinge) {
            partner=new Leaf(across,neighbor);
            if (!partner.valid(level)) return;
        }

        first=leaf;
        second=partner;
        target=new DoorTarget(player,lower,partner==null ? null : partner.pos);
    }

    void interact(PlayerEvents session,int id,boolean attack) {
        if (target==null || locked) return;
        int index=target.leaf(id);
        if (index<0) return;
        if (attack) {
            cancel();
            digDelay=40;
            return;
        }
        if (!valid() || !available(session) || !covers(aimedDoor()) || PlayerEvents.heldByOther(player,first.pos)) {
            cancel();
            return;
        }
        if (index==1) {
            Leaf old=first;
            first=second;
            second=old;
        }
        if (armed==0) {
            var world=level.getServer().overworld();
            var saved=world.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
            long now=world.getLevelData().getGameTime();
            saved.setDoorReadyAt(player.getUUID(),now+20L*Math.clamp(stuck_door_cooldown_seconds,0,86400));
            session.events.doorStarted();
        }
        locked=true;
        nextRoll=null;
        age=armed=0;
    }

    void tick(PlayerEvents session) {
        if (armed>0 && --armed==0) cancel();
        if (digDelay>0) { digDelay--; return; }
        if (!locked) {
            // Even a forced 100% roll with no cooldown must allow the next click.
            if (released!=null) {
                var aim=aimedDoor();
                if (released.equals(aim) || releasedPartner!=null && releasedPartner.equals(aim)) return;
                released=releasedPartner=null;
            }
            prepare(session);
            return;
        }
        if (!valid()) { cancel(); return; }
        if (++age>=RELEASE) {
            released=first.pos;
            releasedPartner=second==null ? null : second.pos;
            cancel();
            return;
        }
        if (age==20 || age==27 || age==35) {
            PlayerEvents.sound(player,first.pos.above(),SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR,
                    SoundSource.BLOCKS,0.58f,age==27 ? 1.001f : 1.10f);
        }
    }
}
