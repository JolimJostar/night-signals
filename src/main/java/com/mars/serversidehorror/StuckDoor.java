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
        armed=600;
        return true;
    }

    boolean active() { return first!=null; }

    boolean holds(BlockPos lower) {
        return active() && (first.pos.equals(lower) || second!=null && second.pos.equals(lower));
    }

    void cancel() { first=second=null; }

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

    private boolean correct() {
        first.correct(player);
        if (second!=null) second.correct(player);
        return true;
    }

    boolean use(PlayerEvents session,BlockPos lower) {
        if (active()) {
            if (!valid()) { cancel(); return false; }
            return holds(lower) && correct();
        }
        boolean preview=armed>0;
        if (!preview && (!stuck_door_enable || !CommonClass.isGracePeriodUp(level)
                || !session.events.canStartDoor())) return false;
        var leaf=new Leaf(lower.immutable(),level.getBlockState(lower));
        if (!leaf.valid(level) || !player.isAlive() || player.isSpectator() || combat()
                || !lower.closerToCenterThan(player.position(),6)) return false;

        var facing=leaf.state.getValue(DoorBlock.FACING);
        var hinge=leaf.state.getValue(DoorBlock.HINGE);
        var across=lower.relative(hinge==DoorHingeSide.LEFT ? facing.getClockWise() : facing.getCounterClockWise());
        if (!level.isLoaded(across)) return false;
        var neighbor=level.getBlockState(across);
        Leaf partner=null;
        if (neighbor.getBlock() instanceof DoorBlock && neighbor.getValue(DoorBlock.FACING)==facing
                && neighbor.getValue(DoorBlock.HINGE)!=hinge) {
            partner=new Leaf(across,neighbor);
            if (!partner.valid(level)) return false;
        }

        if (!preview) {
            var world=level.getServer().overworld();
            var saved=world.getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
            long now=world.getLevelData().getGameTime();
            if (saved.doorReadyAt(player.getUUID())>now || !CommonClass.chanceOneIn(stuck_door_chance)) return false;
            saved.setDoorReadyAt(player.getUUID(),now+20L*Math.clamp(stuck_door_cooldown_seconds,0,86400));
            session.events.doorStarted();
        }
        first=leaf;
        second=partner;
        age=armed=0;
        return correct();
    }

    void tick() {
        if (armed>0) armed--;
        if (!active()) return;
        if (++age>=RELEASE || !valid()) { cancel(); return; }
        if (age==20 || age==27 || age==35) {
            PlayerEvents.sound(player,first.pos.above(),SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR,
                    SoundSource.BLOCKS,0.58f,age==27 ? 1.001f : 1.10f);
        }
    }
}
