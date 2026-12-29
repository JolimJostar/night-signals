package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.VecDeltaCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipBlockStateContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A private, packet-only retreat. Never add the fake player to the world. */
final class WatcherEscape {
    private static final double SPEED = 5.612/20;
    private static final int NODE_LIMIT = 192, HIDDEN_TICKS = 5;
    private static final double[] HEIGHTS = {1.76,0.9,0.08};
    private static final double[] SIDES = {-0.30,0.30};
    private final ServerPlayer owner, fake;
    private final ServerLevel level;
    private final VecDeltaCodec codec = new VecDeltaCodec();
    private final ArrayDeque<BlockPos> route = new ArrayDeque<>();
    private int hiddenTicks, awayTicks, cooldown, runningTicks;
    private boolean hasCover;

    WatcherEscape(ServerPlayer owner,ServerPlayer fake) {
        this.owner=owner;
        this.fake=fake;
        level=owner.level();
        codec.setBase(fake.position());
    }

    private boolean clear(BlockPos p) {
        var state=level.getBlockState(p);
        return state.getCollisionShape(level,p).isEmpty() && state.getFluidState().isEmpty()
                && !state.is(Blocks.FIRE) && !state.is(Blocks.SOUL_FIRE) && !state.is(Blocks.POWDER_SNOW);
    }

    private boolean walkable(BlockPos p) {
        if (!level.isLoaded(p) || !level.getWorldBorder().isWithinBounds(p)) return false;
        var floor=level.getBlockState(p.below());
        return floor.isFaceSturdy(level,p.below(),Direction.UP) && floor.getFluidState().isEmpty()
                && !floor.is(Blocks.MAGMA_BLOCK) && clear(p) && clear(p.above());
    }

    private boolean loadedTo(BlockPos end) {
        var start=owner.blockPosition();
        return level.hasChunksAt(Math.min(start.getX(),end.getX()),Math.min(start.getZ(),end.getZ()),
                Math.max(start.getX(),end.getX()),Math.max(start.getZ(),end.getZ()));
    }

    // A corner can hide the eyes before the shoulders and legs. Check the whole
    // silhouette, using opaque blocks only. Glass and water do not count.
    private boolean concealed(Vec3 feet) {
        var eye=owner.getEyePosition();
        for (double y:HEIGHTS) for (double x:SIDES) for (double z:SIDES) {
            var ray=new ClipBlockStateContext(eye,feet.add(x,y,z),BlockState::isSolidRender);
            if (level.isBlockInLine(ray).getType()!=HitResult.Type.BLOCK) return false;
        }
        return true;
    }

    private record Node(BlockPos feet,Node previous,double cost) implements Comparable<Node> {
        public int compareTo(Node other) { return Double.compare(cost,other.cost); }
    }

    private double range(BlockPos pos) {
        return Vec3.atBottomCenterOf(pos).distanceTo(owner.position());
    }

    // Prefer the shortest safe route to cover. On an open field use the route
    // that increases distance most, then look for cover again from there.
    private void plan() {
        BlockPos start=fake.blockPosition();
        Node root=new Node(start,null,0), best=root;
        var open=new PriorityQueue<Node>();
        var costs=new HashMap<BlockPos,Double>();
        open.add(root);
        costs.put(start,0.0);
        double initial=range(start), farthest=initial;
        hasCover=false;
        for (int n=0;n<NODE_LIMIT && !open.isEmpty();n++) {
            var node=open.remove();
            BlockPos pos=node.feet;
            if (node.cost>costs.get(pos)) continue;
            if (node!=root && loadedTo(pos) && concealed(Vec3.atBottomCenterOf(pos))) {
                best=node;
                hasCover=true;
                break;
            }
            double distance=range(pos);
            if (distance>farthest+0.01) { farthest=distance; best=node; }
            if (node.cost>=12) continue;
            for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
                if (dx==0 && dz==0) continue;
                boolean diagonal=dx!=0 && dz!=0;
                var next=pos.offset(dx,0,dz);
                double cost=node.cost+(diagonal ? Math.sqrt(2) : 1);
                if (costs.getOrDefault(next,Double.MAX_VALUE)<=cost) continue;
                if (diagonal && (!walkable(pos.offset(dx,0,0)) || !walkable(pos.offset(0,0,dz)))) continue;
                if (!walkable(next)) {
                    if (diagonal || !level.isLoaded(next)) continue;
                    // A one-block jump needs space over the takeoff and landing.
                    if (walkable(next.above()) && clear(pos.above(2)) && clear(pos.above(3))
                            && clear(next.above(3))) next=next.above();
                    else if (walkable(next.below()) && clear(next.above())) next=next.below();
                    else continue;
                    cost+=1.5;
                }
                double d=range(next);
                if (d<Math.max(1.5,initial-0.8) || d>54) continue;
                cost+=Math.max(0,distance-d)*2;
                if (costs.getOrDefault(next,Double.MAX_VALUE)<=cost) continue;
                costs.put(next,cost);
                open.add(new Node(next,node,cost));
            }
        }
        for (Node node=best;node.previous!=null;node=node.previous) route.addFirst(node.feet);
        cooldown=route.isEmpty() ? 20 : 4;
    }

    // One block up or down. Rise before crossing the step and clear the lip
    // before falling. Interpolate horizontally with the same bounded stride.
    private static final double[] UP = {.42,.753,.999,1.166,1.249,1.252,1.177,1.024,1};
    private static final double[] UP_X = {.04,.10,.18,.32,.5,.67,.82,.94,1};
    private static final double[] DOWN = {0,0,0,-.08,-.23,-.46,-.77,-1};
    private Vec3 takeoff;
    private int jumpTick;

    private void sprint(boolean value) {
        if (fake.isSprinting()==value) return;
        fake.setSprinting(value);
        var data=fake.getEntityData().packDirty();
        if (data!=null) owner.connection.send(new ClientboundSetEntityDataPacket(fake.getId(),data));
    }

    private void advance() {
        var target=route.getFirst();
        var end=Vec3.atBottomCenterOf(target);
        var start=fake.position();
        if (!walkable(target)) { blocked(); return; }
        Vec3 delta=end.subtract(start);
        Vec3 next;
        if (takeoff==null && Math.abs(delta.y)>0.5) takeoff=start;
        if (takeoff!=null) {
            boolean up=end.y>takeoff.y;
            var heights=up ? UP : DOWN;
            double progress=up ? UP_X[jumpTick] : Math.min(1,(jumpTick+1)*SPEED);
            var point=takeoff.lerp(end,progress);
            next=new Vec3(point.x,takeoff.y+heights[jumpTick],point.z);
            if (++jumpTick==heights.length) next=end;
        } else next=delta.length()<=SPEED ? end : start.add(delta.normalize().scale(SPEED));
        if (!level.noCollision(fake,fake.getBoundingBox().move(next.subtract(start)))) {
            blocked();
            return;
        }
        if (next.equals(end)) {
            route.removeFirst();
            jumpTick=0;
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
        route.clear();
        takeoff=null;
        jumpTick=0;
        cooldown=5;
        hasCover=false;
        sprint(false);
    }

    boolean tick() {
        var feet=fake.position();
        if (loadedTo(fake.blockPosition()) && concealed(feet)) {
            // Allow time for the viewer's interpolated movement to catch up.
            return ++hiddenTicks>=HIDDEN_TICKS;
        }
        hiddenTicks=0;
        // No physical cover: never blink out in front of the viewer.
        if (!hasCover && (runningTicks>=12 || route.isEmpty() && cooldown>0)
                && owner.getLookAngle().dot(feet.subtract(owner.position()))<0) {
            if (++awayTicks>=HIDDEN_TICKS) return true;
        } else awayTicks=0;
        if (cooldown>0) cooldown--;
        if (route.isEmpty() && cooldown==0) plan();
        if (!route.isEmpty()) advance();
        else sprint(false);
        return false;
    }
}
