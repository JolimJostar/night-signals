package com.mars.serversidehorror;

import java.util.ArrayList;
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
        STEP, PASS, PEEK;
        String command() { return name().toLowerCase(java.util.Locale.ROOT); }
    }
    enum Result { WALKING, STAND, FLEE }
    record Plan(List<BlockPos> route,BlockPos stand,Kind kind) {
        BlockPos start() { return route.getFirst(); }
        BlockPos end() { return route.getLast(); }
    }
    private static final double WALK=2.5/20;
    private static final int MAX_LEG=4;

    static Kind roll(int n) {
        return n<5 ? Kind.STEP : n<8 ? Kind.PASS : Kind.PEEK;
    }

    // Enforce the minimum along the whole entrance, even between waypoints.
    private static boolean tooClose(Vec3 owner,Vec3 from,Vec3 to) {
        var leg=to.subtract(from);
        double t=Mth.clamp(owner.subtract(from).dot(leg)/leg.lengthSqr(),0.0,1.0);
        return from.lerp(to,t).distanceToSqr(owner)<Watcher.MIN_SPAWN*Watcher.MIN_SPAWN;
    }

    // Trace outward from the visible waypoint. Store each floor height
    // so walking back from cover follows the actual steps, not a slope.
    static Plan plan(ServerPlayer owner,WatcherPath path,BlockPos stand,int max,Kind kind) {
        var center=Vec3.atBottomCenterOf(stand);
        var axis=center.subtract(owner.position());
        var lateral=new Vec3(axis.z,0,-axis.x).normalize();
        var hidden=new ArrayList<List<BlockPos>>();
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
            if (dx==0 && dz==0) continue;
            var lane=new ArrayList<BlockPos>();
            lane.add(stand);
            for (int i=1;i<=MAX_LEG;i++) {
                var last=lane.getLast();
                var next=path.neighbor(last,dx,dz);
                if (next==null || Math.abs(next.getY()-owner.blockPosition().getY())>Watcher.VERTICAL_RANGE
                        || !path.loadedTo(next)) break;
                var point=Vec3.atBottomCenterOf(next);
                if (point.distanceToSqr(center)>MAX_LEG*MAX_LEG
                        || point.distanceTo(owner.position())>Math.min(64,max+MAX_LEG)
                        || tooClose(owner.position(),Vec3.atBottomCenterOf(last),point)) break;
                lane.add(next);
                if (!path.concealed(point)) continue;
                if (hidden.isEmpty() && !Double.isFinite(path.cover(stand).cost())) return null;
                // Require opposite sides of the gap, not two positions
                // hidden in the shadow of a single pillar.
                double side=lateral.dot(point.subtract(center));
                if (kind==Kind.PASS) for (var first:hidden) {
                    double other=lateral.dot(Vec3.atBottomCenterOf(first.getLast()).subtract(center));
                    if (side*other<0 && Math.abs(side-other)>=2.5) {
                        var route=new ArrayList<>(first.reversed());
                        route.addAll(lane.subList(1,lane.size()));
                        return new Plan(List.copyOf(route),stand,Kind.PASS);
                    }
                }
                hidden.add(lane);
                break;
            }
        }
        if (hidden.isEmpty()) return null;
        var entry=hidden.stream().min(java.util.Comparator.comparingDouble(lane->stand.distSqr(lane.getLast()))).orElseThrow();
        return new Plan(List.copyOf(entry.reversed()),stand,kind==Kind.PASS ? Kind.STEP : kind);
    }

    private final Plan plan;
    private final WatcherPath path;
    private final VecDeltaCodec codec=new VecDeltaCodec();
    private final Vec3 initialLook;
    private int waypoint=1;

    WatcherReveal(ServerPlayer owner,Plan plan) {
        this.plan=plan;
        initialLook=owner.getLookAngle();
        path=new WatcherPath(owner);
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
        if (!path.walkable(previous) || !target.equals(path.neighbor(previous,dx,dz))) return Result.FLEE;
        var end=Vec3.atBottomCenterOf(target);
        var delta=end.subtract(feet);
        var next=WatcherPath.stride(fake,end,WALK);
        // A player already looking at the hiding place should see the walk.
        // A new turn toward an exposed watcher can still interrupt it.
        var offset=fake.getEyePosition().subtract(owner.getEyePosition());
        if (Watcher.inFocus(owner.getLookAngle(),offset) && !Watcher.inFocus(initialLook,offset)
                && owner.hasLineOfSight(fake)) return Result.STAND;
        if (!owner.level().noCollision(fake,fake.getBoundingBox().move(next.subtract(feet)))) return Result.FLEE;
        move(owner,fake,next,delta);
        // Stop on the first clear eye ray. At 1/8 block per tick the far
        // shoulder is still behind the edge as the face comes into view.
        if (plan.kind==Kind.PEEK && owner.hasLineOfSight(fake)) return Result.STAND;
        if (!next.equals(end) || ++waypoint<plan.route.size()) return Result.WALKING;
        return plan.kind==Kind.PASS ? Result.FLEE : Result.STAND;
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
