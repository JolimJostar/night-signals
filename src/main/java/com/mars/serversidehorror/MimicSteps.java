package com.mars.serversidehorror;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A private copy of the player's server-side STEP rhythm. No simulated travelling entity. */
final class MimicSteps extends SessionPart {
    enum Phase { IDLE, DELAYED, LEARNING, CLOSE, MATCHED, LAST_STEP, SHRIEK }
    static final SessionKey<MimicSteps> KEY = new SessionKey<>(MimicSteps::new);
    private Tuning.Mimic options;
    private double snapCos;
    private EventRun run;
    private net.minecraft.util.RandomSource random;
    private record Echo(int due, Vec3 direction) {}
    private final ServerPlayer player;
    private final ArrayDeque<Echo> pending = new ArrayDeque<>();
    private Phase phase = Phase.IDLE;
    private int age, closeAt, matchAt, lagHalfTicks, carry, stillTicks, quietUntil, due;
    private boolean step, tracking;
    private Vec3 last;
    private double farthest;
    private Vec3 stride, heard, previousView;
    private int observation, requiredTicks, snapUntil;
    private int heardAt;

    MimicSteps(ServerPlayer player) { this.player = player; }
    boolean active() { return phase != Phase.IDLE; }
    Phase phase() { return phase; }

    static boolean request(EventRun run) { return KEY.of(run.player).start(run); }

    private boolean start(EventRun request) {
        if (active()) return request.fail("Footsteps already active.");
        run = request;
        random = request.random;
        options = run.id.options(Tuning.Mimic.class);
        snapCos = Math.cos(Math.toRadians(options.snapDegrees()));
        phase = Phase.DELAYED;
        age = quietUntil = stillTicks = carry = 0;
        closeAt = options.delayedTicks() + options.learning().roll(random::nextInt);
        matchAt = closeAt + options.close().roll(random::nextInt);
        last = player.position();
        heard = stride = null;
        previousView = player.getLookAngle().normalize();
        snapUntil = -1;
        observation = 0;
        step = tracking = false;
        pending.clear();
        run.start();
        return run.success("Walk or sprint to hear your steps echoed.");
    }

    // Multiple movement packets in the same server tick represent one beat.
    void stepped() { if (active()) step = true; }

    private void end() {
        phase = Phase.IDLE;
        pending.clear();
        step = false;
        if (run.live()) run.complete();
        run = null;
    }

    private void copy(Vec3 delta) {
        if (stride == null) {
            lagHalfTicks = options.lagHalfTicks().roll(random::nextInt);
            pending.clear();
        }
        double d = delta.horizontalDistance();
        stride = new Vec3(delta.x/d,0,delta.z/d);
        // Replay the actual intervals. Reduce both the lag and the mistakes as it learns.
        int learning = closeAt - options.delayedTicks();
        double remaining = learning == 0 ? (age < closeAt ? 1 : 0)
                : Math.clamp((closeAt - age) / (double)learning, 0, 1);
        int halfTicks = phase == Phase.MATCHED ? 0 : 1 + (int)Math.round((lagHalfTicks-1)*remaining);
        if (remaining > 0) {
            double roll = random.nextDouble();
            if (roll < options.skipProbability() * remaining) return;
            if (roll < (options.skipProbability() + options.jitterProbability()) * remaining)
                halfTicks = Math.max(1, halfTicks + (random.nextBoolean() ? 2 : -2));
        }
        // Carry half ticks across steps, so near-sync alternates between zero and one tick.
        int when = age + (halfTicks + carry) / 2;
        carry = (halfTicks + carry) % 2;
        if (!pending.isEmpty()) when = Math.max(when,pending.getLast().due+1);
        pending.addLast(new Echo(when,stride));
    }

    // Interpolate over this encounter's actual phase lengths. Measure from the
    // listener at playback so sprinting during the echo delay cannot widen the gap.
    private double distanceBehind() {
        if (age < options.delayedTicks()) return interpolate(options.initialDistance(), options.learningDistance(), 0, options.delayedTicks());
        if (age < closeAt) return interpolate(options.learningDistance(), options.closeDistance(), options.delayedTicks(), closeAt);
        if (age < matchAt) return interpolate(options.closeDistance(), options.matchedDistance(), closeAt, matchAt);
        return options.matchedDistance();
    }

    private double interpolate(double first, double last, int start, int end) {
        return first + (last - first) * (age - start) / (end - start);
    }

    private boolean footfall(Vec3 point) {
        var floor = StepAudio.ground(player,BlockPos.containing(point));
        if (floor == null) return false;
        var type = player.level().getBlockState(floor).getSoundType();
        Vec3 sound = new Vec3(point.x,floor.getY()+1.5,point.z);
        // Reversing direction produces new steps behind the listener. Keep the one being investigated.
        if (!tracking || phase == Phase.LAST_STEP) {
            heard = sound;
            heardAt = age;
            farthest = heard.subtract(last).horizontalDistance();
        }
        PrivateSound.sound(player,sound.x,sound.y,sound.z,type.getStepSound(),SoundSource.BLOCKS,
                type.getVolume()*options.volume(), type.getPitch() * options.pitch());
        return true;
    }

    private void investigate(Vec3 delta) {
        tracking = false;
        // Unit vectors include pitch and handle crossing the yaw seam at +/-180 degrees.
        Vec3 view = player.getLookAngle().normalize();
        Vec3 previous = previousView;
        previousView = view;
        if (heard == null || age-heardAt > options.investigateTicks()) {
            observation = 0;
            snapUntil = -1;
            return;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 target = heard.subtract(eye).normalize();
        double alignment = view.dot(target);
        boolean facing = alignment > options.lookAlignment();
        boolean clear = player.level().clip(new ClipContext(eye,heard,ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE,player)).getType() == HitResult.Type.MISS;
        // Allow a settling interval after a snap toward the source, never through cover.
        if (!clear) snapUntil = -1;
        else if (previous.dot(view) <= snapCos)
            snapUntil = alignment > previous.dot(target) ? age + options.snapSettleTicks() : -1;
        if (!clear || !facing) observation = 0;
        else {
            if (observation == 0) requiredTicks = age <= snapUntil ? options.snapTicks() : options.lookTicks();
            observation++;
        }
        Vec3 offset = heard.subtract(last).horizontal();
        double distance = offset.horizontalDistance();
        if (!clear) {
            // Do not bank movement toward a sound on the other side of a wall.
            farthest = distance;
            return;
        }
        // At full sync the gap equals the default approach. Count crossing the spot between ticks.
        double travel = delta.horizontalDistanceSqr();
        double fraction = travel == 0 ? 0 : Math.clamp(-offset.dot(delta) / travel, 0, 1);
        double nearest = fraction == 0 ? distance : offset.add(delta.scale(fraction)).horizontalDistance();
        double approach = farthest-nearest;
        farthest = Math.max(farthest,distance);
        tracking = observation > 0 || farthest-distance > 1e-7;
        if (approach + 1e-7 >= options.approach() || (observation > 0 && observation >= requiredTicks)) {
            run.discover();
            end();
        }
    }

    private void stopped() {
        if (stride == null) return;
        int when = age - stillTicks + 1 + options.stopDelay().roll(random::nextInt);
        if (phase == Phase.MATCHED) {
            pending.clear();
            phase = Phase.LAST_STEP;
            due = when;
            if (age >= due && observation == 0) lastStep();
        } else {
            Vec3 tail = stride;
            quietUntil = age + options.freeze().roll(random::nextInt);
            pending.clear();
            stride = null;
            if (options.lastStep()) pending.add(new Echo(when,tail));
        }
    }

    private void lastStep() {
        // Take one last half-block toward the listener. At a ledge try a shorter offset.
        if (!options.lastStep() && heard != null || options.lastStep() && (footfall(last.subtract(stride)) || footfall(last.subtract(stride.scale(0.5)))
                || (heard != null && footfall(heard)) || footfall(last))) {
            if (!options.shriek()) { end(); return; }
            phase = Phase.SHRIEK;
            due = age + options.shriekDelay().roll(random::nextInt);
        } else end();
    }

    @Override void tick() {
        if (!active()) return;
        if (!run.valid()) { end(); return; }
        if (age >= options.timeoutTicks()) {
            run.expire("Mimic timed out.");
            end();
            return;
        }
        Vec3 pos = player.position(), delta = pos.subtract(last);
        last = pos;
        if (delta.lengthSqr() > 9) { run.cancel("Viewer moved away."); end(); return; }
        boolean beat = step;
        step = false;
        investigate(delta);
        if (!active()) return;
        if (phase == Phase.SHRIEK) {
            if (age++ >= due && observation == 0) {
                PrivateSound.sound(player,heard.x,heard.y,heard.z,SoundEvents.SCULK_SHRIEKER_SHRIEK,SoundSource.AMBIENT,options.shriekVolume(),options.shriekPitch());
                end();
            }
            return;
        }
        boolean grounded = player.onGround() && !player.isPassenger() && !player.isInWater()
                && !player.isSteppingCarefully() && !player.isSpectator() && !player.getAbilities().flying;
        boolean moving = delta.horizontalDistanceSqr() > 1e-8;
        if (phase == Phase.LAST_STEP) {
            if (!grounded || moving) {
                phase = Phase.MATCHED;
            } else {
                if (age >= due && observation == 0) lastStep();
                age++;
                return;
            }
        }
        if (age == options.delayedTicks()) phase = Phase.LEARNING;
        if (age == closeAt) phase = Phase.CLOSE;
        if (age == matchAt) {
            phase = Phase.MATCHED;
            // An existing pause must not count as the stop after synchronization.
            if (!moving) stride = null;
        }
        if (!grounded) {
            stride = null;
            stillTicks = 0;
        } else if (moving) {
            stillTicks = 0;
            if (beat && age >= quietUntil) copy(delta);
        } else if (++stillTicks == options.stopTicks()) {
            // Ignore brief gaps in movement packets.
            stopped();
        }
        if ((stillTicks == 0 || stillTicks >= options.stopTicks()) && !pending.isEmpty() && pending.getFirst().due <= age) {
            Vec3 direction = pending.removeFirst().direction;
            footfall(last.subtract(direction.scale(distanceBehind())));
        }
        age++;
    }
}
