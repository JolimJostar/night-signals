package com.mars.serversidehorror;

import java.util.Objects;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Geometry of the visible entrance. Only the ordinary search ranks by the full camera angle. */
record WatcherPlacement(Mode mode, Vec3 target, int windowTicks) {
    enum Mode { FOCUS, PERIPHERAL, BEHIND, ANYWHERE, TARGETED }
    static final WatcherPlacement FOCUS = new WatcherPlacement(Mode.FOCUS, null, Integer.MAX_VALUE);

    WatcherPlacement {
        Objects.requireNonNull(mode);
        if ((mode == Mode.TARGETED) != (target != null) || windowTicks < 1)
            throw new IllegalArgumentException("Invalid watcher placement");
    }

    boolean directed() { return mode != Mode.FOCUS; }

    static WatcherPlacement behind(int ticks) {
        return new WatcherPlacement(Mode.BEHIND, null, ticks);
    }

    double columnPenalty(Vec3 forward, Vec3 origin, Vec3 column, WatcherOptions options) {
        // A column has no final elevation yet. Use the horizontal target distance.
        if (target != null) column = new Vec3(column.x, target.y, column.z);
        return penalty(forward, column.subtract(origin).multiply(1, 0, 1), column, options);
    }

    // Return infinity for a hard exclusion. Apply this before the column budget as well as
    // after sampling, so a dense forest near the crosshair cannot crowd out off-axis sites.
    double penalty(Vec3 forward, Vec3 delta, Vec3 feet, WatcherOptions options) {
        if (mode == Mode.ANYWHERE) return 0;
        if (mode == Mode.TARGETED) {
            double distance = feet.distanceTo(target);
            return distance <= 8 ? distance * 4 : Double.POSITIVE_INFINITY;
        }
        double cosine = forward.dot(delta) / (directed() ? delta.horizontalDistance() : delta.length());
        double angle = Math.toDegrees(Math.acos(Mth.clamp(cosine, -1, 1)));
        return switch (mode) {
            case FOCUS -> Math.abs(angle - options.preferredDegrees());
            case PERIPHERAL -> angle >= 60 && angle <= 100 ? Math.abs(angle - 80) : Double.POSITIVE_INFINITY;
            case BEHIND -> angle >= 100 && angle <= 160
                    ? Math.abs(angle - 120) * 0.5 + Math.max(0, delta.length() - 35) * 2 : Double.POSITIVE_INFINITY;
            default -> throw new AssertionError(mode);
        };
    }

    double bearing(int slot, int ring, WatcherOptions options) {
        int lane = slot / 2;
        int jitter = (ring % 3 - 1) * 5;
        double angle = switch (mode) {
            case FOCUS -> switch (lane) {
                case 0 -> 0;
                case 1 -> options.preferredDegrees();
                case 2 -> 36;
                case 3 -> 68;
                case 4 -> 118;
                default -> 180;
            };
            case BEHIND -> 105 + lane * 10;
            case PERIPHERAL -> 65 + lane * 6;
            case ANYWHERE -> 15 + lane * 30;
            case TARGETED -> lane * 4;
        };
        return (slot % 2 == 0 ? 1 : -1) * (angle + jitter);
    }

    // Leave at least half a second to see the reveal. Account for ramp-up and
    // rounding each waypoint to a whole tick. Peeks can stop earlier.
    boolean fits(WatcherReveal.Plan plan, WatcherOptions options) {
        if (windowTicks == Integer.MAX_VALUE) return true;
        int ticks = 12;
        var route = plan.route();
        for (int i = 1; i < route.size(); i++) {
            var a = route.get(i - 1);
            var b = route.get(i);
            double distance = Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
            ticks += (int)Math.ceil(distance / (plan.kind().speed * options.revealSpeed()));
        }
        return ticks <= windowTicks;
    }
}
