package com.mars.serversidehorror;

import java.util.HashMap;
import java.util.List;
import net.minecraft.world.phys.Vec3;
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
final class WatcherDoors extends SessionPart {
    static final SessionKey<WatcherDoors> KEY = new SessionKey<>(WatcherDoors::new);
    private final ServerPlayer owner;
    private final ServerLevel level;
    private final HashMap<BlockPos,Opening> openings=new HashMap<>();

    private static final class Opening {
        final BlockState original;
        final float volume;
        int ticks;
        Opening(BlockState original, float volume) { this.original = original; this.volume = volume; }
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

    // Begin behind the jamb, never directly behind a potentially glazed
    // door. Approach from the far side and cross the threshold in one leg.
    static WatcherReveal.Plan entrance(ServerPlayer owner,WatcherPath path,BlockPos door,int radius) {
        var level=owner.level();
        var state=level.getBlockState(door);
        if (!(state.getBlock() instanceof DoorBlock) || state.getValue(DoorBlock.OPEN)) return null;
        var facing=state.getValue(DoorBlock.FACING);
        if (!usable(level,door,facing.getAxis()) || !level.getBlockState(door.below()).isFaceSturdy(level,door.below(),Direction.UP))
            return null;
        var origin=owner.position();
        var axis=Vec3.atBottomCenterOf(door.relative(facing)).subtract(Vec3.atBottomCenterOf(door));
        if (origin.subtract(Vec3.atBottomCenterOf(door)).dot(axis)<0) facing=facing.getOpposite();
        var stand=door.relative(facing);
        var back=door.relative(facing.getOpposite());
        var frontPoint=Vec3.atBottomCenterOf(stand);
        var backPoint=Vec3.atBottomCenterOf(back);
        if (!path.walkable(stand) || !path.walkable(back) || !path.loadedTo(back) || !path.loadedTo(stand)
                || Math.abs(stand.getY()-owner.blockPosition().getY())>path.options.verticalRange()
                || frontPoint.subtract(origin).horizontalDistance()<path.options.minDistance()
                || frontPoint.distanceTo(origin)>radius || backPoint.distanceTo(origin)>64
                || WatcherReveal.tooClose(path.options, origin,backPoint,frontPoint) || !path.eyesVisible(frontPoint))
            return null;
        for (var side:List.of(facing.getClockWise(),facing.getCounterClockWise())) {
            var start=back.relative(side);
            var point=Vec3.atBottomCenterOf(start);
            if (!path.walkable(start) || !path.loadedTo(start) || point.distanceTo(origin)>Math.min(64,radius+4)
                    || WatcherReveal.tooClose(path.options, origin,point,backPoint) || !path.concealed(point)) continue;
            if (Double.isFinite(path.cover(stand).cost()))
                return new WatcherReveal.Plan(List.of(start,back,stand),stand,WatcherReveal.Kind.DOOR);
        }
        return null;
    }

    private void show(BlockPos pos, BlockState lower, float volume) {
        owner.connection.send(new ClientboundBlockUpdatePacket(pos,lower));
        owner.connection.send(new ClientboundBlockUpdatePacket(pos.above(),lower.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER)));
        var type=((DoorBlock)lower.getBlock()).type();
        PrivateSound.sound(owner,pos,lower.getValue(DoorBlock.OPEN) ? type.doorOpen() : type.doorClose(),
                SoundSource.BLOCKS, volume, 1f);
    }

    // Refresh while any watcher is crossing. Allow the viewer's movement
    // interpolation to finish before swinging the door shut behind it.
    boolean cross(BlockPos pos, Direction.Axis travel, WatcherOptions options) {
        if (!options.useDoors() || !usable(level,pos,travel)) return false;
        var state=level.getBlockState(pos);
        if (state.getValue(DoorBlock.OPEN)) return true;
        var opening=openings.get(pos);
        if (opening==null || opening.original!=state) {
            opening = new Opening(state, options.doorVolume());
            openings.put(pos,opening);
            show(pos, state.setValue(DoorBlock.OPEN, true), opening.volume);
        }
        opening.ticks = Math.max(opening.ticks, options.doorHoldTicks());
        return true;
    }

    private void restore(BlockPos pos,Opening opening,boolean sound) {
        if (owner.level()!=level || !level.isLoaded(pos)) return;
        // A real player or redstone may have changed either half during flight.
        if (sound && level.getBlockState(pos)==opening.original &&
                level.getBlockState(pos.above())==opening.original.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER)) {
            show(pos, opening.original, opening.volume);
        } else {
            owner.connection.send(new ClientboundBlockUpdatePacket(level,pos));
            owner.connection.send(new ClientboundBlockUpdatePacket(level,pos.above()));
        }
    }

    @Override void tick() {
        openings.entrySet().removeIf(entry -> {
            if (--entry.getValue().ticks>0) return false;
            restore(entry.getKey(),entry.getValue(),true);
            return true;
        });
    }

    @Override void stop(boolean connected) {
        if (connected) openings.forEach((pos,opening)->restore(pos,opening,false));
        openings.clear();
    }

    // Substitute only this doorway's open shapes, preserving the hinge,
    // frame, neighboring blocks, entities and world border.
    boolean fits(ServerPlayer fake,AABB box,BlockPos pos) {
        if (pos==null || !openings.containsKey(pos)) return level.noCollision(fake,box);
        var context=new EntityCollisionContext(fake.isDescending(), false, fake.getY(),
                fake.getMainHandItem(), false, fake) {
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
