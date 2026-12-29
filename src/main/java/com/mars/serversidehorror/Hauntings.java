package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;

/** Real doors, but only the listener sees and hears a chest move. */
public final class Hauntings {
    static final int DOOR_RANGE = 24;
    final WindowBreak window;
    private final ServerPlayer owner;
    private final ServerLevel level;
    private final PlayerEvents session;
    private BlockPos door;
    private BlockState closed;
    private int delay;
    private boolean previewDoor;
    private Chest chest;
    private int waiting, openTicks;

    Hauntings(ServerPlayer owner, PlayerEvents session) {
        this.owner=owner;
        window=new WindowBreak(owner);
        this.level=owner.level();
        this.session=session;
    }

    private static boolean eligible(BlockState state) {
        return state.getBlock() instanceof DoorBlock block && block.type().canOpenByHand()
                && state.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER
                && !state.getValue(DoorBlock.OPEN) && !state.getValue(DoorBlock.POWERED);
    }

    private static boolean intact(BlockGetter world, BlockPos pos, BlockState lower) {
        return world.getBlockState(pos)==lower &&
                world.getBlockState(pos.above())==lower.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER);
    }

    // ChunkMap saves immediately after setLoaded(false), before ServerLevel.unload.
    // Work exclusively on the outgoing chunk. No level lookup or neighbor loads.
    public static void unloading(LevelChunk chunk) {
        if (!haunted_doors_enable || !(chunk.getLevel() instanceof ServerLevel world)
                || !isGracePeriodUp(world) || !chanceOneIn(door_unload_chance)) return;
        class Pick {
            BlockPos pos;
            BlockState state;
            int count;
            void consider(BlockPos at, BlockState lower) {
                if (intact(chunk,at,lower) && random.nextInt(++count)==0) {
                    pos=at.immutable();
                    state=lower;
                }
            }
        }
        var pick=new Pick();
        chunk.findBlocks(Hauntings::eligible,pick::consider);
        if (pick.pos==null) return;
        var open=pick.state.setValue(DoorBlock.OPEN,true);
        chunk.setBlockState(pick.pos,open,Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        chunk.setBlockState(pick.pos.above(),open.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER),
                Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
    }

    private boolean ready() {
        return !owner.isSpectator() && !owner.isSleeping() && owner.isAlive()
                && session.events.canStartDoor() && isGracePeriodUp(level);
    }

    void changed(BlockPos pos) {
        if (door!=null && (door.equals(pos) || door.above().equals(pos))) door=null;
    }

    boolean remember(BlockPos at, boolean manual) {
        if (!level.isLoaded(at)) return false;
        var state=level.getBlockState(at);
        if (!(state.getBlock() instanceof DoorBlock)) return false;
        var pos=state.getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER ? at.below() : at.immutable();
        var lower=level.getBlockState(pos);
        if (!eligible(lower) || !intact(level,pos,lower) || !withinDoorRange(pos)) return false;
        door=null;
        if (!manual && (!haunted_doors_enable || !ready() || !chanceOneIn(door_reopen_chance))) return false;
        door=pos;
        closed=lower;
        delay=manual ? 40 : 240+random.nextInt(561);
        previewDoor=manual;
        return true;
    }

    private boolean withinDoorRange(BlockPos pos) {
        return owner.position().distanceToSqr(Vec3.atBottomCenterOf(pos))<=DOOR_RANGE*DOOR_RANGE;
    }

    private boolean near(BlockPos pos, double range) {
        return owner.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos))<=range*range;
    }

    private void tickDoor() {
        if (!withinDoorRange(door) || !level.isLoaded(door) || !intact(level,door,closed)
                || (!previewDoor && (!haunted_doors_enable || !ready()))) {
            door=null;
            return;
        }
        if (--delay>0) return;
        var pos=door;
        door=null;
        var block=(DoorBlock)closed.getBlock();
        block.setOpen(null,level,closed,pos,true);
        if (level.getBlockState(pos)!=closed.setValue(DoorBlock.OPEN,true)) return;
        // Vanilla broadcasts at volume 1 to listeners strictly inside the sound radius.
        // Give the original listener a single audible opening beyond that cutoff.
        var sound=block.type().doorOpen();
        float range=sound.getRange(1f);
        if (owner.position().distanceToSqr(Vec3.atCenterOf(pos))>=range*range)
            PlayerEvents.sound(owner,pos,sound,SoundSource.BLOCKS,2f,1f);
        if (!previewDoor) session.events.doorStarted();
    }

    private record Chest(BlockPos first, BlockPos second, BlockState state) {}

    private boolean idle(BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.CHEST)
                && level.getBlockEntity(pos) instanceof ChestBlockEntity
                && ChestBlockEntity.getOpenCount(level,pos)==0 && !ChestBlock.isChestBlockedAt(level,pos);
    }

    // Keep the whole lid behind the viewer, including both halves of a double chest.
    private boolean behind(BlockPos pos) {
        var look=owner.getLookAngle();
        var delta=Vec3.atCenterOf(pos).subtract(owner.getEyePosition());
        return near(pos,6) && delta.dot(look)<-1.0 && delta.x*look.x+delta.z*look.z < -0.8;
    }

    private boolean valid(Chest c, boolean hidden) {
        if (!idle(c.first) || level.getBlockState(c.first)!=c.state ||
                (hidden ? !behind(c.first) : !near(c.first,6))) return false;
        if (c.second==null) return true;
        return idle(c.second) && (!hidden || behind(c.second))
                && level.getBlockState(c.second)==c.state.setValue(ChestBlock.TYPE,
                    c.state.getValue(ChestBlock.TYPE)==ChestType.LEFT ? ChestType.RIGHT : ChestType.LEFT);
    }

    boolean startChest(boolean manual) {
        if (chest!=null || (!manual && (!haunted_chests_enable || !ready()))) return false;
        var center=BlockPos.containing(owner.getEyePosition());
        for (var at:BlockPos.betweenClosed(center.offset(-6,-6,-6),center.offset(6,6,6))) {
            if (!behind(at) || !level.isLoaded(at)) continue;
            var state=level.getBlockState(at);
            if (!state.is(Blocks.CHEST)) continue;
            var second=state.getValue(ChestBlock.TYPE)==ChestType.SINGLE ? null
                    : ChestBlock.getConnectedBlockPos(at,state).immutable();
            var candidate=new Chest(at.immutable(),second,state);
            if (!valid(candidate,true)) continue;
            chest=candidate;
            waiting=manual ? 0 : 100;
            if (manual) openChest();
            return true;
        }
        return false;
    }

    private void lid(BlockPos pos, int count) {
        owner.connection.send(new ClientboundBlockEventPacket(pos,Blocks.CHEST,ChestBlock.EVENT_SET_OPEN_COUNT,count));
    }

    private void openChest() {
        openTicks=30;
        lid(chest.first,1);
        if (chest.second!=null) lid(chest.second,1);
        PlayerEvents.sound(owner,chest.first,((ChestBlock)Blocks.CHEST).getOpenChestSound(),SoundSource.BLOCKS,.5f,1f);
    }

    private void restore(BlockPos pos) {
        if (level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.CHEST))
            lid(pos,ChestBlockEntity.getOpenCount(level,pos));
    }

    void clear() {
        window.clear();
        door=null;
        clearChest();
    }

    private void clearChest() {
        if (openTicks>0 && owner.level()==level) {
            restore(chest.first);
            if (chest.second!=null) restore(chest.second);
        }
        openTicks=waiting=0;
        chest=null;
    }

    boolean active() { return openTicks>0 || window.active(); }

    void tick() {
        window.tick();
        if (door!=null) tickDoor();
        if (chest==null) return;
        if (waiting>0) {
            if (!haunted_chests_enable || !ready() || !valid(chest,false)) { chest=null; return; }
            if (--waiting>0) return;
            if (!valid(chest,true)) { chest=null; return; }
            openChest();
            session.events.doorStarted();
        } else if (!valid(chest,false)) {
            clearChest();
        } else if (openTicks==1) {
            PlayerEvents.sound(owner,chest.first,((ChestBlock)Blocks.CHEST).getCloseChestSound(),SoundSource.BLOCKS,.5f,1f);
            clearChest();
        } else openTicks--;
    }
}
