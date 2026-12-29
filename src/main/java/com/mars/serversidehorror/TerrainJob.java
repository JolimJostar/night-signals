package com.mars.serversidehorror;

/** A single module's resumable search. Expiry drops pending writes and leaves committed edits alone. */
abstract class TerrainJob extends SessionPart {
    EventRun run;
    BlockSearch search;
    private int age;

    final void begin(EventRun request, BlockSearch search) {
        if (run != null) throw new IllegalStateException("Terrain job already active");
        this.run = request;
        this.search = search;
        age = 0;
    }

    @Override final void tick() {
        if (run == null) return;
        if (run.valid()) {
            if (search != null && ++age > Settings.current().limits.scanTimeoutTicks())
                run.expire("Terrain search timed out.");
            else advance();
        }
        if (!run.live()) clear();
    }

    abstract void advance();

    void clear() {
        run = null;
        search = null;
    }

    @Override final void stop(boolean connected) { clear(); }
}
