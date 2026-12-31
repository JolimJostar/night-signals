package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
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
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;

/** A fake player seen by just one viewer. */
final class Watcher {
    private final WatcherOptions options;
    private final int lifetime;
    private int remaining, focus, reaction;
    private boolean shot;
    private int crossing = -1, glance, strides;

    void passing(int roll) {
        crossing = roll;
        reveal.passingSpeed = roll >= 55 && roll < 85 ? 5.6 : 3.4;
    }

    Watcher(WatcherOptions options, net.minecraft.util.RandomSource random) {
        this.options = options;
        lifetime = options.lifetime().roll(random::nextInt);
        remaining = lifetime;
    }

    static boolean inFocus(Vec3 look, Vec3 offset, WatcherOptions options) {
        return look.dot(offset) >= Math.cos(Math.toRadians(options.focusDegrees())) * offset.length();
    }

    private WatcherEscape escape;
    boolean silentRoute;
    WatcherReveal reveal;
    private PlayerTeam team;

    boolean noticed() { return focus >= options.focusTicks(); }
    boolean standing() { return reveal == null && escape == null; }

    void hideName(ServerPlayer owner, ServerPlayer fake) {
        var board = new Scoreboard();
        var team = board.addPlayerTeam("ns" + fake.getId());
        team.setNameTagVisibility(Team.Visibility.NEVER);
        board.addPlayerToTeam(fake.getScoreboardName(), team);
        this.team = team;
        owner.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, true));
    }

    void remove(ServerPlayer owner, ServerPlayer fake) {
        owner.connection.send(new ClientboundRemoveEntitiesPacket(fake.getId()));
        owner.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID())));
        if (team != null)
            owner.connection.send(ClientboundSetPlayerTeamPacket.createRemovePacket(team));
    }

    private static final int COVER_RADIUS = 3;
    private record Candidate(BlockPos feet,double score) {}

    // Per-viewer state. A failed search resumes in the next batch while a
    // change of viewpoint or command starts at the best candidates again.
    static final class Search {
        private record Recent(BlockPos start,BlockPos stand,long until) {}
        final WatcherPlacement placement;
        private final ArrayDeque<Recent> recent;

        Search() { this(WatcherPlacement.FOCUS, new ArrayDeque<>()); }

        private Search(WatcherPlacement placement, ArrayDeque<Recent> recent) {
            this.placement = placement;
            this.recent = recent;
        }

        // One-shot entrances share site history, never the ordinary request's paging cursor.
        Search directed(WatcherPlacement placement) { return new Search(placement, recent); }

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

        void failed(boolean more,int budget, int columnsPerSearch) {
            if (more) offset+=budget;
            else {
                offset=0;
                columns=moreColumns ? columns+columnsPerSearch : 0;
            }
        }

        void remember(WatcherReveal.Plan plan, long now, WatcherOptions options) {
            reset();
            if (options.rememberSites() == 0 || options.avoidRepeatTicks() == 0) return;
            while (recent.size() >= options.rememberSites()) recent.removeFirst();
            recent.addLast(new Recent(plan.start(), plan.stand(), now + options.avoidRepeatTicks()));
        }

        double penalty(BlockPos p) {
            for (var site:recent)
                if (site.start.distSqr(p)<=16 || site.stand.distSqr(p)<=16) return 22;
            return 0;
        }
    }

    // Keep the most relevant corners across the whole disk. Stopping after
    // the first 96 in coordinate order favored one side of dense forests.
    private static HashSet<BlockPos> corners(ServerPlayer owner,int max,Search search,List<BlockPos> doors,WatcherOptions options, WatcherTerrain terrain) {
        var result = terrain.collect(owner.blockPosition(), max + 1, options, doors);
        var forward = Vec3.directionFromRotation(0, owner.getYRot());
        if (result.size()>options.columns()) {
            var ranked=new ArrayList<Candidate>();
            for (var pos:result) {
                var column = Vec3.atBottomCenterOf(pos);
                double distance = column.subtract(owner.position()).horizontalDistance();
                double score=distance<options.minDistance() || distance>max ? -1000 :
                        -search.placement.columnPenalty(forward, owner.position(), column, options);
                if (!Double.isFinite(score)) continue;
                ranked.add(new Candidate(pos,score));
            }
            ranked.sort(ORDER);
            result.clear();
            if (search.columns>=ranked.size()) search.columns=0;
            int end=Math.min(ranked.size(),search.columns+options.columns());
            search.moreColumns=end<ranked.size();
            for (int i=search.columns;i<end;i++) result.add(ranked.get(i).feet);
        }
        return result;
    }

    private static final Comparator<Candidate> ORDER=Comparator.comparingDouble(Candidate::score)
            .reversed().thenComparing(Candidate::feet);

    private static double angleError(double cosine, WatcherOptions options) {
        return Math.abs(Math.toDegrees(Math.acos(Mth.clamp(cosine,-1.0,1.0)))-options.preferredDegrees());
    }

    // A failed search reports the most useful obstacle encountered in this
    // sample. Never scan again just for feedback or pick a different route.
    record Site(WatcherReveal.Plan plan,String reason) {
        static Site rejected(String reason) { return new Site(null,reason); }
        static Site found(WatcherReveal.Plan plan) { return new Site(plan,null); }
    }

    // Every trigger uses the same rules. These are possible *visible*
    // waypoints. Only a fully concealed start can become a spawn packet.
    static Site find(ServerPlayer owner, int radius, WatcherReveal.Kind requested, Search search, WatcherOptions options) {
        ServerLevel level = owner.level();
        int max = Math.min(radius,64);
        if (max < options.minDistance()) return Site.rejected(Text.pick("The search radius must be at least "+options.minDistance()+" blocks.", "Минимальный радиус поиска в блоках: " + options.minDistance() + "."));
        Vec3 origin = owner.position(), eye = owner.getEyePosition();
        var placement = search.placement;
        Vec3 look = placement.directed() ? Vec3.directionFromRotation(0, owner.getYRot()) : owner.getLookAngle();
        var random = PlayerEvents.random(owner);
        var kind=requested!=null ? requested : WatcherReveal.roll(options.reveals(), random);
        if (placement.directed() && kind != WatcherReveal.Kind.STEP && kind != WatcherReveal.Kind.PEEK)
            return Site.rejected("Reveal disabled.");
        if (kind == null) kind = WatcherReveal.Kind.DOOR;
        var candidates = new ArrayList<Candidate>();
        search.begin(owner,max,requested);
        var doors=new ArrayList<BlockPos>();
        // Include the fan's rounding margin and its neighboring cover in the snapshot.
        var terrain = new WatcherTerrain(level, owner.blockPosition(), max + COVER_RADIUS + 2);
        var edges = corners(owner, max, search, doors, options, terrain);
        var path=new WatcherPath(owner,options,!placement.directed());
        WatcherReveal.Plan doorway=null;
        if (!placement.directed() && options.doorEntrance() && !doors.isEmpty() && (requested==null || requested==WatcherReveal.Kind.DOOR)) {
            var ranked=new ArrayList<Candidate>();
            for (var door:doors) {
                var delta=Vec3.atCenterOf(door).subtract(eye);
                double distance=delta.length();
                if (distance<options.minDistance()-1 || distance>max+2) continue;
                ranked.add(new Candidate(door,-angleError(look.dot(delta)/distance, options)
                        -0.15*Math.abs(26-distance)-search.penalty(door)));
            }
            ranked.sort(ORDER);
            if (search.doorOffset>=ranked.size()) search.doorOffset=0;
            int end=Math.min(ranked.size(),search.doorOffset+options.routeChecks());
            for(int i=search.doorOffset;i<end && doorway==null;i++)
                doorway=WatcherDoors.entrance(owner,path,ranked.get(i).feet,max);
            search.doorOffset=end;
            if (doorway!=null && (kind==WatcherReveal.Kind.DOOR || CommonClass.chanceOneIn(random, options.doorOneIn()))) return Site.found(doorway);
        }
        if (kind==WatcherReveal.Kind.DOOR)
            return Site.rejected("Need a closed hand-openable door with a clear floor on both sides and cover beside it.");
        var sampled = new HashSet<>(edges);
        // A repeatable fan supplements actual wall edges on uneven terrain.
        double heading = owner.getYRot();
        if (placement.target() != null) {
            Vec3 offset = placement.target().subtract(origin);
            heading = Math.toDegrees(Math.atan2(-offset.x, offset.z));
        }
        for (int ring=0;ring<8;ring++) for (int slot=0;slot<12;slot++) {
            double bearing = Math.toRadians(heading + placement.bearing(slot,ring,options));
            double distance=options.minDistance()+(max-options.minDistance())*(ring+0.5)/8;
            BlockPos center = BlockPos.containing(origin.x-Math.sin(bearing)*distance,origin.y,
                    origin.z+Math.cos(bearing)*distance);
            sampled.add(center);
        }
        boolean close=false, loaded=false, standingRoom=false, obscured=false;
        for (BlockPos center:sampled) {
            Vec3 delta = Vec3.atBottomCenterOf(center).subtract(origin);
            double horizontal = delta.horizontalDistance();
            if (horizontal < options.minDistance() || horizontal > max) {
                if (horizontal<options.minDistance() && edges.contains(center)) close=true;
                continue;
            }
            if (options == WatcherOptions.PASSING && look.dot(delta) < horizontal*.55) continue;
            if (placement.directed() && !Double.isFinite(
                    placement.columnPenalty(look, origin, Vec3.atBottomCenterOf(center), options))) continue;
            // Include the sight ray and adjacent cover in the loaded-area check.
            BlockPos here = owner.blockPosition();
            if (!terrain.loadedTo(here, center, COVER_RADIUS)) continue;
            loaded=true;
            int top = terrain.top(center.getX(), center.getZ());
            for (int j=0;j<=2*options.verticalRange();j++) {
                int dy = (j+1)/2 * (j%2==0 ? 1 : -1);
                if (center.getY() + dy - 1 > top) continue;
                BlockPos feet = center.above(dy);
                if (!level.getWorldBorder().isWithinBounds(feet) || !level.isEmptyBlock(feet)
                        || !level.isEmptyBlock(feet.above())
                        || !level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(),Direction.UP)) continue;
                Vec3 eyes = Vec3.atBottomCenterOf(feet).add(0,1.62,0);
                Vec3 sight = eyes.subtract(eye);
                double range = sight.length();
                if (range<options.minDistance() || range>max) {
                    if (range<options.minDistance() && edges.contains(center)) close=true;
                    continue;
                }
                standingRoom=true;
                if (!terrain.nearCover(feet, COVER_RADIUS)) continue;
                double penalty = placement.penalty(look, sight, Vec3.atBottomCenterOf(feet), options);
                if (!Double.isFinite(penalty)) continue;
                if (level.clip(new ClipContext(eye,eyes,ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,owner)).getType()!=HitResult.Type.MISS) {
                    if (edges.contains(center)) obscured=true;
                    continue;
                }
                double score=0.4*atmosphere(level,feet)-0.15*Math.abs(26-range)
                        -penalty-search.penalty(feet);
                candidates.add(new Candidate(feet,score));
            }
        }
        // Bound pathfinding per spawn. Replan at flight time as the player or
        // terrain may have moved since this check.
        candidates.sort(ORDER);
        int budget=kind==WatcherReveal.Kind.PASS ? 4*options.routeChecks() : 2*options.routeChecks();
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
            if (plan==null || !placement.fits(plan, options)) continue;
            if (plan.kind()==kind) return Site.found(plan);
            if (fallback==null) {
                bestScore=spot.score;
                fallback=plan;
            }
        }
        if ((requested == null || placement.directed()) && fallback != null
                && WatcherReveal.enabled(fallback.kind(), options)) return Site.found(fallback);
        if (doorway!=null) return Site.found(doorway);
        search.failed(end<candidates.size(),budget,options.columns());
        if (fallback!=null && requested==WatcherReveal.Kind.PASS)
            return Site.rejected("A pass needs two hiding places on opposite sides of a walkable gap.");
        if (fallback!=null && requested==WatcherReveal.Kind.PEEK)
            return Site.rejected("No clear view of the eyes with one shoulder and torso still hidden.");
        if (!candidates.isEmpty()) return Site.rejected("No clear walk from full cover with a short escape route. Try a wider corner.");
        if (obscured) return Site.rejected("The view of the cover edge is blocked. Move where you can see the edge.");
        if (close) return Site.rejected(Text.pick("Nearby cover is too close. Move at least "+options.minDistance()+" blocks away.",
                    "Укрытие слишком близко. Отойдите хотя бы на " + options.minDistance() + " блоков."));
        if (!loaded) return Site.rejected("No loaded terrain in range. Move toward loaded ground.");
        if (!standingRoom) return Site.rejected("No solid floor with two clear blocks above it in range.");
        return Site.rejected(Text.pick("No usable opaque cover found within "+max+" blocks. Try a two-block pillar or wall corner.",
                    "В радиусе " + max + " блоков нет непрозрачного укрытия. Найдите столб высотой два блока или угол стены."));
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
        if (crossing >= 0) {
            if (++strides >= (escape != null ? 4 : crossing >= 55 && crossing < 85 ? 6 : 9) && glance == 0) {
                strides = 0;
                StepAudio.play(owner, fake.blockPosition().below(), fake.getX(),fake.getY(),fake.getZ(),.85f,1);
            }
            if (escape == null && (owner.distanceToSqr(fake)<144 || owner.level().players().stream().anyMatch(p ->
                    !p.isSpectator() && p.distanceToSqr(fake) < 144))) return flee(owner,fake);
            if (escape == null && crossing >= 85 && (glance > 0 || owner.hasLineOfSight(fake))) {
                if (glance == 0) { glance = 17; strides = 0; }
                aim(owner,fake);
                if (--glance == 0) { crossing = 0; strides = 0; }
                return false;
            }
        }
        if (escape!=null) return escape.tick();
        Vec3 offset = fake.getEyePosition().subtract(owner.getEyePosition());
        double distance = offset.length();
        if (distance>64) return true;
        if (!shot && fake.position().distanceToSqr(owner.position())<=options.flightRadius()*options.flightRadius()
                && (reveal==null || !reveal.finishDoorway())) return flee(owner,fake);
        if (reveal!=null) {
            var result=reveal.tick(owner,fake);
            if (result==WatcherReveal.Result.WALKING) return false;
            reveal=null;
            if (result==WatcherReveal.Result.FLEE) return flee(owner,fake);
            track(owner,fake,offset);
            return false;
        }
        if (reaction>0) return (shot || --reaction==0) && flee(owner,fake);
        if (!shot && --remaining<=0) {
            // A collision ray can hit glass or hide only the eyes. Let the
            // escape check the full silhouette for a watcher still in front.
            if (owner.getLookAngle().dot(offset)<0) return true;
            reaction=options.reactionTicks();
            return false;
        }
        boolean visible = owner.hasLineOfSight(fake);
        if (visible && inFocus(owner.getLookAngle(),offset,options)) {
            if (++focus>=options.focusTicks()) {
                if (shot) return flee(owner,fake);
                reaction=options.reactionTicks();
            }
        } else focus=0;
        if (shot && --remaining<=0) return true;
        if (visible && remaining%2==0 && !fake.isUsingItem()) track(owner,fake,offset);
        return false;
    }

    private boolean flee(ServerPlayer owner,ServerPlayer fake) {
        reveal=null;
        glance=0;
        escape=new WatcherEscape(owner,fake,options,!silentRoute);
        return escape.tick();
    }

    // Give the shooter its full lifetime after release. Keep any gaze already earned during aim.
    void bowReleased() {
        shot = true;
        remaining = lifetime;
    }

    void aim(ServerPlayer owner, ServerPlayer fake) {
        track(owner, fake, fake.getEyePosition().subtract(owner.getEyePosition()));
    }

    private void track(ServerPlayer owner, ServerPlayer fake, Vec3 offset) {
        float yaw = (float)Math.toDegrees(Math.atan2(offset.x,-offset.z));
        float pitch = (float)Math.toDegrees(Math.atan2(offset.y,offset.horizontalDistance()));
        boolean drawing = fake.isUsingItem();
        float head = Mth.approachDegrees(fake.getYHeadRot(),yaw,drawing ? 25 : 15);
        float tilt = Mth.approach(fake.getXRot(),pitch,10);
        // Turn the shoulders only when needed to stay within a natural neck angle.
        float twist = Mth.wrapDegrees(head-fake.getYRot());
        float body = drawing ? head : fake.getYRot()+twist-Mth.clamp(twist,-60f,60f);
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
