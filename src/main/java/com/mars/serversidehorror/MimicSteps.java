package com.mars.serversidehorror;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.CommonClass.random;

/** A private copy of the player's server-side STEP rhythm. No simulated travelling entity. */
final class MimicSteps {
    enum Phase { IDLE, DELAYED, LEARNING, CLOSE, MATCHED, LAST_STEP, SHRIEK }
    private static final int DELAYED_TICKS = 300;
    private static final int INVESTIGATION_TICKS = 80;
    private static final int LOOK_TICKS = 6, SNAP_LOOK_TICKS = 3;
    private static final double SNAP_COS = Math.cos(Math.toRadians(30));
    private static final int STOP_TICKS = 2;
    private record Echo(int due, Vec3 direction) {}
    private final ServerPlayer player;
    private final ArrayDeque<Echo> pending = new ArrayDeque<>();
    private Phase phase = Phase.IDLE;
    private int age, closeAt, matchAt, lagHalfTicks, carry, stillTicks, quietUntil, due;
    private boolean step, lookCounted;
    private Vec3 last;
    private double farthest;
    private Vec3 stride, heard, previousView;
    private int observation, requiredTicks, snapUntil;
    private int heardAt, firstLook;

    MimicSteps(ServerPlayer player) { this.player = player; }
    boolean active() { return phase != Phase.IDLE; }
    Phase phase() { return phase; }

    boolean start() {
        if (active() || Footsteps.busy(player)) return false;
        phase = Phase.DELAYED;
        age = quietUntil = stillTicks = carry = 0;
        closeAt = DELAYED_TICKS + 150 + random.nextInt(51);
        matchAt = closeAt + 100 + random.nextInt(51);
        last = player.position();
        heard = stride = null;
        previousView = player.getLookAngle().normalize();
        firstLook = snapUntil = -1;
        observation = 0;
        step = lookCounted = false;
        pending.clear();
        return true;
    }

    // Multiple movement packets in the same server tick represent one beat.
    void stepped() { if (active()) step = true; }

    private void end() {
        phase = Phase.IDLE;
        pending.clear();
        step = false;
    }

    private void copy(Vec3 delta) {
        if (stride == null) {
            lagHalfTicks = 7 + random.nextInt(6);
            pending.clear();
        }
        double d = delta.horizontalDistance();
        stride = new Vec3(delta.x/d,0,delta.z/d);
        // Replay the actual intervals. Reduce both the lag and the mistakes as it learns.
        double remaining = Math.clamp((closeAt-age)/(double)(closeAt-DELAYED_TICKS),0,1);
        int halfTicks = phase == Phase.MATCHED ? 0 : 1 + (int)Math.round((lagHalfTicks-1)*remaining);
        if (remaining > 0) {
            double roll = random.nextDouble();
            if (roll < .02*remaining) return;
            if (roll < .06*remaining) halfTicks = Math.max(1,halfTicks + (random.nextBoolean() ? 2 : -2));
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
        if (age < DELAYED_TICKS) return 7.0 - 2.0*age/DELAYED_TICKS;
        if (age < closeAt) return 5.0 - 2.5*(age-DELAYED_TICKS)/(closeAt-DELAYED_TICKS);
        if (age < matchAt) return 2.5 - (double)(age-closeAt)/(matchAt-closeAt);
        return 1.5;
    }

    private boolean footfall(Vec3 point) {
        var floor = Footsteps.ground(player,BlockPos.containing(point));
        if (floor == null) return false;
        var type = player.level().getBlockState(floor).getSoundType();
        heard = new Vec3(point.x,floor.getY()+1.5,point.z);
        heardAt = age;
        farthest = heard.subtract(last).horizontalDistance();
        PlayerEvents.sound(player,heard.x,heard.y,heard.z,type.getStepSound(),SoundSource.BLOCKS,
                type.getVolume()*1.35f,type.getPitch());
        return true;
    }

    private void freeze() {
        quietUntil = age + 20 + random.nextInt(31);
        pending.clear();
        stride = null;
    }

    boolean suspicious() {
        return firstLook >= 0 && age-firstLook <= INVESTIGATION_TICKS;
    }

    private boolean observed(boolean facing, boolean clear) {
        // A wall breaks a partial look, but only turning away can re-arm a counted one.
        if (!facing) lookCounted = false;
        if (!clear || !facing || lookCounted) {
            observation = 0;
            return false;
        }
        if (observation == 0) requiredTicks = age <= snapUntil ? SNAP_LOOK_TICKS : LOOK_TICKS;
        if (++observation < requiredTicks) return false;
        lookCounted = true;
        return true;
    }

    private void investigate() {
        // Unit vectors include pitch and handle crossing the yaw seam at +/-180 degrees.
        Vec3 view = player.getLookAngle().normalize();
        Vec3 previous = previousView;
        previousView = view;
        if (heard == null || age-heardAt > INVESTIGATION_TICKS) {
            observation = 0;
            lookCounted = false;
            snapUntil = -1;
            return;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 target = heard.subtract(eye).normalize();
        double alignment = view.dot(target);
        boolean facing = alignment > .85;
        boolean clear = player.level().clip(new ClipContext(eye,heard,ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE,player)).getType() == HitResult.Type.MISS;
        // Allow two settling ticks after a snap toward the source, never through cover.
        if (!clear) snapUntil = -1;
        else if (previous.dot(view) <= SNAP_COS)
            snapUntil = alignment > previous.dot(target) ? age+2 : -1;
        boolean turned = observed(facing,clear);
        double distance = heard.subtract(last).horizontalDistance();
        if (!clear) {
            // Do not bank movement toward a sound on the other side of a wall.
            farthest = distance;
            return;
        }
        farthest = Math.max(farthest,distance);
        double approach = farthest-distance;
        if (approach >= 1.5 || (turned && suspicious())) {
            // Keep the original 45:20 weighting of the two remaining outcomes.
            if (random.nextInt(13) < 9) { end(); return; }
            freeze();
            quietUntil = age + 50 + random.nextInt(51);
            heard = null;
            firstLook = -1;
            lookCounted = false;
            observation = 0;
        } else if (turned) {
            firstLook = age;
            freeze();
        }
    }

    private void stopped() {
        if (stride == null) return;
        int when = age - stillTicks + 2 + random.nextInt(4);
        if (phase == Phase.MATCHED) {
            pending.clear();
            phase = Phase.LAST_STEP;
            due = when;
            if (age >= due) lastStep();
        } else {
            Vec3 tail = stride;
            freeze();
            pending.add(new Echo(when,tail));
        }
    }

    private void lastStep() {
        // Take one last half-block toward the listener. At a ledge try a shorter offset.
        if (footfall(last.subtract(stride)) || footfall(last.subtract(stride.scale(0.5)))
                || (heard != null && footfall(heard)) || footfall(last)) {
            phase = Phase.SHRIEK;
            due = age + 2 + random.nextInt(2); // 2.5 ticks on average
        } else end();
    }

    void tick() {
        if (!active()) return;
        Vec3 pos = player.position(), delta = pos.subtract(last);
        last = pos;
        if (delta.lengthSqr() > 9) { end(); return; }
        boolean beat = step;
        step = false;
        if (phase == Phase.SHRIEK) {
            if (age++ >= due) {
                PlayerEvents.sound(player,heard.x,heard.y,heard.z,SoundEvents.SCULK_SHRIEKER_SHRIEK,SoundSource.AMBIENT,1f,1f);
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
                if (age >= due) lastStep();
                age++;
                return;
            }
        }
        if (age == DELAYED_TICKS) phase = Phase.LEARNING;
        if (age == closeAt) phase = Phase.CLOSE;
        if (age == matchAt) {
            phase = Phase.MATCHED;
            // An existing pause must not count as the stop after synchronization.
            if (!moving) stride = null;
        }
        if (phase != Phase.MATCHED) investigate();
        if (!active()) return;
        if (!grounded) {
            stride = null;
            stillTicks = 0;
        } else if (moving) {
            stillTicks = 0;
            if (beat && age >= quietUntil) copy(delta);
        } else if (++stillTicks == STOP_TICKS) {
            // Ignore brief gaps in movement packets.
            stopped();
        }
        if ((stillTicks == 0 || stillTicks >= STOP_TICKS) && !pending.isEmpty() && pending.getFirst().due <= age) {
            Vec3 direction = pending.removeFirst().direction;
            footfall(last.subtract(direction.scale(distanceBehind())));
        }
        age++;
    }
}
