package com.mars.serversidehorror;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Per-viewer search cursor and site history. Only a single synchronous probe holds terrain. */
final class WatcherSearch {
    private static final int COVER_RADIUS = 3;
    private record Candidate(BlockPos feet, double score) {}

    private static final Comparator<Candidate> ORDER = Comparator.comparingDouble(Candidate::score)
            .reversed().thenComparing(Candidate::feet);

    private static double angleError(double cosine, WatcherOptions options) {
        return Math.abs(Math.toDegrees(Math.acos(Mth.clamp(cosine, -1.0, 1.0)))-options.preferredDegrees());
    }

    // A failed search reports the most useful obstacle encountered in this
    // sample. Never scan again just for feedback or pick a different route.
    record Site(WatcherReveal.Plan plan, String reason) {
        static Site rejected(String reason) { return new Site(null, reason); }
        static Site found(WatcherReveal.Plan plan) { return new Site(plan, null); }
    }

    private record Recent(BlockPos start, BlockPos stand, long until) {}
    final WatcherPlacement placement;
    private final ArrayDeque<Recent> recent;

    private Vec3 anchor, direction;
    private WatcherReveal.Kind mode;
    private int radius, columns, offset, doorOffset;
    private boolean moreColumns;

    WatcherSearch() { this(WatcherPlacement.FOCUS, new ArrayDeque<>()); }

    private WatcherSearch(WatcherPlacement placement, ArrayDeque<Recent> recent) {
        this.placement = placement;
        this.recent = recent;
    }

    // One-shot entrances share site history, never the ordinary request's paging cursor.
    WatcherSearch directed(WatcherPlacement placement) { return new WatcherSearch(placement, recent); }

    void begin(ServerPlayer owner, int max, WatcherReveal.Kind requested) {
        long now = owner.level().getGameTime();
        recent.removeIf(site -> now >= site.until);
        if (anchor == null || owner.position().distanceToSqr(anchor) > 0.25
                || direction.dot(owner.getLookAngle()) < 0.99985 || mode != requested || radius != max) {
            reset();
            anchor = owner.position();
            direction = owner.getLookAngle();
            radius = max;
            mode = requested;
        }
        moreColumns = false;
    }

    void reset() { columns = offset = doorOffset = 0; }

    private void failed(boolean more, int budget, int columnsPerSearch) {
        if (more) offset += budget;
        else {
            offset = 0;
            columns = moreColumns ? columns + columnsPerSearch : 0;
        }
    }

    void remember(WatcherReveal.Plan plan, long now, WatcherOptions options) {
        reset();
        if (options.rememberSites() == 0 || options.avoidRepeatTicks() == 0) return;
        while (recent.size() >= options.rememberSites()) recent.removeFirst();
        recent.addLast(new Recent(plan.start(), plan.stand(), now + options.avoidRepeatTicks()));
    }

    double penalty(BlockPos p) {
        for (var site : recent)
            if (site.start.distSqr(p) <= 16 || site.stand.distSqr(p) <= 16) return 22;
        return 0;
    }

    // Every trigger uses the same rules. These are possible *visible*
    // waypoints. Only a fully concealed start can become a spawn packet.
    Site find(ServerPlayer owner, int radius, WatcherReveal.Kind requested, WatcherOptions options) {
        int max = Math.min(radius, 64);
        if (max < options.minDistance()) return Site.rejected(Text.pick(
                "The search radius must be at least " + options.minDistance() + " blocks.",
                "Минимальный радиус поиска в блоках: " + options.minDistance() + "."));
        var random = PlayerEvents.random(owner);
        var kind = requested != null ? requested : WatcherReveal.roll(options.reveals(), random);
        if (placement.directed() && kind != WatcherReveal.Kind.STEP && kind != WatcherReveal.Kind.PEEK)
            return Site.rejected("Reveal disabled.");
        if (kind == null) kind = WatcherReveal.Kind.DOOR;
        begin(owner, max, requested);
        return new Probe(owner, max, requested, options).find(kind, random);
    }

    private final class Probe {
        private final ServerPlayer owner;
        private final ServerLevel level;
        private final WatcherOptions options;
        private final WatcherReveal.Kind requested;
        private final int max;
        private final Vec3 origin, eye, look;
        private final WatcherTerrain terrain;
        private final WatcherPath path;
        private final List<Candidate> candidates = new ArrayList<>();
        private boolean close, loaded, standingRoom, obscured;

        Probe(ServerPlayer owner, int max, WatcherReveal.Kind requested, WatcherOptions options) {
            this.owner = owner;
            this.max = max;
            this.requested = requested;
            this.options = options;
            level = owner.level();
            origin = owner.position();
            eye = owner.getEyePosition();
            look = placement.directed() ? Vec3.directionFromRotation(0, owner.getYRot()) : owner.getLookAngle();
            // Include the fan's rounding margin and its neighboring cover in the snapshot.
            terrain = new WatcherTerrain(level, owner.blockPosition(), max + COVER_RADIUS + 2);
            path = new WatcherPath(owner, options, !placement.directed());
        }

        Site find(WatcherReveal.Kind kind, RandomSource random) {
            boolean seekDoors = !placement.directed() && options.doorEntrance()
                    && (requested == null || requested == WatcherReveal.Kind.DOOR);
            var survey = terrain.collect(owner.blockPosition(), max + 1, options.verticalRange(), seekDoors);
            var edges = corners(survey.edges());
            var doorway = survey.doors().isEmpty() ? null : doorway(survey.doors());
            if (doorway != null && (kind == WatcherReveal.Kind.DOOR || Rolls.oneIn(random, options.doorOneIn())))
                return Site.found(doorway);
            if (kind == WatcherReveal.Kind.DOOR)
                return Site.rejected("Need a closed hand-openable door with a clear floor on both sides and cover beside it.");
            scan(edges);
            return choose(kind, doorway);
        }

        // Keep the most relevant corners across the whole disk. Stopping after
        // the first 96 in coordinate order favored one side of dense forests.
        private HashSet<BlockPos> corners(HashSet<BlockPos> result) {
            if (result.size() > options.columns()) {
                var forward = Vec3.directionFromRotation(0, owner.getYRot());
                var ranked = new ArrayList<Candidate>(result.size());
                for (var pos : result) {
                    var column = Vec3.atBottomCenterOf(pos);
                    double distance = column.subtract(origin).horizontalDistance();
                    double score = distance < options.minDistance() || distance > max ? -1000 :
                            -placement.columnPenalty(forward, origin, column, options);
                    if (!Double.isFinite(score)) continue;
                    ranked.add(new Candidate(pos, score));
                }
                ranked.sort(ORDER);
                result.clear();
                if (columns >= ranked.size()) columns = 0;
                int end = Math.min(ranked.size(), columns + options.columns());
                moreColumns = end < ranked.size();
                for (int i = columns; i < end; i++) result.add(ranked.get(i).feet);
            }
            return result;
        }

        private WatcherReveal.Plan doorway(List<BlockPos> doors) {
            WatcherReveal.Plan doorway = null;
            var ranked = new ArrayList<Candidate>(doors.size());
            for (var door : doors) {
                var delta = Vec3.atCenterOf(door).subtract(eye);
                double distance = delta.length();
                if (distance < options.minDistance()-1 || distance > max+2) continue;
                ranked.add(new Candidate(door, -angleError(look.dot(delta)/distance, options)
                        -0.15*Math.abs(26-distance)-penalty(door)));
            }
            ranked.sort(ORDER);
            if (doorOffset >= ranked.size()) doorOffset = 0;
            int end = Math.min(ranked.size(), doorOffset + options.routeChecks());
            for (int i = doorOffset; i < end && doorway == null; i++)
                doorway = WatcherDoors.entrance(owner, path, ranked.get(i).feet, max);
            doorOffset = end;
            return doorway;
        }

        private void scan(HashSet<BlockPos> edges) {
            var sampled = new HashSet<>(edges);
            // A repeatable fan supplements actual wall edges on uneven terrain.
            double heading = owner.getYRot();
            if (placement.target() != null) {
                Vec3 offset = placement.target().subtract(origin);
                heading = Math.toDegrees(Math.atan2(-offset.x, offset.z));
            }
            for (int ring = 0; ring < 8; ring++) for (int slot = 0; slot < 12; slot++) {
                double bearing = Math.toRadians(heading + placement.bearing(slot, ring, options));
                double distance = options.minDistance()+(max-options.minDistance())*(ring+0.5)/8;
                BlockPos center = BlockPos.containing(origin.x-Math.sin(bearing)*distance, origin.y,
                        origin.z+Math.cos(bearing)*distance);
                sampled.add(center);
            }
            var here = owner.blockPosition();
            for (BlockPos center : sampled) {
                Vec3 delta = Vec3.atBottomCenterOf(center).subtract(origin);
                double horizontal = delta.horizontalDistance();
                if (horizontal < options.minDistance() || horizontal > max) {
                    if (horizontal < options.minDistance() && edges.contains(center)) close = true;
                    continue;
                }
                if (options == WatcherOptions.PASSING && look.dot(delta) < horizontal*.55) continue;
                if (placement.directed() && !Double.isFinite(
                        placement.columnPenalty(look, origin, Vec3.atBottomCenterOf(center), options))) continue;
                // Include the sight ray and adjacent cover in the loaded-area check.
                if (!terrain.loadedTo(here, center, COVER_RADIUS)) continue;
                loaded = true;
                int top = terrain.top(center.getX(), center.getZ());
                for (int j = 0; j <= 2*options.verticalRange(); j++) {
                    int dy = (j+1)/2 * (j%2 == 0 ? 1 : -1);
                    if (center.getY() + dy - 1 > top) continue;
                    BlockPos feet = center.above(dy);
                    if (!terrain.canStand(feet)) continue;
                    var point = Vec3.atBottomCenterOf(feet);
                    Vec3 eyes = point.add(0, 1.62, 0);
                    Vec3 sight = eyes.subtract(eye);
                    double range = sight.length();
                    if (range < options.minDistance() || range > max) {
                        if (range < options.minDistance() && edges.contains(center)) close = true;
                        continue;
                    }
                    standingRoom = true;
                    if (!terrain.nearCover(feet, COVER_RADIUS)) continue;
                    double angle = placement.penalty(look, sight, point, options);
                    if (!Double.isFinite(angle)) continue;
                    if (level.clip(new ClipContext(eye, eyes, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, owner)).getType() != HitResult.Type.MISS) {
                        if (edges.contains(center)) obscured = true;
                        continue;
                    }
                    double score = 0.4*atmosphere(level, feet)-0.15*Math.abs(26-range)
                            - angle - penalty(feet);
                    candidates.add(new Candidate(feet, score));
                }
            }
        }

        private Site choose(WatcherReveal.Kind kind, WatcherReveal.Plan doorway) {
            // Bound pathfinding per spawn. Replan at flight time as the player or
            // terrain may have moved since this check.
            candidates.sort(ORDER);
            int budget = kind == WatcherReveal.Kind.PASS ? 4*options.routeChecks() : 2*options.routeChecks();
            if (offset >= candidates.size()) offset = 0;
            int end = Math.min(candidates.size(), offset+budget);
            WatcherReveal.Plan fallback = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int i = offset; i < end; i++) {
                var spot = candidates.get(i);
                // A natural pass can look farther afield, but avoid swapping
                // a near-aim entrance for one entirely behind the viewer.
                if (requested == null && fallback != null && spot.score < bestScore-16) break;
                var plan = WatcherReveal.plan(owner, path, spot.feet, max, kind);
                if (plan == null || !placement.fits(plan, options)) continue;
                if (plan.kind() == kind) return Site.found(plan);
                if (fallback == null) {
                    bestScore = spot.score;
                    fallback = plan;
                }
            }
            if ((requested == null || placement.directed()) && fallback != null
                    && WatcherReveal.enabled(fallback.kind(), options)) return Site.found(fallback);
            if (doorway != null) return Site.found(doorway);
            failed(end < candidates.size(), budget, options.columns());
            if (fallback != null && requested == WatcherReveal.Kind.PASS)
                return Site.rejected("A pass needs two hiding places on opposite sides of a walkable gap.");
            if (fallback != null && requested == WatcherReveal.Kind.PEEK)
                return Site.rejected("No clear view of the eyes with one shoulder and torso still hidden.");
            if (!candidates.isEmpty())
                return Site.rejected("No clear walk from full cover with a short escape route. Try a wider corner.");
            if (obscured) return Site.rejected("The view of the cover edge is blocked. Move where you can see the edge.");
            if (close) return Site.rejected(Text.pick("Nearby cover is too close. Move at least "+options.minDistance()+" blocks away.",
                        "Укрытие слишком близко. Отойдите хотя бы на " + options.minDistance() + " блоков."));
            if (!loaded) return Site.rejected("No loaded terrain in range. Move toward loaded ground.");
            if (!standingRoom) return Site.rejected("No solid floor with two clear blocks above it in range.");
            return Site.rejected(Text.pick("No usable opaque cover found within "+max+" blocks. Try a two-block pillar or wall corner.",
                        "В радиусе " + max + " блоков нет непрозрачного укрытия. Найдите столб высотой два блока или угол стены."));
        }
    }

    static double atmosphere(ServerLevel level, BlockPos feet) {
        var head = feet.above();
        int light = level.getMaxLocalRawBrightness(head);
        double score = (15-light)*0.4;
        for (var side : Direction.Plane.HORIZONTAL) {
            var neighbor = level.getBlockState(head.relative(side));
            if (neighbor.is(BlockTags.LOGS) || neighbor.is(BlockTags.LEAVES)) return score+6;
            if (neighbor.isSolidRender()) score = (15-light)*0.4+4;
        }
        return score;
    }
}
