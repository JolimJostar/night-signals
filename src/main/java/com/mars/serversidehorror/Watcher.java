package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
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
    static final int FLIGHT_RADIUS=12, SPAWN_RADIUS=40;
    private Vec3 lastOwnerPosition;

    Watcher(ServerPlayer owner) {
        lastOwnerPosition=owner.position();
    }

    // Compare the viewer's travel, not the camera or the watcher's own motion.
    private boolean threatened(ServerPlayer owner,ServerPlayer fake) {
        Vec3 now=owner.position(), travel=now.subtract(lastOwnerPosition);
        lastOwnerPosition=now;
        Vec3 toward=fake.position().subtract(now);
        if (toward.lengthSqr()<=FLIGHT_RADIUS*FLIGHT_RADIUS) return true;
        if (!owner.isSprinting() || travel.horizontalDistanceSqr()<1e-4) return false;
        double dot=travel.x*toward.x+travel.z*toward.z;
        // Forward sprint including a diagonal approach (45 degrees each side).
        return dot>0 && 2*dot*dot>=travel.horizontalDistanceSqr()*toward.horizontalDistanceSqr();
    }

    private WatcherEscape escape;
    WatcherReveal reveal;
    PlayerTeam team;

    private static final int COVER_RADIUS = 3, ROUTE_CHECKS = 12;
    private record Candidate(BlockPos feet,double score,boolean corner) {}

    // Find the open sides of actual pillars and wall ends. Random bearings
    // alone easily miss a single column, especially at the outer radius.
    private static HashSet<BlockPos> corners(ServerPlayer owner,int max) {
        var level=owner.level();
        var here=owner.blockPosition();
        var result=new HashSet<BlockPos>();
        var wall=new BlockPos.MutableBlockPos();
        int r=Math.min(max,40)+1;
        for (int x=-r;x<=r;x++) for (int z=-r;z<=r;z++) {
            if (x*x+z*z>(r+1)*(r+1)) continue;
            wall.setWithOffset(here,x,0,z);
            if (!level.isLoaded(wall) || !level.getBlockState(wall).isSolidRender()
                    || !level.getBlockState(wall.above()).isSolidRender()) continue;
            for (var side:Direction.Plane.HORIZONTAL) {
                var feet=wall.relative(side);
                if (!level.isLoaded(feet) || !level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())) continue;
                var a=wall.relative(side.getClockWise());
                var b=wall.relative(side.getCounterClockWise());
                if (clearSide(level,a) || clearSide(level,b)) {
                    result.add(feet);
                    result.add(feet.relative(side.getClockWise()));
                    result.add(feet.relative(side.getCounterClockWise()));
                }
            }
            if (result.size()>=COLUMNS) return result;
        }
        return result;
    }

    private static boolean clearSide(ServerLevel level,BlockPos p) {
        return level.isLoaded(p) && WatcherPath.clear(level,p) && WatcherPath.clear(level,p.above());
    }

    // A failed search reports the most useful obstacle encountered in this
    // sample. Never scan again just for feedback or pick a different route.
    record Site(WatcherReveal.Plan plan,String reason) {
        static Site rejected(String reason) { return new Site(null,reason); }
        static Site found(WatcherReveal.Plan plan) { return new Site(plan,null); }
    }

    // Every trigger uses the same rules. These are possible *visible*
    // waypoints. Only a fully concealed start can become a spawn packet.
    static Site find(ServerPlayer owner, int radius) {
        ServerLevel level = owner.level();
        int max = Math.min(radius,64);
        if (max <= FLIGHT_RADIUS) return Site.rejected("The search radius must exceed 12 blocks.");
        double min = FLIGHT_RADIUS;
        Vec3 origin = owner.position(), eye = owner.getEyePosition();
        Vec3 forward = Vec3.directionFromRotation(0,owner.getYRot());
        var kind=WatcherReveal.roll(random.nextInt(10));
        var candidates = new ArrayList<Candidate>();
        var edges = corners(owner,max);
        var sampled = new HashSet<>(edges);
        for (int i=0;i<COLUMNS;i++) {
            // Sample both sides, including straight back for narrow tunnels.
            double angle = i%12==0 ? 180 : 40+random.nextDouble()*140;
            double bearing = Math.toRadians(owner.getYRot()+(i%2==0 ? angle : -angle));
            double distance = min+(max-min)*((i/12)+random.nextDouble())/8;
            BlockPos center = BlockPos.containing(origin.x-Math.sin(bearing)*distance,origin.y,
                    origin.z+Math.cos(bearing)*distance);
            sampled.add(center);
        }
        boolean close=false, aimed=false, loaded=false, standingRoom=false, obscured=false;
        for (BlockPos center:sampled) {
            Vec3 delta = Vec3.atBottomCenterOf(center).subtract(origin);
            double horizontal = delta.horizontalDistance();
            if (horizontal < min || horizontal > max) {
                if (horizontal<min && edges.contains(center)) close=true;
                continue;
            }
            double direction = forward.dot(delta)/horizontal;
            if (direction>0.85) {
                if (edges.contains(center)) aimed=true;
                continue;
            }
            // Include the sight ray and adjacent cover in the loaded-area check.
            BlockPos here = owner.blockPosition();
            if (!level.hasChunksAt(Math.min(here.getX(),center.getX())-COVER_RADIUS,Math.min(here.getZ(),center.getZ())-COVER_RADIUS,
                    Math.max(here.getX(),center.getX())+COVER_RADIUS,Math.max(here.getZ(),center.getZ())+COVER_RADIUS)) continue;
            loaded=true;
            for (int j=0;j<=2*VERTICAL_RANGE;j++) {
                int dy = (j+1)/2 * (j%2==0 ? 1 : -1);
                BlockPos feet = center.above(dy);
                if (!level.getWorldBorder().isWithinBounds(feet) || !level.isEmptyBlock(feet)
                        || !level.isEmptyBlock(feet.above())
                        || !level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(),Direction.UP)) continue;
                Vec3 eyes = Vec3.atBottomCenterOf(feet).add(0,1.62,0);
                Vec3 sight = eyes.subtract(eye);
                double range = sight.length();
                if (range<=FLIGHT_RADIUS || range>max) {
                    if (range<=FLIGHT_RADIUS && edges.contains(center)) close=true;
                    continue;
                }
                standingRoom=true;
                if (!WatcherReveal.offAim(owner,Vec3.atBottomCenterOf(feet))) {
                    if (edges.contains(center)) aimed=true;
                    continue;
                }
                if (level.clip(new ClipContext(eye,eyes,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,owner)).getType()!=HitResult.Type.MISS) {
                    if (edges.contains(center)) obscured=true;
                    continue;
                }
                if (!nearCover(level,feet)) continue;
                // Favor the periphery, then dim spots and short walking routes.
                double score=atmosphere(level,feet)-0.5*Math.abs(Math.min(18,max*0.75)-range)
                        -16*Math.abs(direction-0.57)+random.nextDouble()*3;
                candidates.add(new Candidate(feet,score,dy==0 && edges.contains(center)));
                break;
            }
        }
        // Bound pathfinding per spawn. Replan at flight time as the player or
        // terrain may have moved since this check.
        candidates.sort(Comparator.comparingDouble(Candidate::score).reversed());
        var path = new WatcherPath(owner);
        WatcherReveal.Plan fallback=null;
        int corners=0,other=0;
        for (var spot:candidates) {
            if ((spot.corner ? corners++ : other++)>=ROUTE_CHECKS) continue;
            var plan=WatcherReveal.plan(owner,path,spot.feet,max,kind);
            if (plan==null) continue;
            if (plan.kind()==kind) return Site.found(plan);
            if (fallback==null) fallback=plan;
        }
        if (fallback!=null) return Site.found(fallback);
        if (!candidates.isEmpty()) return Site.rejected("No clear walk from full cover with a short escape route. Try a wider corner.");
        if (aimed) return Site.rejected("Cover is too close to the crosshair. Turn about 55 degrees away from it.");
        if (obscured) return Site.rejected("The view of the cover edge is blocked. Move where you can see the edge.");
        if (close) return Site.rejected("Nearby cover is too close. Move more than 12 blocks away.");
        if (!loaded) return Site.rejected("No loaded terrain in range. Move toward loaded ground.");
        if (!standingRoom) return Site.rejected("No solid floor with two clear blocks above it in range.");
        return Site.rejected("No usable opaque cover found within "+max+" blocks. Try a two-block pillar or wall corner.");
    }

    private static boolean nearCover(ServerLevel level,BlockPos feet) {
        var probe=new BlockPos.MutableBlockPos();
        for (int x=-COVER_RADIUS;x<=COVER_RADIUS;x++) for (int z=-COVER_RADIUS;z<=COVER_RADIUS;z++) {
            probe.setWithOffset(feet,x,1,z);
            if (level.getBlockState(probe).isSolidRender()) return true;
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
        if (threatened(owner,fake)) return flee(owner,fake);
        if (reveal!=null) {
            var result=reveal.tick(owner,fake);
            if (result==WatcherReveal.Result.WALKING) return false;
            reveal=null;
            if (result==WatcherReveal.Result.FLEE) return flee(owner,fake);
            track(owner,fake,offset);
            return false;
        }
        if (reaction>0) return --reaction==0 && flee(owner,fake);
        if (--remaining<=0) {
            // A collision ray can hit glass or hide only the eyes. Let the
            // escape check the full silhouette for a watcher still in front.
            if (owner.getLookAngle().dot(offset)<0) return true;
            reaction=REACTION_TICKS;
            return false;
        }
        boolean visible = owner.hasLineOfSight(fake);
        if (visible && owner.getLookAngle().dot(offset) >= FOCUS_COS*distance) {
            if (++focus>=FOCUS_TICKS) reaction=REACTION_TICKS;
        } else focus=0;
        if (visible && remaining%2==0) track(owner,fake,offset);
        return false;
    }

    private boolean flee(ServerPlayer owner,ServerPlayer fake) {
        reveal=null;
        escape=new WatcherEscape(owner,fake);
        return escape.tick();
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
