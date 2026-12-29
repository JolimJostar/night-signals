package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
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
    private record Candidate(BlockPos feet,double score) {}

    // Per-viewer state. A failed search resumes in the next batch while a
    // change of viewpoint or command starts at the best candidates again.
    static final class Search {
        private record Recent(BlockPos start,BlockPos stand,long until) {}
        private final ArrayDeque<Recent> recent=new ArrayDeque<>();
        private Vec3 origin,look;
        private WatcherReveal.Kind mode;
        private int radius,columns,offset,doorOffset;
        private boolean moreColumns;

        void begin(ServerPlayer owner,int max,WatcherReveal.Kind requested) {
            long now=owner.level().getGameTime();
            recent.removeIf(site -> now>=site.until);
            if (origin==null || owner.position().distanceToSqr(origin)>0.25
                    || look.dot(owner.getLookAngle())<0.99985 || mode!=requested || radius!=max) {
                reset();
                origin=owner.position();
                look=owner.getLookAngle();
                radius=max;
                mode=requested;
            }
            moreColumns=false;
        }

        void reset() { columns=offset=doorOffset=0; }

        void failed(boolean more,int budget) {
            if (more) offset+=budget;
            else {
                offset=0;
                columns=moreColumns ? columns+COLUMNS : 0;
            }
        }

        void remember(WatcherReveal.Plan plan,long now) {
            reset();
            if (recent.size()==4) recent.removeFirst();
            recent.addLast(new Recent(plan.start(),plan.stand(),now+120*20));
        }

        double penalty(BlockPos p) {
            for (var site:recent)
                if (site.start.distSqr(p)<=16 || site.stand.distSqr(p)<=16) return 22;
            return 0;
        }
    }

    // Keep the most relevant corners across the whole disk. Stopping after
    // the first 96 in coordinate order favored one side of dense forests.
    private static HashSet<BlockPos> corners(ServerPlayer owner,int max,Search search,List<BlockPos> doors) {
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
                if (floor.getBlock() instanceof DoorBlock && dy>=-VERTICAL_RANGE && dy<=VERTICAL_RANGE
                        && floor.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER
                        && !floor.getValue(DoorBlock.OPEN)) doors.add(cursor.immutable());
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
                ranked.add(new Candidate(pos,score));
            }
            ranked.sort(ORDER);
            result.clear();
            if (search.columns>=ranked.size()) search.columns=0;
            int end=Math.min(ranked.size(),search.columns+COLUMNS);
            search.moreColumns=end<ranked.size();
            for (int i=search.columns;i<end;i++) result.add(ranked.get(i).feet);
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
        var search=PlayerEvents.of(owner).watcherSearch;
        search.begin(owner,max,requested);
        var doors=new ArrayList<BlockPos>();
        var edges = corners(owner,max,search,doors);
        var path=new WatcherPath(owner);
        WatcherReveal.Plan doorway=null;
        if (!doors.isEmpty() && (requested==null || requested==WatcherReveal.Kind.DOOR)) {
            var ranked=new ArrayList<Candidate>();
            for (var door:doors) {
                var delta=Vec3.atCenterOf(door).subtract(eye);
                double distance=delta.length();
                if (distance<MIN_SPAWN-1 || distance>max+2) continue;
                ranked.add(new Candidate(door,-angleError(look.dot(delta)/distance)
                        -0.15*Math.abs(26-distance)-search.penalty(door)));
            }
            ranked.sort(ORDER);
            if (search.doorOffset>=ranked.size()) search.doorOffset=0;
            int end=Math.min(ranked.size(),search.doorOffset+ROUTE_CHECKS);
            for(int i=search.doorOffset;i<end && doorway==null;i++)
                doorway=WatcherDoors.entrance(owner,path,ranked.get(i).feet,max);
            search.doorOffset=end;
            if (doorway!=null && (requested!=null || random.nextInt(5)==0)) return Site.found(doorway);
        }
        if (requested==WatcherReveal.Kind.DOOR)
            return Site.rejected("Need a closed hand-openable door with a clear floor on both sides and cover beside it.");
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
                        -angleError(look.dot(sight)/range)-search.penalty(feet);
                candidates.add(new Candidate(feet,score));
            }
        }
        // Bound pathfinding per spawn. Replan at flight time as the player or
        // terrain may have moved since this check.
        candidates.sort(ORDER);
        int budget=kind==WatcherReveal.Kind.PASS ? 4*ROUTE_CHECKS : 2*ROUTE_CHECKS;
        if (search.offset>=candidates.size()) search.offset=0;
        int end=Math.min(candidates.size(),search.offset+budget);
        WatcherReveal.Plan fallback=null;
        double bestScore=Double.NEGATIVE_INFINITY;
        for (int i=search.offset;i<end;i++) {
            var spot=candidates.get(i);
            // A natural pass can look farther afield, but avoid swapping
            // a near-aim entrance for one entirely behind the viewer.
            if (requested==null && fallback!=null && spot.score<bestScore-16) break;
            var plan=WatcherReveal.plan(owner,path,spot.feet,max,kind);
            if (plan==null) continue;
            if (plan.kind()==kind) return Site.found(plan);
            if (fallback==null) {
                bestScore=spot.score;
                fallback=plan;
            }
        }
        if (requested==null && fallback!=null) return Site.found(fallback);
        if (doorway!=null) return Site.found(doorway);
        search.failed(end<candidates.size(),budget);
        if (fallback!=null && requested==WatcherReveal.Kind.PASS)
            return Site.rejected("A pass needs two hiding places on opposite sides of a walkable gap.");
        if (fallback!=null && requested==WatcherReveal.Kind.PEEK)
            return Site.rejected("No clear view of the eyes with one shoulder and torso still hidden.");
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
        if (fake.position().distanceToSqr(owner.position())<=FLIGHT_RADIUS*FLIGHT_RADIUS
                && (reveal==null || !reveal.finishDoorway())) return flee(owner,fake);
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
