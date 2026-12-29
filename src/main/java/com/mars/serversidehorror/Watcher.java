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
    private static final int COLUMNS = 96;
    private static final int FOCUS_TICKS = 6, REACTION_TICKS = 10;
    private static final double FOCUS_COS = Math.cos(Math.toRadians(15));
    private int remaining = 600 + random.nextInt(601);
    private int focus, reaction;
    static final int MIN_SPAWN=20, SPAWN_RADIUS=50, VERTICAL_RANGE=15;
    private static final int FLIGHT_RADIUS=12;
    // Favor entrances just outside the sustained-gaze cone. A lone pillar
    // straight ahead is still usable because the first packet is concealed.
    private static final double PREFERRED_ANGLE=18;

    static boolean inFocus(Vec3 look,Vec3 offset) {
        return look.dot(offset)>=FOCUS_COS*offset.length();
    }

    private WatcherEscape escape;
    WatcherReveal reveal;
    PlayerTeam team;

    private static final int COVER_RADIUS = 3, ROUTE_CHECKS = 12;
    private record Candidate(BlockPos feet,double score,boolean corner) {}

    // Keep the most relevant corners across the whole disk. Stopping after
    // the first 96 in coordinate order favored one side of dense forests.
    private static HashSet<BlockPos> corners(ServerPlayer owner,int max) {
        var level=owner.level();
        var here=owner.blockPosition();
        var result=new HashSet<BlockPos>();
        var forward=Vec3.directionFromRotation(0,owner.getYRot());
        var cursor=new BlockPos.MutableBlockPos();
        int r=Math.min(max,SPAWN_RADIUS)+1;
        for (int x=-r;x<=r;x++) for (int z=-r;z<=r;z++) {
            if (x*x+z*z>(r+1)*(r+1)) continue;
            // Read each loaded column once. Only test wall edges at floors
            // with two empty blocks above, including caves and upper ledges.
            cursor.setWithOffset(here,x,0,z);
            var chunk=level.getChunkSource().getChunkNow(cursor.getX()>>4,cursor.getZ()>>4);
            if (chunk==null) continue;
            int air=0;
            for (int dy=VERTICAL_RANGE+1;dy>=-VERTICAL_RANGE-1;dy--) {
                cursor.setY(here.getY()+dy);
                var floor=chunk.getBlockState(cursor);
                if (floor.isAir()) { air++; continue; }
                int gap=air;
                air=0;
                if (gap<2 || !floor.isFaceSturdy(level,cursor,Direction.UP)) continue;
                var feet=cursor.above();
                for (var side:Direction.Plane.HORIZONTAL) {
                    var wall=feet.relative(side);
                    if (!level.isLoaded(wall) || !level.getBlockState(wall).isSolidRender()
                            || !level.getBlockState(wall.above()).isSolidRender()) continue;
                    if (clearSide(level,wall.relative(side.getClockWise()))
                            || clearSide(level,wall.relative(side.getCounterClockWise()))) {
                        var column=feet.atY(here.getY());
                        result.add(column);
                        result.add(column.relative(side.getClockWise()));
                        result.add(column.relative(side.getCounterClockWise()));
                    }
                }
            }
        }
        if (result.size()>COLUMNS) {
            var ranked=new ArrayList<Candidate>();
            for (var pos:result) {
                var delta=Vec3.atBottomCenterOf(pos).subtract(owner.position());
                double distance=delta.horizontalDistance();
                double score=distance<MIN_SPAWN || distance>max ? -1000 :
                        -angleError(forward.dot(delta)/distance);
                ranked.add(new Candidate(pos,score,true));
            }
            ranked.sort(ORDER);
            result.clear();
            for (int i=0;i<COLUMNS;i++) result.add(ranked.get(i).feet);
        }
        return result;
    }

    private static final Comparator<Candidate> ORDER=Comparator.comparingDouble(Candidate::score)
            .reversed().thenComparing(Candidate::feet);

    private static double angleError(double cosine) {
        return Math.abs(Math.toDegrees(Math.acos(Mth.clamp(cosine,-1.0,1.0)))-PREFERRED_ANGLE);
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
        return find(owner,radius,null);
    }

    static Site find(ServerPlayer owner,int radius,WatcherReveal.Kind requested) {
        ServerLevel level = owner.level();
        int max = Math.min(radius,64);
        if (max < MIN_SPAWN) return Site.rejected("The search radius must be at least 20 blocks.");
        Vec3 origin = owner.position(), eye = owner.getEyePosition();
        Vec3 look=owner.getLookAngle();
        var kind=requested!=null ? requested : WatcherReveal.roll(random.nextInt(10));
        var candidates = new ArrayList<Candidate>();
        var edges = corners(owner,max);
        var sampled = new HashSet<>(edges);
        // A repeatable fan supplements actual wall edges on uneven terrain.
        // Eight staggered rings, with more bearings near the crosshair.
        for (int ring=0;ring<8;ring++) for (int slot=0;slot<12;slot++) {
            double side=slot%2==0 ? 1 : -1;
            double angle=switch (slot/2) {
                case 0 -> 0;
                case 1 -> PREFERRED_ANGLE;
                case 2 -> 36;
                case 3 -> 68;
                case 4 -> 118;
                default -> 180;
            };
            double bearing=Math.toRadians(owner.getYRot()+side*(angle+(ring%3-1)*5));
            double distance=MIN_SPAWN+(max-MIN_SPAWN)*(ring+0.5)/8;
            BlockPos center = BlockPos.containing(origin.x-Math.sin(bearing)*distance,origin.y,
                    origin.z+Math.cos(bearing)*distance);
            sampled.add(center);
        }
        boolean close=false, loaded=false, standingRoom=false, obscured=false;
        for (BlockPos center:sampled) {
            Vec3 delta = Vec3.atBottomCenterOf(center).subtract(origin);
            double horizontal = delta.horizontalDistance();
            if (horizontal < MIN_SPAWN || horizontal > max) {
                if (horizontal<MIN_SPAWN && edges.contains(center)) close=true;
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
                if (range<MIN_SPAWN || range>max) {
                    if (range<MIN_SPAWN && edges.contains(center)) close=true;
                    continue;
                }
                standingRoom=true;
                if (level.clip(new ClipContext(eye,eyes,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,owner)).getType()!=HitResult.Type.MISS) {
                    if (edges.contains(center)) obscured=true;
                    continue;
                }
                if (!nearCover(level,feet)) continue;
                double score=0.4*atmosphere(level,feet)-0.15*Math.abs(26-range)
                        -angleError(look.dot(sight)/range);
                candidates.add(new Candidate(feet,score,edges.contains(center)));
            }
        }
        // Bound pathfinding per spawn. Replan at flight time as the player or
        // terrain may have moved since this check.
        candidates.sort(ORDER);
        var path = new WatcherPath(owner);
        WatcherReveal.Plan fallback=null;
        double bestScore=Double.NEGATIVE_INFINITY;
        int corners=0,other=0;
        for (var spot:candidates) {
            // Do not trade a near-aim step for a crossing far off screen.
            if (requested==null && fallback!=null && spot.score<bestScore-6) break;
            if ((spot.corner ? corners++ : other++)>=ROUTE_CHECKS) continue;
            var plan=WatcherReveal.plan(owner,path,spot.feet,max,kind);
            if (plan==null) continue;
            if (plan.kind()==kind) return Site.found(plan);
            if (fallback==null) {
                bestScore=spot.score;
                fallback=plan;
            }
        }
        if (fallback!=null) {
            if (requested!=null)
                return Site.rejected("A pass needs two hiding places on opposite sides of a walkable gap.");
            return Site.found(fallback);
        }
        if (!candidates.isEmpty()) return Site.rejected("No clear walk from full cover with a short escape route. Try a wider corner.");
        if (obscured) return Site.rejected("The view of the cover edge is blocked. Move where you can see the edge.");
        if (close) return Site.rejected("Nearby cover is too close. Move at least 20 blocks away.");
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
        if (fake.position().distanceToSqr(owner.position())<=FLIGHT_RADIUS*FLIGHT_RADIUS) return flee(owner,fake);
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
        if (visible && inFocus(owner.getLookAngle(),offset)) {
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
