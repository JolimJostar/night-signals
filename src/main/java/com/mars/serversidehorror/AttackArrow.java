package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Private ballistic shot. Never insert a projectile into the world or trigger blocks or other entities. */
final class AttackArrow {
    final ServerPlayer player;
    private final ScanBudget scans;
    private final Arrow arrow;
    final Mob shooter;
    private final boolean tipped;
    private final int flightTicks;
    private double bend;
    private int age;
    private MobEffectInstance applied;

    MobEffectInstance poison() { return applied; }

    private static void show(ServerPlayer p, Entity entity) {
        p.connection.send(new ClientboundAddEntityPacket(entity.getId(), entity.getUUID(), entity.getX(),
                entity.getY(), entity.getZ(), entity.getXRot(), entity.getYRot(), entity.getType(), 0,
                entity.getDeltaMovement(), entity.getYHeadRot()));
        var data = entity.getEntityData().getNonDefaultValues();
        if (data != null) p.connection.send(new ClientboundSetEntityDataPacket(entity.getId(), data));
    }

    private static boolean damage(ServerPlayer p, DamageSource source, float power, float floor) {
        float available = Encounter.health(p) - floor;
        if (available <= .1f || p.damageCooldownTime > 10) return false;
        if (p.level().getDifficulty() == Difficulty.HARD) available /= 1.5f;
        // Vanilla handles blocking, protection, armor wear, absorption and hurt immunity.
        return p.hurtServer(p.level(), source, Math.min(power, available));
    }

    // Keep the horde's four-damage plain shot. Apply Power to base damage before scaling.
    static float bowDamage(ServerLevel level, ItemStack bow, LivingEntity target, DamageSource source, float speed) {
        float base = bow == null ? 2 : EnchantmentHelper.modifyDamage(level, bow, target, source, 2);
        return Mth.ceil(speed * base);
    }

    static ItemStack poisonArrow() {
        var stack = new ItemStack(Items.TIPPED_ARROW);
        stack.set(DataComponents.POTION_CONTENTS, PotionContents.EMPTY.withEffectAdded(
                new MobEffectInstance(MobEffects.POISON, 100, 1)));
        stack.set(DataComponents.POTION_DURATION_SCALE, 1f);
        return stack;
    }

    static boolean clear(EventRun run, Vec3 from, Vec3 to) {
        return clear(run.player, run.scans, from, to);
    }

    private static boolean clear(ServerPlayer player, ScanBudget scans, Vec3 from, Vec3 to) {
        var a = BlockPos.containing(from);
        var b = BlockPos.containing(to);
        var level = player.level();
        if (!scans.canTrace(1) || !CommonClass.loadedArea(level, Math.min(a.getX(), b.getX())-1,
                Math.min(a.getZ(), b.getZ())-1, Math.max(a.getX(), b.getX())+1, Math.max(a.getZ(), b.getZ())+1))
            return false;
        scans.chargeRay();
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
    }

    AttackArrow(EventRun run, Vec3 from, Mob shooter) {
        this(run.player, run.scans, from, shooter);
    }

    AttackArrow(ServerPlayer p, ScanBudget scans, Vec3 from, Mob shooter) {
        this.player = p;
        this.scans = scans;
        this.shooter = shooter;
        tipped = shooter == null;
        var stack = tipped ? poisonArrow() : new ItemStack(Items.ARROW);
        arrow = new Arrow(p.level(), from.x, from.y, from.z, stack,
                tipped || shooter.getMainHandItem().isEmpty() ? null : shooter.getMainHandItem());
        var delta = p.getBoundingBox().getCenter().subtract(from);
        flightTicks = Math.max(tipped ? 4 : 3, (int)Math.ceil(delta.length() / (tipped ? 2.3 : 1.6)));
        Vec3 velocity;
        if (tipped) {
            // Prefer the highest clear parabola. Flatten it under low ceilings.
            bend = Math.min(2.5, delta.horizontalDistance() * .08);
            while (bend > .1 && !clearArc(from, delta)) bend *= .5;
            if (bend <= .1) bend = 0;
            velocity = guidedVelocity(delta, flightTicks);
        } else {
            // Ordinary skeleton arrows keep their ballistic trajectory.
            double travel = (1 - Math.pow(.99, flightTicks)) / .01;
            velocity = delta.add(0, arrow.getGravity() * (flightTicks - travel) / .01, 0).scale(1 / travel);
        }
        arrow.shoot(velocity.x, velocity.y, velocity.z, (float)velocity.length(), 0);
        show(p, arrow);
        PrivateSound.sound(p, from.x, from.y, from.z, SoundEvents.ARROW_SHOOT, SoundSource.HOSTILE,
                tipped ? 2.2f : 1, 1);
    }

    private boolean clearArc(Vec3 origin, Vec3 delta) {
        var previous = origin;
        for (int i = 1; i <= flightTicks; i++) {
            double t = (double)i / flightTicks;
            var next = origin.add(delta.scale(t)).add(0, 4 * bend * t * (1 - t), 0);
            if (!clear(player, scans, previous, next)) return false;
            previous = next;
        }
        return true;
    }

    // Recompute the remaining arc to the live target. The final segment ends at its current center.
    private Vec3 guidedVelocity(Vec3 delta, int left) {
        return delta.scale(1.0 / left).add(0, 4 * bend * (left - 1) / (flightTicks * flightTicks), 0);
    }

    boolean finished() {
        var p = player;
        var from = arrow.position();
        if (tipped && age >= flightTicks) return true;
        var v = tipped ? guidedVelocity(p.getBoundingBox().getCenter().subtract(from), flightTicks - age)
                : arrow.getDeltaMovement();
        var to = from.add(v);
        var target = p.getBoundingBox().inflate(.12);
        var hit = target.contains(from) ? java.util.Optional.of(from) : target.clip(from, to);
        if (++age > 30 || !clear(player, scans, from, hit.orElse(to))) return true;
        if (tipped) {
            arrow.setDeltaMovement(v);
            p.connection.send(new ClientboundSetEntityMotionPacket(arrow));
        }
        if (hit.isPresent()) {
            var source = p.damageSources().arrow(arrow, shooter);
            if (tipped ? damage(p, source, 2, 2) : p.hurtServer(p.level(), source,
                    bowDamage(p.level(), arrow.getWeaponItem(), p, source, 2))) {
                PrivateSound.sound(p, p.blockPosition(), SoundEvents.ARROW_HIT_PLAYER, SoundSource.HOSTILE, 1, 1);
                if (tipped) {
                    var stack = arrow.getPickupItemStackOrigin();
                    var contents = stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
                    boolean clean = !p.hasEffect(MobEffects.POISON);
                    contents.forEachEffect(effect -> {
                        if (p.addEffect(effect, arrow) && clean) applied = effect;
                    }, stack.getOrDefault(DataComponents.POTION_DURATION_SCALE, 1f));
                }
            }
            return true;
        }
        arrow.setPos(to);
        if (!tipped) arrow.setDeltaMovement(v.scale(.99).add(0, -arrow.getGravity(), 0));
        return false;
    }

    Level level() { return arrow.level(); }

    void remove() { player.connection.send(new ClientboundRemoveEntitiesPacket(arrow.getId())); }
}
