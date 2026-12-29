package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Charge cheap block visits separately from expensive lines of sight, for each viewer and the server. */
final class ScanBudget {
    private static long epoch;
    private static int serverUsed, serverRays, watchers;
    private long lastEpoch;
    private int used, rays;

    static void beginTick() {
        epoch++;
        serverUsed = serverRays = watchers = 0;
    }

    static boolean watcher() {
        if (watchers >= Settings.current().limits.watcherSearchesPerTick()) return false;
        watchers++;
        return true;
    }

    static boolean available() {
        var limits = Settings.current().limits;
        return serverUsed < limits.scanBlocksPerServerTick() && serverRays < limits.scanRaysPerServerTick();
    }

    private void sync() {
        if (lastEpoch != epoch) {
            lastEpoch = epoch;
            used = rays = 0;
        }
    }

    boolean canTrace(int count) {
        sync();
        var limits = Settings.current().limits;
        return rays + count <= limits.scanRaysPerTick() && serverRays + count <= limits.scanRaysPerServerTick();
    }

    boolean visible(ServerPlayer viewer, BlockPos target) {
        chargeRay();
        return CommonClass.canSeeBlock(viewer, target);
    }

    void chargeRay() {
        if (!canTrace(1)) throw new IllegalStateException("Declare the visitor's maximum ray cost");
        rays++;
        serverRays++;
    }

    static int totalRays() { return serverRays; }
    int rays() { return lastEpoch == epoch ? rays : 0; }

    boolean take() { return reserve(1) != 0; }

    /** Charge a contiguous slice at once. A visitor can release an unused tail on early exit. */
    int reserve(int requested) {
        sync();
        var limits = Settings.current().limits;
        int count = Math.max(0, Math.min(requested, Math.min(limits.scanBlocksPerTick() - used,
                limits.scanBlocksPerServerTick() - serverUsed)));
        used += count;
        serverUsed += count;
        return count;
    }

    void release(int unexamined) {
        used -= unexamined;
        serverUsed -= unexamined;
    }

    static int total() { return serverUsed; }
    int used() { return lastEpoch == epoch ? used : 0; }

    static boolean radius(int min, int max) {
        return min >= 0 && max >= min && max <= Settings.current().limits.maxRadius();
    }
}
