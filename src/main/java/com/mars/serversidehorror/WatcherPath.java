package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipBlockStateContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Terrain and visibility rules shared by spawn selection and the actual retreat. */
final class WatcherPath {
    private static final double SPAWN_COST = 5;
    static final int MAX_DROP = 20;
    private static final double[] HEIGHTS = {1.76,0.9,0.08};
    private static final double[] SIDES = {-0.30,0.30};
    private final ServerPlayer owner;
    private final ServerLevel level;

    WatcherPath(ServerPlayer owner) {
        this.owner=owner;
        level=owner.level();
    }

    private boolean clear(BlockPos p) {
        var state=level.getBlockState(p);
        return state.getCollisionShape(level,p).isEmpty() && state.getFluidState().isEmpty()
                && !state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE) && !state.is(Blocks.POWDER_SNOW);
    }

    boolean walkable(BlockPos p) {
        if (!level.isLoaded(p) || !level.getWorldBorder().isWithinBounds(p)) return false;
        var floor=level.getBlockState(p.below());
        return floor.isFaceSturdy(level,p.below(),Direction.UP) && floor.getFluidState().isEmpty()
                && !floor.is(Blocks.MAGMA_BLOCK) && clear(p) && clear(p.above());
    }

    // Start at the lip and stop at the first obstruction. Never scan through
    // a fluid, partial block or hazard to find a more convenient floor below it.
    BlockPos landing(BlockPos lip) {
        if (!level.isLoaded(lip) || !level.getWorldBorder().isWithinBounds(lip)
                || !clear(lip.above()) || !clear(lip)) return null;
        for (int depth=1;depth<=MAX_DROP;depth++) {
            var feet=lip.below(depth);
            if (feet.getY()<=level.getMinY() || !clear(feet)) return null;
            if (walkable(feet)) return feet;
        }
        return null;
    }

    boolean loadedTo(BlockPos end) {
        var start=owner.blockPosition();
        return level.hasChunksAt(Math.min(start.getX(),end.getX()),Math.min(start.getZ(),end.getZ()),
                Math.max(start.getX(),end.getX()),Math.max(start.getZ(),end.getZ()));
    }

    // A corner can hide the eyes before the shoulders and legs. Check the whole
    // silhouette, using opaque blocks only. Glass and water do not count.
    boolean concealed(Vec3 feet) {
        var eye=owner.getEyePosition();
        for (double y:HEIGHTS) for (double x:SIDES) for (double z:SIDES) {
            var ray=new ClipBlockStateContext(eye,feet.add(x,y,z),BlockState::isSolidRender);
            if (level.isBlockInLine(ray).getType()!=HitResult.Type.BLOCK) return false;
        }
        return true;
    }

    private record Node(BlockPos feet,Node previous,double cost,boolean deepDrop) implements Comparable<Node> {
        public int compareTo(Node other) { return Double.compare(cost,other.cost); }
    }

    private double range(BlockPos pos) {
        return Vec3.atBottomCenterOf(pos).distanceTo(owner.position());
    }

    private record Route(Node end,boolean covered) {}

    // The fallback that gains distance in open terrain is never a valid spawn.
    double coverCost(BlockPos start) {
        if (!walkable(start)) return Double.POSITIVE_INFINITY;
        Route result=search(start,SPAWN_COST,64);
        return result.covered ? result.end.cost : Double.POSITIVE_INFINITY;
    }

    boolean plan(BlockPos start,ArrayDeque<BlockPos> route) {
        Route result=search(start,Double.POSITIVE_INFINITY,192);
        for (Node node=result.end;node.previous!=null;node=node.previous) route.addFirst(node.feet);
        return result.covered;
    }

    // Prefer the shortest safe route to cover. On an open field use the route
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
            if (node.cost>costs.get(pos)) continue;
            if (node!=root && loadedTo(pos) && concealed(Vec3.atBottomCenterOf(pos))) {
                return new Route(node,true);
            }
            double distance=range(pos);
            // A deep pit is an escape only if the route really breaks sight.
            // Never choose one just because falling adds vertical distance.
            if (!node.deepDrop && distance>farthest+0.01) { farthest=distance; best=node; }
            if (node.cost>=12 || node.cost>=limit) continue;
            for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
                if (dx==0 && dz==0) continue;
                boolean diagonal=dx!=0 && dz!=0;
                var next=pos.offset(dx,0,dz);
                double cost=node.cost+(diagonal ? Math.sqrt(2) : 1);
                if (cost>limit || costs.getOrDefault(next,Double.MAX_VALUE)<=cost) continue;
                if (diagonal && (!walkable(pos.offset(dx,0,0)) || !walkable(pos.offset(0,0,dz)))) continue;
                if (!walkable(next)) {
                    if (diagonal || !level.isLoaded(next)) continue;
                    // A one-block jump needs space over the takeoff and landing.
                    if (walkable(next.above()) && clear(pos.above(2)) && clear(pos.above(3))
                            && clear(next.above(3))) next=next.above();
                    else {
                        next=landing(next);
                        if (next==null) continue;
                        cost+=0.05*(pos.getY()-next.getY()-1);
                    }
                    cost+=1.5;
                }
                double d=range(next);
                if (d<Math.max(1.5,initial-0.8) || d>54) continue;
                cost+=Math.max(0,distance-d)*2;
                if (cost>limit || costs.getOrDefault(next,Double.MAX_VALUE)<=cost) continue;
                costs.put(next,cost);
                open.add(new Node(next,node,cost,node.deepDrop || pos.getY()-next.getY()>1));
            }
        }
        return new Route(best,false);
    }
}
