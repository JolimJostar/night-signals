package com.mars.serversidehorror;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** A private, packet-only retreat. Never add the fake player to the world. */
final class WatcherEscape {
    private final double speed; // blocks per tick on level ground
    private static final int INTERPOLATION_TICKS = 3, HIDDEN_TICKS = 5;
    private final WatcherPath path;
    private final WatcherDoors doors;
    private BlockPos doorway;
    private final ServerPlayer owner, fake;
    private final ServerLevel level;
    private final VecDeltaCodec codec = new VecDeltaCodec();
    private final ArrayDeque<BlockPos> route = new ArrayDeque<>();
    private int hiddenTicks, awayTicks, cooldown, runningTicks;
    private boolean hasCover;

    WatcherEscape(ServerPlayer owner,ServerPlayer fake,WatcherOptions options) {
        this(owner, fake, options, true);
    }

    WatcherEscape(ServerPlayer owner,ServerPlayer fake,WatcherOptions options,boolean allowDoors) {
        speed = options.escapeSpeed() / 20;
        this.owner=owner;
        this.fake=fake;
        level=owner.level();
        path=new WatcherPath(owner,options,allowDoors);
        doors=WatcherDoors.KEY.of(owner);
        codec.setBase(fake.position());
    }

    // Only drops use airborne movement. Uphill steps stay grounded.
    private double fallSpeed;
    private Vec3 takeoff;
    private int dropTick;

    private void sprint(boolean value) {
        if (fake.isSprinting()==value) return;
        fake.setSprinting(value);
        var data=fake.getEntityData().packDirty();
        if (data!=null) owner.connection.send(new ClientboundSetEntityDataPacket(fake.getId(),data));
    }

    // Spend the rest of this tick on the next level segment. Stopping at
    // each block center would reduce an eight-block sprint to 6.67 blocks/s.
    private Vec3 continueRun(Vec3 end,double left) {
        if (left<1e-7 || route.isEmpty()) return end;
        var target=route.getFirst();
        Vec3 leg=Vec3.atBottomCenterOf(target).subtract(end);
        // Leave doors, steps and drops to their own movement checks.
        if (leg.y!=0 || leg.lengthSqr()>2 || !path.walkable(target)) return end;
        var next=end.add(leg.normalize().scale(left));
        var box=fake.getBoundingBox().move(next.subtract(fake.position()));
        return level.noCollision(fake,box) ? next : end;
    }

    private void advance() {
        var target=route.getFirst();
        var start=fake.position();
        if (takeoff==null && target.getY()>=start.y && !path.walkable(target)) { blocked(); return; }
        var end=Vec3.atBottomCenterOf(target);
        Vec3 delta=end.subtract(start);
        // Only a door crossing spans two horizontal blocks in a single step.
        if (doorway==null && takeoff==null && (Math.abs(delta.x)>1.5 || Math.abs(delta.z)>1.5))
            doorway=BlockPos.containing(start.lerp(end,0.5));
        if (doorway!=null && !doors.cross(doorway,
                target.getX()==doorway.getX() ? Direction.Axis.Z : Direction.Axis.X, path.options)) {
            blocked();
            return;
        }
        Vec3 next;
        if (takeoff==null && delta.y<0) takeoff=start;
        if (takeoff!=null) {
            double progress=Math.min(1,++dropTick*speed);
            var point=takeoff.lerp(end,progress);
            next=new Vec3(point.x,start.y,point.z);
        } else {
            next=WatcherPath.stride(fake,end,speed);
            if (next.y>start.y && !doors.fits(fake,fake.getBoundingBox().move(0,next.y-start.y,0),doorway)) {
                blocked();
                return;
            }
        }
        var box=fake.getBoundingBox().move(next.subtract(start));
        if (!doors.fits(fake,box,doorway)) {
            blocked();
            return;
        }
        // The planned depth is where the viewer loses sight. Gravity
        // continues past it until the terrain stops us or we disappear.
        boolean reached=next.equals(end);
        if (takeoff!=null && next.x==end.x && next.z==end.z) {
            fallSpeed=(fallSpeed+0.08)*0.98;
            var fall=Entity.collideBoundingBox(fake,new Vec3(0,-fallSpeed,0),
                    fake.getBoundingBox().move(next.subtract(start)),level,java.util.List.of());
            reached=fall.y>-fallSpeed;
            next=next.add(fall);
        }
        if (reached) {
            doorway=null;
            route.removeFirst();
            if (!next.equals(end)) route.clear();
            else if (takeoff==null) {
                next=continueRun(end,speed-delta.horizontalDistance());
                delta=next.subtract(start);
            }
            dropTick=0;
            fallSpeed=0;
            takeoff=null;
        }
        float yaw=delta.horizontalDistanceSqr()>1e-8 ?
                (float)Math.toDegrees(Math.atan2(-delta.x,delta.z)) : fake.getYRot();
        byte packed=Mth.packDegrees(yaw);
        boolean rotate=packed!=Mth.packDegrees(fake.getYHeadRot());
        sprint(true);
        var movement=codec.tryEncode(next);
        fake.setPos(next);
        fake.setYRot(yaw);
        fake.setYHeadRot(yaw);
        fake.setXRot(0);
        owner.connection.send(new ClientboundMoveEntityPacket.PosRot(fake.getId(),movement,packed,(byte)0,takeoff==null));
        if (rotate) owner.connection.send(new ClientboundRotateHeadPacket(fake,packed));
        codec.setBase(next);
        runningTicks++;
    }

    private void blocked() {
        doorway=null;
        route.clear();
        takeoff=null;
        dropTick=0;
        fallSpeed=0;
        cooldown=5;
        hasCover=false;
        sprint(false);
    }

    boolean tick() {
        var feet=fake.position();
        if (feet.y<level.getMinY()-64) return true;
        if (doorway==null && path.loadedTo(fake.blockPosition()) && path.concealed(feet)) {
            // Let client interpolation catch up without suspending a fall.
            if (++hiddenTicks>=(takeoff==null ? INTERPOLATION_TICKS : HIDDEN_TICKS)) return true;
            if (takeoff==null) return false;
        } else hiddenTicks=0;
        // No physical cover: never blink out in front of the viewer.
        if (!hasCover && (runningTicks>=12 || route.isEmpty() && cooldown>0)
                && owner.getLookAngle().dot(feet.subtract(owner.position()))<0) {
            if (++awayTicks>=HIDDEN_TICKS) return true;
        } else awayTicks=0;
        if (cooldown>0) cooldown--;
        if (route.isEmpty() && cooldown==0) {
            var here=fake.blockPosition();
            var center=Vec3.atBottomCenterOf(here);
            // A peek can stop partway across the last hidden cell. One
            // short step back to its center may already be enough.
            if (!feet.equals(center) && path.walkable(here) && path.loadedTo(here) && path.concealed(center)) {
                route.add(here);
                hasCover=true;
            } else hasCover=path.plan(here,route);
            cooldown=route.isEmpty() ? 20 : 4;
        }
        if (!route.isEmpty()) advance();
        else sprint(false);
        return false;
    }
}
