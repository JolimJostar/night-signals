package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import net.minecraft.core.Direction;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Per-viewer walk from a concealed starting position. */
final class WatcherReveal {
    enum Kind {
        STEP(2.5), PASS(3.4), PEEK(1.65), DOOR(2.25);
        final double speed;
        Kind(double blocksPerSecond) { speed=blocksPerSecond/20; }
        String command() { return name().toLowerCase(java.util.Locale.ROOT); }
    }
    enum Result { WALKING, STAND, FLEE }
    record Plan(List<BlockPos> route,BlockPos stand,Kind kind) {
        BlockPos start() { return route.getFirst(); }
        BlockPos end() { return route.getLast(); }
    }
    private static final int MAX_LEG=4;

    static Kind roll(Tuning.Weights weights, net.minecraft.util.RandomSource random) {
        int index = weights.roll(random::nextInt);
        return index < 0 ? null : Kind.values()[index];
    }

    static boolean enabled(Kind kind, WatcherOptions options) {
        if (kind == null) return options.reveals().sum() > 0 || options.doorEntrance();
        if (kind == Kind.DOOR) return options.doorEntrance();
        return options.reveals().values().get(kind.ordinal()) > 0;
    }

    // Enforce the minimum along the whole entrance, even between waypoints.
    static boolean tooClose(WatcherOptions options, Vec3 owner,Vec3 from,Vec3 to) {
        var leg=to.subtract(from);
        double t=Mth.clamp(owner.subtract(from).dot(leg)/leg.lengthSqr(),0.0,1.0);
        return from.lerp(to,t).distanceToSqr(owner)<options.minDistance()*options.minDistance();
    }

    // Expand from the visible point. Every edge has to be walkable in reverse
    // too, since the watcher actually enters from the other end.
    private record Lane(List<BlockPos> steps,int dx,int dz,int turns,double length) {
        BlockPos end() { return steps.getLast(); }
    }

    static Plan plan(ServerPlayer owner,WatcherPath path,BlockPos stand,int max,Kind kind) {
        if (kind==Kind.DOOR) return null; // Doorways have a dedicated two-block threshold.
        var center=Vec3.atBottomCenterOf(stand);
        var queue=new ArrayDeque<Lane>();
        queue.add(new Lane(List.of(stand),0,0,0,0));
        var visited=new HashSet<BlockPos>();
        visited.add(stand);
        var hidden=new ArrayList<Lane>();
        while (!queue.isEmpty()) {
            var lane=queue.removeFirst();
            var last=lane.end();
            if (lane.length+1>MAX_LEG) continue;
            for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
                if (dx==0 && dz==0) continue;
                int turns=lane.turns+(lane.length>0 && (dx!=lane.dx || dz!=lane.dz) ? 1 : 0);
                double length=lane.length+Math.hypot(dx,dz);
                if (turns>2 || length>MAX_LEG || lane.dx*dx+lane.dz*dz<0) continue;
                var next=path.neighbor(last,dx,dz);
                if (next==null || visited.contains(next) || !last.equals(path.neighbor(next,-dx,-dz))
                        || Math.abs(next.getY()-owner.blockPosition().getY())>path.options.verticalRange()
                        || !path.loadedTo(next)) continue;
                var point=Vec3.atBottomCenterOf(next);
                if (point.distanceToSqr(center)>MAX_LEG*MAX_LEG
                        || point.distanceTo(owner.position())>Math.min(64,max+MAX_LEG)
                        || tooClose(path.options,owner.position(),Vec3.atBottomCenterOf(last),point)) continue;
                visited.add(next);
                var steps=new ArrayList<>(lane.steps);
                steps.add(next);
                var extension=new Lane(steps,dx,dz,turns,length);
                if (path.concealed(point)) {
                    if (hidden.isEmpty() && !Double.isFinite(path.cover(stand).cost())) return null;
                    hidden.add(extension);
                } else queue.addLast(extension);
            }
        }
        if (hidden.isEmpty()) return null;
        hidden.sort(Comparator.comparingDouble(lane -> lane.length+lane.turns*0.4));
        if (kind==Kind.PASS) {
            var pass=crossing(owner,stand,hidden);
            if (pass!=null) return pass;
        } else if (kind==Kind.PEEK) {
            for (var lane:hidden) {
                var route=lane.steps.reversed();
                if (canPeek(path,route)) return new Plan(List.copyOf(route),stand,kind);
            }
        }
        return new Plan(List.copyOf(hidden.getFirst().steps.reversed()),stand,Kind.STEP);
    }

    // Passes prefer an unbroken line. Allow at most one shallow change
    // of heading, even when the two halves separately look walkable.
    private static Plan crossing(ServerPlayer owner,BlockPos stand,List<Lane> hidden) {
        var center=Vec3.atBottomCenterOf(stand);
        var axis=center.subtract(owner.position());
        var lateral=new Vec3(axis.z,0,-axis.x).normalize();
        Plan best=null;
        double bestCost=Double.POSITIVE_INFINITY;
        for (int i=0;i<hidden.size();i++) for(int j=i+1;j<hidden.size();j++) {
            var a=hidden.get(i);
            var b=hidden.get(j);
            double left=lateral.dot(Vec3.atBottomCenterOf(a.end()).subtract(center));
            double right=lateral.dot(Vec3.atBottomCenterOf(b.end()).subtract(center));
            if (left*right>=0 || Math.abs(left-right)<2.5 || a.turns+b.turns>1) continue;
            var route=new ArrayList<>(a.steps.reversed());
            route.addAll(b.steps.subList(1,b.steps.size()));
            int bends=0;
            for(int k=2;k<route.size();k++) {
                var prev=route.get(k-1).subtract(route.get(k-2));
                var next=route.get(k).subtract(route.get(k-1));
                if (prev.getX()*next.getX()+prev.getZ()*next.getZ()<=0) { bends=2; break; }
                if (prev.getX()!=next.getX() || prev.getZ()!=next.getZ()) bends++;
            }
            double cost=bends*10+a.length+b.length;
            if (bends<=1 && cost<bestCost) {
                bestCost=cost;
                best=new Plan(List.copyOf(route),stand,Kind.PASS);
            }
        }
        return best;
    }

    private static boolean canPeek(WatcherPath path,List<BlockPos> route) {
        for (int i=1;i<route.size();i++) {
            var from=Vec3.atBottomCenterOf(route.get(i-1));
            var to=Vec3.atBottomCenterOf(route.get(i));
            for (int sample=1;sample<=16;sample++) {
                var p=from.lerp(to,sample/16.0);
                if (from.y!=to.y) {
                    double y=sample/16.0>(to.y>from.y ? 0.2 : 0.8) ? to.y : from.y;
                    p=new Vec3(p.x,y,p.z);
                }
                if (path.eyesVisible(p)) return path.partial(p);
            }
        }
        return false;
    }

    private final Plan plan;
    private final WatcherPath path;
    private final WatcherDoors doors;
    private final VecDeltaCodec codec=new VecDeltaCodec();
    private final Vec3 initialLook;
    private int waypoint=1,age;
    double passingSpeed;
    private boolean crossingDoor,urgent;

    Vec3 gazePoint(ServerPlayer fake) {
        // Point to the visible corner until the eyes actually emerge from cover.
        return path.eyesVisible(fake.position()) ? fake.getEyePosition()
                : Vec3.atBottomCenterOf(plan.stand()).add(0, 1.62, 0);
    }

    boolean finishDoorway() {
        if (!crossingDoor) return false;
        urgent=true;
        return true;
    }

    WatcherReveal(ServerPlayer owner,Plan plan,WatcherOptions options) {
        this.plan=plan;
        initialLook=owner.getLookAngle();
        path=new WatcherPath(owner,options);
        doors=WatcherDoors.KEY.of(owner);
        codec.setBase(Vec3.atBottomCenterOf(plan.start()));
    }

    Result tick(ServerPlayer owner,ServerPlayer fake) {
        var feet=fake.position();
        if (!path.loadedTo(plan.stand) || !path.loadedTo(plan.end())
                || plan.kind==Kind.PASS && !path.concealed(Vec3.atBottomCenterOf(plan.end())))
            return Result.FLEE;
        var previous=plan.route.get(waypoint-1);
        var target=plan.route.get(waypoint);
        int dx=target.getX()-previous.getX(), dz=target.getZ()-previous.getZ();
        boolean threshold=plan.kind==Kind.DOOR && waypoint==plan.route.size()-1;
        if (!path.walkable(previous)) return Result.FLEE;
        BlockPos door=null;
        if (threshold) {
            door=previous.offset(dx/2,0,dz/2);
            if (!path.walkable(target) || !owner.level().getBlockState(door.below())
                    .isFaceSturdy(owner.level(),door.below(),Direction.UP) || !doors.cross(door, dx==0 ? Direction.Axis.Z : Direction.Axis.X, path.options))
                return Result.FLEE;
            crossingDoor=true;
        } else if (!target.equals(path.neighbor(previous,dx,dz))) return Result.FLEE;
        var end=Vec3.atBottomCenterOf(target);
        var delta=end.subtract(feet);
        double speed=passingSpeed>0 ? passingSpeed/20 : urgent ? path.options.escapeSpeed()/20 : plan.kind.speed*path.options.revealSpeed()*Math.min(1,0.7+0.1*age++);
        var next=WatcherPath.stride(fake,end,speed);
        // A player already looking at the hiding place should see the walk.
        // A new turn toward an exposed watcher can still interrupt it.
        var offset=fake.getEyePosition().subtract(owner.getEyePosition());
        if (passingSpeed==0 && plan.kind!=Kind.DOOR && Watcher.inFocus(owner.getLookAngle(),offset,path.options) && !Watcher.inFocus(initialLook,offset,path.options)
                && owner.hasLineOfSight(fake)) return Result.STAND;
        if (!doors.fits(fake,fake.getBoundingBox().move(next.subtract(feet)),door)) return Result.FLEE;
        move(owner,fake,next,delta);
        if (plan.kind==Kind.PEEK && path.eyesVisible(next))
            return path.partial(next) ? Result.STAND : Result.FLEE;
        if (!next.equals(end) || ++waypoint<plan.route.size()) return Result.WALKING;
        return urgent || plan.kind==Kind.PASS || plan.kind==Kind.PEEK ? Result.FLEE : Result.STAND;
    }

    private void move(ServerPlayer owner,ServerPlayer fake,Vec3 next,Vec3 delta) {
        float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        byte body=Mth.packDegrees(yaw);
        float head=plan.kind==Kind.PASS ? yaw : Mth.approachDegrees(fake.getYHeadRot(),yaw,15);
        var movement=codec.tryEncode(next);
        fake.setPos(next);
        fake.setYRot(yaw);
        fake.setXRot(0);
        owner.connection.send(new ClientboundMoveEntityPacket.PosRot(fake.getId(),movement,body,(byte)0,true));
        if (Mth.packDegrees(head)!=Mth.packDegrees(fake.getYHeadRot()))
            owner.connection.send(new ClientboundRotateHeadPacket(fake,Mth.packDegrees(head)));
        fake.setYHeadRot(head);
        codec.setBase(next);
    }
}
