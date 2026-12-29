package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;

import static com.mars.serversidehorror.CommonClass.random;

/** A fake player seen by just one viewer. */
final class Watcher {
    private static final int COLUMNS = 96, VERTICAL_RANGE = 6;
    private static final int FOCUS_TICKS = 6, REACTION_TICKS = 10;
    private static final double FOCUS_COS = Math.cos(Math.toRadians(15));
    private int remaining = 600 + random.nextInt(601);
    private int focus, reaction;
    private double lastDistance=Double.NaN;
    private WatcherEscape escape;
    PlayerTeam team;

    private static final int COVER_RADIUS = 3, ROUTE_CHECKS = 12;
    private record Candidate(BlockPos feet,double score,boolean corner) {}

    // Find the open sides of actual pillars and wall ends. Random bearings
    // alone easily miss a single column, especially at the outer radius.
    private static HashSet<BlockPos> corners(ServerPlayer owner,int max,boolean preview,Vec3 forward) {
        var level=owner.level();
        var here=owner.blockPosition();
        var result=new HashSet<BlockPos>();
        var wall=new BlockPos.MutableBlockPos();
        int r=Math.min(max,40)+1;
        for (int x=-r;x<=r;x++) for (int z=-r;z<=r;z++) {
            if (x*x+z*z>(r+1)*(r+1) || !preview && x*forward.x+z*forward.z>1) continue;
            wall.setWithOffset(here,x,0,z);
            if (!level.isLoaded(wall) || !level.getBlockState(wall).isSolidRender()
                    || !level.getBlockState(wall.above()).isSolidRender()) continue;
            for (var side:Direction.Plane.HORIZONTAL) {
                var feet=wall.relative(side);
                if (!level.isLoaded(feet) || !level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())) continue;
                var a=wall.relative(side.getClockWise());
                var b=wall.relative(side.getCounterClockWise());
                if (clearSide(level,a) || clearSide(level,b))
                    result.add(feet);
            }
            if (result.size()>=COLUMNS) return result;
        }
        return result;
    }

    private static boolean clearSide(ServerLevel level,BlockPos p) {
        return level.isLoaded(p) && WatcherPath.clear(level,p) && WatcherPath.clear(level,p.above());
    }

    // Sample a fan of bearings at several distances instead of scanning a cube.
    // Only explicit previews may use a wall directly in front of the player.
    static Optional<BlockPos> find(ServerPlayer owner, int radius, boolean preview) {
        ServerLevel level = owner.level();
        int max = Math.min(radius,64);
        if (max < 5) return Optional.empty();
        double min = Math.min(preview ? 6 : 10,max-1);
        Vec3 origin = owner.position(), eye = owner.getEyePosition();
        Vec3 forward = Vec3.directionFromRotation(0,owner.getYRot());
        Vec3 aim = owner.getLookAngle();
        var candidates = new ArrayList<Candidate>();
        var edges = corners(owner,max,preview,forward);
        var sampled = new HashSet<>(edges);
        for (int i=0;i<COLUMNS;i++) {
            // Sample both sides, including straight back for narrow tunnels.
            double angle = i%12==0 ? 180 : preview ? 40+random.nextDouble()*85 : 104+random.nextDouble()*76;
            double bearing = Math.toRadians(owner.getYRot()+(i%2==0 ? angle : -angle));
            double distance = min+(max-min)*((i/12)+random.nextDouble())/8;
            BlockPos center = BlockPos.containing(origin.x-Math.sin(bearing)*distance,origin.y,
                    origin.z+Math.cos(bearing)*distance);
            sampled.add(center);
        }
        for (BlockPos center:sampled) {
            Vec3 delta = Vec3.atBottomCenterOf(center).subtract(origin);
            double horizontal = delta.horizontalDistance();
            if (horizontal < min || horizontal > max) continue;
            double direction = forward.dot(delta)/horizontal;
            if (!preview && direction > -0.17) continue;
            // Include the sight ray and adjacent cover in the loaded-area check.
            BlockPos here = owner.blockPosition();
            if (!level.hasChunksAt(Math.min(here.getX(),center.getX())-COVER_RADIUS,Math.min(here.getZ(),center.getZ())-COVER_RADIUS,
                    Math.max(here.getX(),center.getX())+COVER_RADIUS,Math.max(here.getZ(),center.getZ())+COVER_RADIUS)) continue;
            for (int j=0;j<=2*VERTICAL_RANGE;j++) {
                int dy = (j+1)/2 * (j%2==0 ? 1 : -1);
                BlockPos feet = center.above(dy);
                if (!level.getWorldBorder().isWithinBounds(feet) || !level.isEmptyBlock(feet)
                        || !level.isEmptyBlock(feet.above())
                        || !level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(),Direction.UP)) continue;
                Vec3 eyes = Vec3.atBottomCenterOf(feet).add(0,1.62,0);
                Vec3 sight = eyes.subtract(eye);
                double range = sight.length();
                if (range>max || !preview && aim.dot(sight)>0) continue;
                if (level.clip(new ClipContext(eye,eyes,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,owner)).getType()!=HitResult.Type.MISS) continue;
                if (!nearCover(level,feet)) continue;
                double score = preview
                        ? -Math.abs(10-range)-18*Math.abs(direction-0.68)
                        : atmosphere(level,feet)-0.28*Math.abs(18-range)-4*Math.abs(direction+0.5);
                score += random.nextDouble()*(preview ? 1 : 3);
                candidates.add(new Candidate(feet,score,dy==0 && edges.contains(center)));
                break;
            }
        }
        // Bound pathfinding per spawn. Replan at flight time as the player or
        // terrain may have moved since this check.
        candidates.sort(Comparator.comparingDouble(Candidate::score).reversed());
        var path = new WatcherPath(owner);
        Candidate best=null;
        boolean falling=false;
        int corners=0, other=0;
        for (var spot:candidates) {
            if (best!=null && !falling && spot.score<=best.score) break;
            // Reserve a separate budget for confirmed corners so pits or a
            // long, unbroken wall cannot crowd them out of the shortlist.
            if ((spot.corner ? corners++ : other++)>=ROUTE_CHECKS) continue;
            var cover=path.cover(spot.feet);
            if (!Double.isFinite(cover.cost())) continue;
            double score=spot.score-cover.cost();
            if (best==null || (falling!=cover.drop() ? falling : score>best.score)) {
                best=new Candidate(spot.feet,score,spot.corner);
                falling=cover.drop();
            }
        }
        return Optional.ofNullable(best).map(Candidate::feet);
    }

    // Cheap rejection for empty fields. Only the route search can confirm cover.
    private static boolean nearCover(ServerLevel level,BlockPos feet) {
        var probe = new BlockPos.MutableBlockPos();
        for (int x=-COVER_RADIUS;x<=COVER_RADIUS;x++) for (int z=-COVER_RADIUS;z<=COVER_RADIUS;z++) {
            probe.setWithOffset(feet,x,1,z);
            if (level.getBlockState(probe).isSolidRender()) return true;
            // A pit can be the only cover in an otherwise flat field. The
            // path search still has to confirm the rim blocks the view.
            probe.setWithOffset(feet,x,-1,z);
            if (WatcherPath.clear(level,probe) && WatcherPath.clear(level,probe.below())) return true;
        }
        return false;
    }

    static double atmosphere(ServerLevel level, BlockPos feet) {
        int light = level.getMaxLocalRawBrightness(feet.above());
        double score = (15-light)*0.4;
        for (var side : Direction.Plane.HORIZONTAL) {
            var neighbor = level.getBlockState(feet.above().relative(side));
            if (neighbor.is(BlockTags.LOGS) || neighbor.is(BlockTags.LEAVES)) return score+6;
            if (neighbor.isSolidRender()) score = (15-light)*0.4+4;
        }
        return score;
    }

    boolean expired(ServerPlayer owner, ServerPlayer fake) {
        if (!owner.level().isLoaded(fake.blockPosition())) return true;
        if (escape!=null) return escape.tick();
        Vec3 offset = fake.getEyePosition().subtract(owner.getEyePosition());
        double distance = offset.length();
        if (distance>64) return true;
        // A full reaction pause lets a sprinter close almost three blocks.
        // Break the stare early only when the viewer is actually rushing us.
        if (distance<=6 && owner.isSprinting() && lastDistance-distance>0.15
                && (distance<=4 || owner.hasLineOfSight(fake))) reaction=1;
        lastDistance=distance;
        if (reaction>0) {
            if (--reaction!=0) return false;
            escape=new WatcherEscape(owner,fake);
            return escape.tick();
        }
        if (--remaining<=0) {
            // A collision ray can hit glass or hide only the eyes. Let the
            // escape check the full silhouette for a watcher still in front.
            if (owner.getLookAngle().dot(offset)<0) return true;
            reaction=REACTION_TICKS;
            return false;
        }
        if (distance<=4) { reaction=REACTION_TICKS; return false; }
        boolean visible = owner.hasLineOfSight(fake);
        if (visible && owner.getLookAngle().dot(offset) >= FOCUS_COS*distance) {
            if (++focus>=FOCUS_TICKS) reaction=REACTION_TICKS;
        } else focus=0;
        if (visible && remaining%2==0) track(owner,fake,offset);
        return false;
    }

    private void track(ServerPlayer owner, ServerPlayer fake, Vec3 offset) {
        float yaw = (float)Math.toDegrees(Math.atan2(offset.x,-offset.z));
        float pitch = (float)Math.toDegrees(Math.atan2(offset.y,offset.horizontalDistance()));
        float head = Mth.approachDegrees(fake.getYHeadRot(),yaw,15);
        float tilt = Mth.approach(fake.getXRot(),pitch,10);
        // Turn the shoulders only when needed to stay within a natural neck angle.
        float twist = Mth.wrapDegrees(head-fake.getYRot());
        float body = fake.getYRot()+twist-Mth.clamp(twist,-60f,60f);
        byte bodyByte = Mth.packDegrees(body), tiltByte = Mth.packDegrees(tilt), headByte = Mth.packDegrees(head);
        if (bodyByte!=Mth.packDegrees(fake.getYRot()) || tiltByte!=Mth.packDegrees(fake.getXRot()))
            owner.connection.send(new ClientboundMoveEntityPacket.Rot(fake.getId(),bodyByte,tiltByte,true));
        if (headByte!=Mth.packDegrees(fake.getYHeadRot()))
            owner.connection.send(new ClientboundRotateHeadPacket(fake,headByte));
        fake.setYRot(body);
        fake.setXRot(tilt);
        fake.setYHeadRot(head);
    }
}
