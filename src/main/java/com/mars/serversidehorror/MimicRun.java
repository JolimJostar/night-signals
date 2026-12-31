package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Pass the shoulder, arc into view and slow to a stop. The route never depends on the loot. */
record MimicRun(Vec3 start, Vec3 forward, List<Vec3> steps, int sprintTicks) {
    static MimicRun plan(EventRun run) {
        var p = run.player;
        var forward = Vec3.directionFromRotation(0, p.getYRot());
        var side = new Vec3(-forward.z, 0, forward.x);
        int first = run.random.nextInt(4);
        for (int i = 0; i < 4; i++) {
            int approach = (first + i) % 4;
            var across = approach % 2 == 0 ? side : side.scale(-1);
            // Pass the shoulder on the way into view. Never fall back to a frontal hit.
            var start = p.position().add(approach < 2
                    ? across.scale(1.05).add(forward.scale(-1.95))
                    : across.scale(2.3).add(forward.scale(-.15)));
            if (!clear(run, start, start) || !p.level().noCollision(p,
                    p.getBoundingBox().expandTowards(start.subtract(p.position())))) continue;
            for (double depth : new double[]{2.65, 1.85}) {
                var shoulder = p.position().add(across.scale(1.05)).add(forward.scale(depth * .5));
                var bend = p.position().add(across.scale(.95)).add(forward.scale(depth));
                var end = p.position().add(across.scale(-.35)).add(forward.scale(depth));
                if (!run.scans.canTrace(1)) return null;
                run.scans.chargeRay();
                if (p.level().clip(new ClipContext(p.getEyePosition(), end.add(0, 1.62, 0),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) continue;
                var steps = new ArrayList<Vec3>();
                int sprint = (int)Math.ceil(start.distanceTo(shoulder) / .28);
                for (int n = 1; n <= sprint; n++) steps.add(start.lerp(shoulder, (double)n / sprint));
                // Ease out of the turn so the last stride is short.
                for (int n = 1; n <= 18; n++) {
                    double t = 1 - Math.pow(1 - n / 18.0, 1.5);
                    steps.add(shoulder.lerp(bend, t).lerp(bend.lerp(end, t), t));
                }
                var path = new MimicRun(start, forward, steps, sprint);
                if (path.clear(run)) return path;
            }
        }
        return null;
    }

    private boolean clear(EventRun run) {
        var from = start;
        for (var to : steps) {
            if (!clear(run, from, to)) return false;
            from = to;
        }
        return true;
    }

    static boolean clear(EventRun run, Vec3 from, Vec3 to) {
        var level = run.player.level();
        var pos = BlockPos.containing(to);
        var box = new AABB(from.x-.3, from.y, from.z-.3, from.x+.3, from.y+1.8, from.z+.3)
                .expandTowards(to.subtract(from));
        return run.scans.take() && level.isLoaded(pos) && level.getWorldBorder().isWithinBounds(box)
                && SafeFooting.floor(level, pos.below()) && level.getFluidState(pos).isEmpty()
                && level.noCollision(run.player, box);
    }

    static float yaw(Vec3 delta) {
        return (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
    }
}
