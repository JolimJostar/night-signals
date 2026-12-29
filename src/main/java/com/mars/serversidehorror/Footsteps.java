package com.mars.serversidehorror;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;

import static com.mars.serversidehorror.EventId.STEPS;

/** The walk and its optional sprint belong to one viewer, one dimension and one request. */
public final class Footsteps extends SessionPart {
    static final SessionKey<Footsteps> KEY = new SessionKey<>(Footsteps::new);
    private final ServerPlayer player;
    private final ArrayDeque<BlockPos> walk = new ArrayDeque<>();
    private Tuning.Steps options;
    private EventRun run;
    private StepAudio.Sprint sprint;
    private int age, next, pause;
    private boolean heard;

    private Footsteps(ServerPlayer player) { this.player = player; }

    public static boolean busy(ServerPlayer player) {
        var current = KEY.find(player);
        return current != null && current.run != null;
    }

    static boolean request(EventRun run) {
        return KEY.of(run.player).start(run);
    }

    private boolean start(EventRun request) {
        if (run != null) return request.fail("Footsteps already active.");
        var random = request.random;
        options = STEPS.options(Tuning.Steps.class);
        var origin = player.blockPosition();
        walk.clear();
        if (!options.walk() || options.volume() <= 0) {
            if (!options.sprint().allowed()) return request.fail("Both walk and sprint are disabled.");
            sprint = new StepAudio.Sprint(options.sprint());
            run = request;
            heard = true;
            age = next = 0;
            return run.start();
        }
        if (request.cause == EventCause.MANUAL || request.cause == EventCause.PREVIEW) {
            var direction = player.getDirection().getOpposite();
            for (int i = options.manualLength(); i > 0; i--) {
                var column = origin.relative(direction, i);
                if (StepAudio.ground(player, column) != null) walk.add(column);
            }
            if (walk.isEmpty() && StepAudio.ground(player, origin) != null) walk.add(origin);
        } else {
            int r = options.searchRadius();
            for (int attempt = 0; attempt < options.attempts() && walk.isEmpty(); attempt++) {
                var pos = origin.offset(random.nextInt(2*r+1)-r, 0, random.nextInt(2*r+1)-r);
                var direction = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                int length = options.length().roll(random::nextInt);
                int audible = 0;
                for (int i = 0; i < length; i++, pos = pos.relative(direction)) {
                    var floor = StepAudio.ground(player, pos);
                    if (pos.distSqr(origin) < 4 || floor == null) break;
                    walk.add(pos);
                    if (player.distanceToSqr(pos.getX()+0.5, floor.getY()+1, pos.getZ()+0.5) <= 64) audible++;
                }
                if (walk.size() < options.length().min() || audible < 2) walk.clear();
            }
        }
        if (walk.isEmpty()) return request.fail("Stand near solid ground and try again.");
        age = next = 0;
        pause = options.pause().roll(random::nextInt);
        heard = false;
        sprint = null;
        run = request;
        return run.start();
    }

    @Override void tick() {
        if (run == null) return;
        if (!run.valid() || advance()) {
            if (run.live()) run.complete();
            walk.clear();
            sprint = null;
            run = null;
        }
    }

    private boolean advance() {
        int now = age++;
        if (now < next) return false;
        while (!walk.isEmpty()) {
            var floor = StepAudio.ground(player, walk.removeFirst());
            if (floor == null) continue;
            StepAudio.play(player, floor, floor.getX()+0.5, floor.getY()+1, floor.getZ()+0.5, options.volume(), options.pitch());
            heard = true;
            if (walk.isEmpty() && !options.sprint().allowed()) return true;
            next = now + (walk.isEmpty() ? pause : options.intervalTicks());
            return false;
        }
        if (!heard || !options.sprint().allowed()) return true;
        if (sprint == null) sprint = new StepAudio.Sprint(options.sprint());
        return sprint.advance(player);
    }
}
