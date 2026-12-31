package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A private sprint. Each drop lies on a distinct stride, even with all 43 slots filled. */
record MimicRun(Vec3 start, List<Vec3> steps, List<Vec3> loot) {
    static MimicRun plan(EventRun run, int stacks) {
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
            var path = new MimicRun(start, new ArrayList<>(), new ArrayList<>());
            path.trace(p.position(), forward, across, stacks, run.random.nextDouble() * .2 - .1);
            if (path.loot.size() == stacks && path.clear(run)) return path;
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

    private void trace(Vec3 origin, Vec3 forward, Vec3 across, int stacks, double bend) {
        // The approach takes at most 12 ticks. The five turns allow 42 more strides.
        Vec3 first = origin.add(across.scale(1.4)).add(forward.scale(1.25));
        int approach = (int)Math.ceil(start.distanceTo(first) / .28);
        for (int i = 1; i <= approach; i++) steps.add(start.lerp(first, (double)i / approach));
        if (stacks == 0) return;
        int firstDrop = steps.size() - 1;
        loot.add(steps.getLast());
        if (stacks >= 2) leg(origin.add(across.scale(-1.05)).add(forward.scale(1.55 + bend)), 11);
        if (stacks >= 3) leg(origin.add(across.scale(-1.7)).add(forward.scale(2.8)), 6);
        if (stacks >= 4) leg(origin.add(across.scale(.3)).add(forward.scale(2.35 - bend)), 8);
        if (stacks >= 5) leg(origin.add(across.scale(1.7)).add(forward.scale(3.05)), 6);
        if (stacks >= 6) leg(origin.add(across.scale(-.85)).add(forward.scale(3.6)), 11);
        int span = steps.size() - 1 - firstDrop;
        if (stacks > span + 1) return;
        for (int i = 1; i < stacks; i++)
            loot.add(steps.get(firstDrop + i * span / (stacks - 1)));
    }

    private void leg(Vec3 end, int strides) {
        var from = steps.getLast();
        for (int i = 1; i <= strides; i++) steps.add(from.lerp(end, (double)i / strides));
    }

    static boolean clear(EventRun run, Vec3 from, Vec3 to) {
        var level = run.player.level();
        var pos = BlockPos.containing(to);
        var box = new AABB(from.x-.3, from.y, from.z-.3, from.x+.3, from.y+1.8, from.z+.3)
                .expandTowards(to.subtract(from));
        return run.scans.take() && level.isLoaded(pos) && level.getWorldBorder().isWithinBounds(box)
                && MimicDeath.floor(level, pos.below()) && level.getFluidState(pos).isEmpty()
                && level.noCollision(run.player, box);
    }

    static float yaw(Vec3 delta) {
        return (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
    }
}
