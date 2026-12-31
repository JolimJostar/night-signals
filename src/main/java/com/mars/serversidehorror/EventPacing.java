package com.mars.serversidehorror;

import java.util.function.BooleanSupplier;
import net.minecraft.commands.CommandSourceStack;

import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;

/** Per-viewer quiet time and the single Watcher cue during Following Gaze. */
final class EventPacing {
    private final EventRuntime runtime;
    private EventRun stare, guided;
    private CommandSourceStack gazeTester;
    private int grace;

    EventPacing(EventRuntime runtime) { this.runtime = runtime; }
    boolean available() { return graceTicks() == 0; }
    int graceTicks() { return runtime.maze == null ? grace : runtime.maze.grace; }

    // Explicit previews can run in the manual-only preset. Both self commands
    // must be permitted, and the Watcher is checked again at the actual cue.
    boolean previewGaze(EventRun run, CommandSourceStack source, BooleanSupplier start) {
        String blocked = runtime.blocked(WATCHER, MANUAL);
        if (blocked != null) return run.fail(blocked);
        if (!start.getAsBoolean()) return false;
        gazeTester = source;
        return true;
    }

    // Stare pauses ordinary pacing. Check its cue after all session parts have
    // advanced so new and pre-existing watcher sessions follow the same timing.
    void overlap() {
        if (stare == null) return;
        if (guided == null) {
            int ticks = EventCatalog.gazeWindow(runtime.player);
            if (ticks == 0 || (gazeTester == null && !Settings.current().pacing.gazeWatcher())) return;
            var cause = stare.manual() ? MANUAL : GAZE;
            if (gazeTester == null && runtime.blocked(WATCHER, cause) != null) return;
            var attempt = runtime.request(EventCatalog.gazeWatcher(ticks), cause);
            if (gazeTester != null) {
                if (!attempt.started()) gazeTester.sendFailure(Text.component(attempt.message()));
                gazeTester = null;
            }
            if (!attempt.started()) return;
            guided = attempt;
        }
        if (guided.live()) EventCatalog.updateGaze(guided);
    }

    void changed(EventRun run) {
        if (run == stare && !run.live()) {
            // Drop the link only. The apparition keeps its own lifetime and escape.
            stare = guided = null;
            gazeTester = null;
        }
        if (run.phase() == STARTED) {
            if (run.id == STARE) stare = run;
            var config = Settings.current().pacing;
            if (runtime.maze == null && run.cause == NATURAL && config.graceEnabled() && run.id.rule().personalGrace())
                grace = config.graceSeconds() * 20;
        }
    }

    void tick() {
        if (grace > 0) grace--;
    }
}
