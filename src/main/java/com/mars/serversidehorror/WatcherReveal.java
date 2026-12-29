package com.mars.serversidehorror;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Per-viewer walk from a concealed starting position. */
final class WatcherReveal {
    enum Kind { STEP, PASS, PEEK }
    enum Result { WALKING, STAND, FLEE }
    record Plan(BlockPos start,BlockPos stand,BlockPos end,Kind kind) {}
    private static final double WALK=2.5/20;
    private static final double AIM=Math.toRadians(35);
    private static final double[] HEIGHTS={0.05,0.9,1.78};
    private static final int MAX_LEG=4;

    static Kind roll(int n) {
        return n<5 ? Kind.STEP : n<8 ? Kind.PASS : Kind.PEEK;
    }

    // Protect the whole silhouette with a small angular margin for its width.
    static boolean offAim(ServerPlayer owner,Vec3 feet) {
        Vec3 eye=owner.getEyePosition(), aim=owner.getLookAngle();
        for (double h:HEIGHTS) {
            Vec3 toward=feet.add(0,h,0).subtract(eye);
            double distance=toward.length();
            if (distance<4 || aim.dot(toward)>=distance*Math.cos(AIM+Math.asin(0.43/distance))) return false;
        }
        return true;
    }

    // Keep the entire path outside the flight radius, including the midpoint
    // of a diagonal segment that grazes the boundary.
    private static boolean tooClose(Vec3 owner,Vec3 from,Vec3 to) {
        var leg=to.subtract(from);
        double t=Mth.clamp(owner.subtract(from).dot(leg)/leg.lengthSqr(),0.0,1.0);
        return from.lerp(to,t).distanceToSqr(owner)<=Watcher.FLIGHT_RADIUS*Watcher.FLIGHT_RADIUS;
    }

    // Trace reversible, supported, level lanes out from a visible waypoint.
    // A deep pit can still be an exit, but cannot be walked out of.
    static Plan plan(ServerPlayer owner,WatcherPath path,BlockPos stand,int max,Kind kind) {
        var center=Vec3.atBottomCenterOf(stand);
        var axis=center.subtract(owner.position());
        var lateral=new Vec3(axis.z,0,-axis.x).normalize();
        var hidden=new ArrayList<BlockPos>();
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
            if (dx==0 && dz==0) continue;
            var last=stand;
            for (int i=1;i<=MAX_LEG;i++) {
                var next=last.offset(dx,0,dz);
                var point=Vec3.atBottomCenterOf(next);
                if (point.distanceToSqr(center)>MAX_LEG*MAX_LEG || !path.walkable(next) || !path.loadedTo(next)
                        || !offAim(owner,point) || point.distanceTo(owner.position())>Math.min(64,max+MAX_LEG)
                        || tooClose(owner.position(),center,point)) break;
                if (dx!=0 && dz!=0 && (!path.walkable(last.offset(dx,0,0))
                        || !path.walkable(last.offset(0,0,dz)))) break;
                if (path.concealed(point)) {
                    if (hidden.isEmpty() && !Double.isFinite(path.cover(stand).cost())) return null;
                    // Compare transverse displacement to avoid "passing"
                    // between two cells in the shadow of a single pillar.
                    double side=lateral.dot(point.subtract(center));
                    if (kind==Kind.PASS) for (var first:hidden) {
                        double other=lateral.dot(Vec3.atBottomCenterOf(first).subtract(center));
                        if (side*other<0 && Math.abs(side-other)>=2.5)
                            return new Plan(first,stand,next,Kind.PASS);
                    }
                    hidden.add(next);
                    break;
                }
                last=next;
            }
        }
        if (hidden.isEmpty()) return null;
        var start=hidden.stream().min(java.util.Comparator.comparingDouble(stand::distSqr)).orElseThrow();
        return new Plan(start,stand,stand,kind==Kind.PASS ? Kind.STEP : kind);
    }

    private final Plan plan;
    private final WatcherPath path;
    private final VecDeltaCodec codec=new VecDeltaCodec();
    private boolean passing;

    WatcherReveal(ServerPlayer owner,Plan plan) {
        this.plan=plan;
        path=new WatcherPath(owner);
        codec.setBase(Vec3.atBottomCenterOf(plan.start));
    }

    Result tick(ServerPlayer owner,ServerPlayer fake) {
        var feet=fake.position();
        if (!path.loadedTo(plan.stand) || !path.loadedTo(plan.end)
                || plan.kind==Kind.PASS && !path.concealed(Vec3.atBottomCenterOf(plan.end)))
            return Result.FLEE;
        var target=passing ? plan.end : plan.stand;
        var end=Vec3.atBottomCenterOf(target);
        var delta=end.subtract(feet);
        boolean reached=delta.length()<=WALK+1e-7;
        var next=reached ? end : feet.add(delta.normalize().scale(WALK));
        // Once seen, never pop out of existence or continue across the crosshair.
        if (!offAim(owner,feet) || !offAim(owner,next))
            return path.concealed(feet) ? Result.FLEE : Result.STAND;
        if (!path.walkable(target) || !path.walkable(BlockPos.containing(next))
                || !owner.level().noCollision(fake,fake.getBoundingBox().move(next.subtract(feet)))) return Result.FLEE;
        move(owner,fake,next,delta);
        // Stop on the first clear eye ray. At 1/8 block per tick the far
        // shoulder is still behind the edge as the face comes into view.
        if (plan.kind==Kind.PEEK && owner.hasLineOfSight(fake)) return Result.STAND;
        if (!reached) return Result.WALKING;
        if (plan.kind!=Kind.PASS) return Result.STAND;
        if (passing) return Result.FLEE;
        passing=true;
        return Result.WALKING;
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
