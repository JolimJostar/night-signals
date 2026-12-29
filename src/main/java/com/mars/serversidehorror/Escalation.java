package com.mars.serversidehorror;

import java.util.function.BooleanSupplier;
import net.minecraft.commands.CommandSourceStack;

import static com.mars.serversidehorror.EventCause.NATURAL;
import static com.mars.serversidehorror.EventCause.FOLLOW_UP;
import static com.mars.serversidehorror.EventCause.PREVIEW;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;

/** Delayed pairs and the single overlapping gaze cue. Followers never open another pair. */
final class Escalation {
    private static final EventId[] FOLLOWERS = ALL.stream().filter(EventId::follows).toArray(EventId[]::new);
    private final EventRuntime runtime;
    private EventId first;
    private EventRun pending, preview;
    private EventRun stare, guided;
    private CommandSourceStack gazeTester;
    private int countdown, grace, waiting;

    Escalation(EventRuntime runtime) { this.runtime = runtime; }
    boolean available() { return grace == 0 && first == null; }
    int graceTicks() { return grace; }

    // Explicit previews can run in the manual-only preset. Both self commands
    // must be permitted, and the Watcher is checked again at the actual cue.
    boolean previewGaze(EventRun run, CommandSourceStack source, BooleanSupplier start) {
        if (first != null) return run.fail("Stop active effects first.");
        String blocked = runtime.blocked(WATCHER, EventCause.MANUAL);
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
            if (ticks == 0 || first != null || (gazeTester == null && !Settings.current().escalation.enabled())) return;
            var cause = stare.manual() ? EventCause.MANUAL : FOLLOW_UP;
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
            if (run.cause == NATURAL) started(run.id);
            else if (run.cause == FOLLOW_UP || run.cause == PREVIEW && run.id == JUMPSCARE)
                finish(run.id, true);
        } else if ((run.phase() == CANCELLED || run.phase() == EXPIRED) && pending == run) {
            finish(first, false);
        }
    }

    void started(EventId id) {
        if (!available()) return;
        var config = Settings.current().escalation;
        if (!config.enabled() || !id.rule().startsEscalation()) {
            quiet(id);
            return;
        }
        first = id;
        countdown = config.minDelayTicks() + runtime.random().nextInt(config.maxDelayTicks() - config.minDelayTicks() + 1);
    }

    private void quiet(EventId id) {
        var config = Settings.current().escalation;
        if (config.graceEnabled() && id.rule().personalGrace()) grace = config.graceSeconds() * 20;
    }

    private void finish(EventId id, boolean succeeded) {
        var test = preview;
        preview = pending = null;
        first = null;
        countdown = waiting = 0;
        if (test != null) {
            if (succeeded) test.complete();
            else test.cancel("Preview interrupted.");
        } else if (id != null) quiet(id);
    }

    boolean preview(EventRun run) {
        if (!available() || runtime.busy() || runtime.paused() || runtime.has(JUMPSCARE))
            return run.fail("Stop active effects first.");
        String blocked = runtime.blocked(JUMPSCARE, PREVIEW);
        if (blocked != null) return run.fail(blocked);
        if (!JUMPSCARE.options(Tuning.Scare.class).available()) return run.fail("No jumpscare output enabled.");
        var walk = runtime.request(STEPS, PREVIEW);
        if (!walk.accepted()) return run.fail(walk.message());
        first = STEPS;
        countdown = Settings.current().escalation.previewDelayTicks();
        preview = run;
        run.start();
        return run.success("Testing footsteps, then a jumpscare when the view is steady and clear.");
    }

    /** Returns true only when a fresh automatic roll is permitted this tick. */
    boolean tick() {
        if (grace > 0) { grace--; return false; }
        if (first == null) return true;
        if (preview != null && !preview.valid()) {
            if (pending != null) pending.cancel("Preview interrupted.");
            else finish(first, false);
            return false;
        }
        if (countdown > 0 && --countdown > 0) return false;
        if (++waiting > Settings.current().escalation.maxWaitTicks()) {
            if (pending != null) pending.expire("Follow-up timed out.");
            else finish(first, false);
            return false;
        }
        if (pending != null || runtime.busy()) return false;
        if (preview != null) {
            if (!tryFollow(JUMPSCARE, PREVIEW)) finish(first, false);
            return false;
        }
        // One draw from the eligible pool. If a physical requirement fails, retry without
        // replacement. A successful or queued request always consumes the only follow-up.
        var choices = new EventId[FOLLOWERS.length];
        int count = 0, total = 0;
        for (var id : FOLLOWERS) {
            if (first.sameEncounter(id) || runtime.blocked(id, FOLLOW_UP) != null) continue;
            choices[count++] = id;
            total += id.rule().followUpWeight();
        }
        while (count > 0) {
            int index = choose(choices, count, runtime.random().nextInt(total));
            var selected = choices[index];
            total -= selected.rule().followUpWeight();
            choices[index] = choices[--count];
            if (tryFollow(selected, FOLLOW_UP)) return false;
        }
        finish(first, false);
        return false;
    }

    static int choose(EventId[] choices, int count, int ticket) {
        for (int i = 0; i < count; i++)
            if ((ticket -= choices[i].rule().followUpWeight()) < 0) return i;
        throw new IllegalArgumentException("Follow-up ticket outside pool");
    }

    private boolean tryFollow(EventId id, EventCause source) {
        if (runtime.blocked(id, source) != null) return false;
        var result = runtime.request(id, source);
        if (result.queued()) pending = result;
        return result.accepted();
    }
}
