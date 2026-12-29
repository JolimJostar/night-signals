package com.mars.serversidehorror;

import java.util.HashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** One viewer's temporary door states, shared by that viewer's watchers. */
final class WatcherDoors {
    private final ServerPlayer owner;
    private final ServerLevel level;
    private final HashMap<BlockPos,Opening> openings=new HashMap<>();

    private static final class Opening {
        final BlockState original;
        int ticks;
        Opening(BlockState original) { this.original=original; }
    }

    WatcherDoors(ServerPlayer owner) {
        this.owner=owner;
        level=owner.level();
    }

    static boolean usable(ServerLevel level,BlockPos pos,Direction.Axis travel) {
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var state=level.getBlockState(pos);
        return state.getBlock() instanceof DoorBlock door
                && state.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER
                && state.getValue(DoorBlock.FACING).getAxis()==travel
                && (door.isOpen(state) || door.type().canOpenByHand())
                && level.getBlockState(pos.above())==state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER);
    }

    private void show(BlockPos pos,BlockState lower) {
        owner.connection.send(new ClientboundBlockUpdatePacket(pos,lower));
        owner.connection.send(new ClientboundBlockUpdatePacket(pos.above(),lower.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER)));
        var type=((DoorBlock)lower.getBlock()).type();
        PlayerEvents.sound(owner,pos,lower.getValue(DoorBlock.OPEN) ? type.doorOpen() : type.doorClose(),
                SoundSource.BLOCKS,1f,1f);
    }

    // Refresh while any watcher is crossing. Allow the viewer's movement
    // interpolation to finish before swinging the door shut behind it.
    boolean cross(BlockPos pos,Direction.Axis travel) {
        if (!usable(level,pos,travel)) return false;
        var state=level.getBlockState(pos);
        if (state.getValue(DoorBlock.OPEN)) return true;
        var opening=openings.get(pos);
        if (opening==null || opening.original!=state) {
            opening=new Opening(state);
            openings.put(pos,opening);
            show(pos,state.setValue(DoorBlock.OPEN,true));
        }
        opening.ticks=4;
        return true;
    }

    private void restore(BlockPos pos,Opening opening,boolean sound) {
        if (owner.level()!=level || !level.isLoaded(pos)) return;
        // A real player or redstone may have changed either half during flight.
        if (sound && level.getBlockState(pos)==opening.original &&
                level.getBlockState(pos.above())==opening.original.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER)) {
            show(pos,opening.original);
        } else {
            owner.connection.send(new ClientboundBlockUpdatePacket(level,pos));
            owner.connection.send(new ClientboundBlockUpdatePacket(level,pos.above()));
        }
    }

    void tick() {
        openings.entrySet().removeIf(entry -> {
            if (--entry.getValue().ticks>0) return false;
            restore(entry.getKey(),entry.getValue(),true);
            return true;
        });
    }

    void clear() {
        openings.forEach((pos,opening)->restore(pos,opening,false));
        openings.clear();
    }

    // Substitute only this doorway's open shapes, preserving the hinge,
    // frame, neighboring blocks, entities and world border.
    boolean fits(ServerPlayer fake,AABB box,BlockPos pos) {
        if (pos==null || !openings.containsKey(pos)) return level.noCollision(fake,box);
        var context=new EntityCollisionContext(fake,false,false) {
            @Override public VoxelShape getCollisionShape(BlockState state,CollisionGetter world,BlockPos at) {
                if ((pos.equals(at) || pos.above().equals(at)) && state.getBlock() instanceof DoorBlock)
                    state=state.setValue(DoorBlock.OPEN,true);
                return super.getCollisionShape(state,world,at);
            }
        };
        return !level.getBlockCollisionsFromContext(context,box).iterator().hasNext()
                && level.noEntityCollision(fake,box) && level.noBorderCollision(fake,box);
    }
}
