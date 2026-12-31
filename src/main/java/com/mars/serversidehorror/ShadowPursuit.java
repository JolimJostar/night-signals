package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.BlockDisplayAccessor;
import com.mars.serversidehorror.mixin.DisplayAccessor;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Shared, packet-only silhouette. There is no mob, damage source, block edit or collision. */
final class ShadowPursuit {
    private final ServerPlayer target;
    private final ServerLevel world;
    private final Set<ServerPlayer> viewers = new HashSet<>();
    private final int[] ids = new int[6];
    private final UUID[] uuids = new UUID[6];
    private final ArrayDeque<BlockPos> path = new ArrayDeque<>();
    Vec3 feet;
    private Vec3 forward;
    private double stride;
    int age, blocked;
    private int phases;
    private BlockPos barrier, goal, entrance;
    private final BlockPos origin;
    private boolean phasing;

    ShadowPursuit(ServerPlayer target) {
        this.target = target;
        world = target.level();
        for (int i=0;i<ids.length;i++) {
            ids[i] = world.getNextEntityId();
            uuids[i] = UUID.randomUUID();
        }
        forward = Vec3.directionFromRotation(0,target.getYRot());
        origin = target.blockPosition();
        feet = spawn();
        entrance = approachPoint();
        face();
        PrivateSound.sound(target,target.blockPosition(),SoundEvents.AMBIENT_CAVE.value(),SoundSource.AMBIENT,1,1);
    }

    private boolean clear(BlockPos p) {
        if (!world.isLoaded(p)) return false;
        for (int i=0;i<3;i++) {
            var q = p.above(i);
            if (!world.getBlockState(q).getCollisionShape(world,q).isEmpty()) return false;
        }
        return true;
    }

    private boolean floor(BlockPos p) {
        return clear(p) && world.getBlockState(p.below()).isFaceSturdy(world,p.below(),Direction.UP);
    }

    private BlockPos hit(Vec3 point) {
        var from = target.blockPosition();
        var end = BlockPos.containing(point);
        if (!CommonClass.loadedArea(world,from.getX(),from.getZ(),end.getX(),end.getZ())) return null;
        var ray = world.clip(new ClipContext(target.getEyePosition(),point,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,target));
        return ray.getType()==HitResult.Type.BLOCK ? ray.getBlockPos() : null;
    }

    private Vec3 spawn() {
        // Search ahead first, widening toward the periphery in open halls.
        var center = target.position();
        for (int a : new int[]{0,15,-15,30,-30,45,-45,60,-60,80,-80,98,-98,125,-125,180}) {
            Vec3 v = Vec3.directionFromRotation(0,target.getYRot()+a);
            for (int r=12;r<=24;r++) {
                var base = BlockPos.containing(center.add(v.scale(r)));
                for (int y : new int[]{base.getY(),2}) {
                    var p = base.atY(y);
                    if (!floor(p)) continue;
                    var pos = Vec3.atBottomCenterOf(p);
                    if (Math.abs(a)>95 || hit(pos.add(0,.2,0))!=null && hit(pos.add(0,2.4,0))!=null
                            && hit(pos.add(0,1.2,0))!=null) return pos;
                }
            }
        }
        // Even a sealed solid chamber cannot prevent a pursuit.
        return center.subtract(forward.scale(12));
    }

    // A hidden start alone can produce a whole pursuit behind a stationary viewer.
    // Route the first leg through the open floor in front of them before closing in.
    private BlockPos approachPoint() {
        BlockPos last = null;
        for (int i=1;i<=16;i++) {
            var p = BlockPos.containing(target.position().add(forward.scale(i*.5)));
            if (!floor(p)) break;
            if (i>=8) last = p;
        }
        return last;
    }

    private record Node(BlockPos pos, Node prev, int cost, int estimate) {}
    private static int distance(BlockPos p,BlockPos q) { return p.distManhattan(q); }

    // Try doorways and detours before haunting a wall. Unreachable targets lead to the closest open tile.
    private boolean plan(BlockPos destination) {
        path.clear();
        goal = destination;
        var start = BlockPos.containing(feet);
        var open = new PriorityQueue<Node>(Comparator.comparingInt(Node::estimate)
                .thenComparingInt(n -> -n.cost()));
        var best = new Node(start,null,0,distance(start,goal));
        var seen = new HashSet<BlockPos>();
        open.add(best);
        seen.add(start);
        for (int i=0;i<512 && !open.isEmpty();i++) {
            var n = open.remove();
            if (distance(n.pos,goal) < distance(best.pos,goal)) best = n;
            if (best.pos.equals(goal)) break;
            for (var d : Direction.Plane.HORIZONTAL) {
                var p = n.pos.relative(d);
                if (!seen.add(p) || (entrance!=null && p.distSqr(origin)<9) || !floor(p)) continue;
                open.add(new Node(p,n,n.cost+1,n.cost+1+distance(p,goal)));
            }
        }
        for (var n=best;n.prev!=null;n=n.prev) path.addFirst(n.pos);
        return best.pos.equals(goal);
    }

    private void crack(int stage) {
        if (barrier==null) return;
        for (var p : viewers) if (present(p))
            p.connection.send(new ClientboundBlockDestructionPacket(ids[0],barrier,stage));
    }

    private void cancelBarrier() {
        crack(-1);
        barrier = null;
        blocked = 0;
    }

    static double speed(int ticks) {
        return ticks < 300 ? 2.5 : ticks < 600 ? 4 : ticks < 900 ? 5.5 : ticks < 1200 ? 7 : 8;
    }

    private void face() {
        var offset = target.position().subtract(feet).multiply(1,0,1);
        if (offset.lengthSqr()>.001) forward = offset.normalize();
    }

    private void move(Vec3 point, double step) {
        var delta = point.subtract(feet);
        double length = Math.min(step,delta.length());
        feet = length == delta.length() ? point : feet.add(delta.normalize().scale(length));
        stride += length*2.7;
        if (delta.horizontalDistance()>.01) forward = delta.multiply(1,0,1).normalize();
    }

    private boolean reachable;
    private void approach() {
        double step = speed(age)/20;
        if (age>=1200 || phases>=3 || phasing) {
            if (barrier!=null) cancelBarrier();
            move(target.position(),step);
            if (age<1200 && phases<3 && floor(BlockPos.containing(feet)) && hit(feet.add(0,1.2,0))==null) {
                phasing = false;
                goal = null;
            }
            return;
        }
        // Abandon the detour if the player moves, the route closes or the waypoint is reached.
        if (entrance!=null && (!target.blockPosition().equals(origin) || age>=300
                || goal!=null && path.isEmpty())) {
            entrance = goal = null;
        }
        if (goal==null || (entrance==null && age%10==0) || (!path.isEmpty() && !floor(path.peekFirst()))) {
            if (entrance!=null && !plan(entrance)) entrance=null;
            reachable = entrance!=null || plan(target.blockPosition());
        }
        if (reachable && blocked>0) cancelBarrier();
        if (!path.isEmpty()) {
            var next = Vec3.atBottomCenterOf(path.peekFirst());
            move(next,step);
            if (feet.equals(next)) path.removeFirst();
            return;
        }
        if (reachable) { move(target.position(),step); return; }
        face();
        if (++blocked == 100) {
            barrier = hit(feet.add(0,1.2,0));
            if (barrier==null) barrier=hit(feet.add(0,2.4,0));
            PrivateSound.sound(target,BlockPos.containing(feet),SoundEvents.AMBIENT_CAVE.value(),SoundSource.AMBIENT,1,.55f);
        }
        if (blocked>=160 && blocked<240 && (blocked-160)%8==0 && barrier!=null && world.isLoaded(barrier)) {
            crack((blocked-160)/8);
            var sound = world.getBlockState(barrier).getSoundType().getHitSound();
            for (var p : viewers) PrivateSound.sound(p,barrier,sound,SoundSource.BLOCKS,1,.85f);
        }
        if (blocked==240) crack(-1);
        if (blocked>=280) {
            cancelBarrier();
            phases++;
            phasing=true;
        }
    }

    boolean tick() {
        if (age++>0) approach();
        if (feet.distanceToSqr(target.position()) < .95*.95) return true;
        if (age%5==1) sync();
        if (age%2==0) for (var p : viewers) if (present(p)) render(p,false);
        return false;
    }

    private boolean present(ServerPlayer p) {
        return p.level()==world && !p.hasDisconnected() && p.connection!=null;
    }

    private void sync() {
        viewers.removeIf(p -> {
            if (present(p) && p.position().distanceToSqr(feet)<64*64) return false;
            despawn(p);
            return true;
        });
        for (var p : world.players()) if (present(p) && p.position().distanceToSqr(feet)<64*64 && viewers.add(p))
            render(p,true);
    }

    // Local offsets in blocks. A single pivot keeps the six black cuboids aligned during turns.
    private static final float[][] PARTS = {
        {0,1.93f,.56f,.57f,.54f}, {0,.94f,.58f,1,.33f},
        {-.38f,.77f,.19f,1.14f,.23f}, {.38f,.77f,.19f,1.14f,.23f},
        {-.145f,0,.24f,.97f,.29f}, {.145f,0,.24f,.97f,.29f}
    };
    private void render(ServerPlayer viewer,boolean initial) {
        float yaw = (float)Math.toDegrees(Math.atan2(-forward.x,forward.z));
        double swing = blocked==0 ? Math.sin(stride)*.15 : 0;
        for (int i=0;i<ids.length;i++) {
            var b = PARTS[i];
            double side = b[0]-b[2]/2;
            double walk = switch(i) {case 2,5 -> swing; case 3,4 -> -swing; default -> 0;};
            var p = feet.add(forward.z*side,b[1],-forward.x*side).add(forward.scale(walk-b[4]/2));
            if (initial) {
                viewer.connection.send(new ClientboundAddEntityPacket(ids[i],uuids[i],p.x,p.y,p.z,0,yaw,
                        EntityTypes.BLOCK_DISPLAY,0,Vec3.ZERO,0));
                viewer.connection.send(new ClientboundSetEntityDataPacket(ids[i],List.of(
                        DataValue.create(BlockDisplayAccessor.getBlock(),Blocks.CONCRETE.black().defaultBlockState()),
                        DataValue.create(DisplayAccessor.getScale(),new Vector3f(b[2],b[3],b[4])),
                        DataValue.create(DisplayAccessor.getBrightness(),0),
                        DataValue.create(DisplayAccessor.getMovementTicks(),2))));
            } else viewer.connection.send(new ClientboundTeleportEntityPacket(ids[i],
                    new PositionMoveRotation(p,Vec3.ZERO,yaw,0),Set.of(),false));
        }
    }

    private void despawn(ServerPlayer p) {
        if (!present(p)) return;
        if (barrier!=null) p.connection.send(new ClientboundBlockDestructionPacket(ids[0],barrier,-1));
        p.connection.send(new ClientboundRemoveEntitiesPacket(ids));
    }

    void remove() {
        viewers.forEach(this::despawn);
        viewers.clear();
    }
}
