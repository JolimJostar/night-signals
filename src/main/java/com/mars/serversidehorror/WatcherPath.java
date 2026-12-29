package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipBlockStateContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Terrain and visibility rules shared by spawn selection and the actual retreat. */
final class WatcherPath {
    private static final double SPAWN_COST = 5;
    private static final double[] HEIGHTS = {1.76,0.9,0.08};
    private static final double[] SIDES = {-0.30,0.30,0};
    private final ServerPlayer owner;
    private final ServerLevel level;

    final WatcherOptions options;

    private final boolean allowDoors;

    WatcherPath(ServerPlayer owner, WatcherOptions options) { this(owner, options, true); }

    WatcherPath(ServerPlayer owner, WatcherOptions options, boolean allowDoors) {
        this.allowDoors = allowDoors && options.useDoors();
        this.options = options;
        this.owner=owner;
        level=owner.level();
    }

    static boolean clear(ServerLevel level,BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level,p).isEmpty();
    }

    private boolean supported(BlockPos p) {
        var floor=p.below();
        return level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP);
    }

    private boolean passable(BlockPos p) {
        return level.isLoaded(p) && level.getWorldBorder().isWithinBounds(p)
                && clear(level,p) && clear(level,p.above());
    }

    boolean walkable(BlockPos p) {
        return passable(p) && supported(p);
    }

    // A one-block step needs space above the lower tile for the rising
    // body and two clear blocks at the destination. No jump headroom.
    private boolean canStepUp(BlockPos from,BlockPos upper) {
        return walkable(upper) && clear(level,from.above(2));
    }

    // Entrance lanes must work in both directions. A ledge with no
    // supporting floor one block down remains an escape-only drop.
    BlockPos neighbor(BlockPos from,int dx,int dz) {
        var next=from.offset(dx,0,dz);
        if (dx!=0 && dz!=0) {
            if (!walkable(from.offset(dx,0,0)) || !walkable(from.offset(0,0,dz))) return null;
            return walkable(next) ? next : null;
        }
        if (!passable(next)) return canStepUp(from,next.above()) ? next.above() : null;
        if (supported(next)) return next;
        var lower=next.below();
        return walkable(lower) && clear(level,next.above()) ? lower : null;
    }

    // Switch floor height exactly when the leading edge of the footprint
    // reaches a step, or the trailing edge clears it on the way down.
    static Vec3 stride(ServerPlayer fake,Vec3 end,double speed) {
        var feet=fake.position();
        var delta=end.subtract(feet);
        double distance=delta.horizontalDistance();
        if (distance<=speed+1e-7) return end;
        double threshold=0.5+Math.signum(delta.y)*fake.getBbWidth()/2;
        double y=distance-speed<threshold ? end.y : feet.y;
        return new Vec3(feet.x+delta.x*speed/distance,y,feet.z+delta.z*speed/distance);
    }

    boolean loadedTo(BlockPos end) {
        var start=owner.blockPosition();
        return CommonClass.loadedArea(level, start.getX(), start.getZ(), end.getX(), end.getZ());
    }

    boolean blocked(Vec3 point) {
        var ray=new ClipBlockStateContext(owner.getEyePosition(),point,BlockState::isSolidRender);
        return level.isBlockInLine(ray).getType()==HitResult.Type.BLOCK;
    }

    boolean eyesVisible(Vec3 feet) {
        return level.clip(new ClipContext(owner.getEyePosition(),feet.add(0,1.62,0),ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,owner)).getType()==HitResult.Type.MISS;
    }

    // The eyes must clear the edge while the same side of the head,
    // shoulder and torso remains behind opaque cover.
    boolean partial(Vec3 feet) {
        var sight=feet.subtract(owner.position());
        var side=new Vec3(sight.z,0,-sight.x).normalize();
        for (int sign:new int[]{-1,1}) {
            if (blocked(feet.add(side.scale(0.21*sign)).add(0,1.62,0))
                    && blocked(feet.add(side.scale(0.29*sign)).add(0,1.36,0))
                    && blocked(feet.add(side.scale(0.24*sign)).add(0,0.94,0))) return true;
        }
        return false;
    }

    // A corner can hide the eyes before the shoulders and legs. Check the whole
    // silhouette, using opaque blocks only. Glass and water do not count.
    boolean concealed(Vec3 feet) {
        for (double y:HEIGHTS) for (double x:SIDES) for (double z:SIDES)
            if (!blocked(feet.add(x,y,z))) return false;
        return true;
    }

    // A deep drop is a fallback. Defer it behind nearby walking routes
    // without charging for depth or requiring any landing.
    private record Node(BlockPos feet,Node previous,double cost,boolean drop) implements Comparable<Node> {
        double priority() { return cost+(drop ? SPAWN_COST : 0); }
        public int compareTo(Node other) { return Double.compare(priority(),other.priority()); }
    }

    private double range(BlockPos pos) {
        return Vec3.atBottomCenterOf(pos).subtract(owner.position()).horizontalDistance();
    }

    private record Route(Node end,boolean covered) {}

    // The fallback that gains distance in open terrain is never a valid spawn.
    record Cover(double cost,boolean drop) {}

    Cover cover(BlockPos start) {
        if (walkable(start)) {
            Route result=search(start,SPAWN_COST,96);
            if (result.covered) return new Cover(result.end.cost,result.end.drop);
        }
        return new Cover(Double.POSITIVE_INFINITY,false);
    }

    boolean plan(BlockPos start,ArrayDeque<BlockPos> route) {
        Route result=search(start,Double.POSITIVE_INFINITY,192);
        for (Node node=result.end;node.previous!=null;node=node.previous) route.addFirst(node.feet);
        return result.covered;
    }

    // Prefer nearby cover on foot. On an open field use the route
    // that increases distance most, then look for cover again from there.
    private Route search(BlockPos start,double limit,int nodeLimit) {
        Node root=new Node(start,null,0,false), best=root;
        var open=new PriorityQueue<Node>();
        var costs=new HashMap<BlockPos,Double>();
        open.add(root);
        costs.put(start,0.0);
        double initial=range(start), farthest=initial;
        for (int n=0;n<nodeLimit && !open.isEmpty();n++) {
            var node=open.remove();
            BlockPos pos=node.feet;
            if (node.priority()>costs.get(pos)) continue;
            if (node!=root && loadedTo(pos) && concealed(Vec3.atBottomCenterOf(pos))) {
                return new Route(node,true);
            }
            // An unsupported waypoint can only continue downward. Stop the
            // search at the first concealed position, even in midair. Falling
            // consumes the same bounded search budget as other movement.
            if (!supported(pos)) {
                var below=pos.below();
                if (below.getY()>=level.getMinY() && clear(level,below)
                        && node.priority()<costs.getOrDefault(below,Double.MAX_VALUE)) {
                    costs.put(below,node.priority());
                    // Keep one waypoint for the entire fall, regardless of depth.
                    open.add(new Node(below,node.previous,node.cost,true));
                }
                continue;
            }
            double distance=range(pos);
            if (distance>farthest+0.01) { farthest=distance; best=node; }
            if (node.cost>=12 || node.cost>=limit) continue;
            for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
                if (dx==0 && dz==0) continue;
                boolean diagonal=dx!=0 && dz!=0;
                var next=pos.offset(dx,0,dz);
                double cost=node.cost+(diagonal ? Math.sqrt(2) : 1);
                if (cost>limit || costs.getOrDefault(next,Double.MAX_VALUE)<=cost) continue;
                if (diagonal && (!walkable(pos.offset(dx,0,0)) || !walkable(pos.offset(0,0,dz)))) continue;
                // A doorway is a straight two-block crossing. Never stop in
                // the threshold or cut diagonally through the swung panel.
                if (!diagonal && allowDoors && WatcherDoors.usable(level,next,dx==0 ? Direction.Axis.Z : Direction.Axis.X)) {
                    next=next.offset(dx,0,dz);
                    if (!walkable(next)) continue;
                    cost+=1;
                } else if (!passable(next)) {
                    if (diagonal || !canStepUp(pos,next.above())) continue;
                    next=next.above();
                    cost+=1.5;
                } else if (!supported(next)) {
                    if (diagonal || !clear(level,next.below())) continue;
                    next=next.below();
                }
                double d=range(next);
                if (d<Math.max(1.5,initial-0.8) || d > Math.min(64, options.radius() + 4)) continue;
                cost+=Math.max(0,distance-d)*2;
                var step=new Node(next,node,cost,node.drop || next.getY()<pos.getY() && !supported(next));
                if (cost>limit || costs.getOrDefault(next,Double.MAX_VALUE)<=step.priority()) continue;
                costs.put(next,step.priority());
                open.add(step);
            }
        }
        return new Route(best,false);
    }
}
