package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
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
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Private ballistic shot. Never insert a projectile into the world or trigger blocks or other entities. */
final class AttackArrow {
    private final EventRun run;
    private final Arrow arrow;
    private final Mob shooter;
    private final boolean tipped;
    private int age;
    private MobEffectInstance applied;

    MobEffectInstance poison() { return applied; }

    static ItemStack poisonArrow() {
        var stack = new ItemStack(Items.TIPPED_ARROW);
        stack.set(DataComponents.POTION_CONTENTS, PotionContents.EMPTY.withEffectAdded(
                new MobEffectInstance(MobEffects.POISON, 100, 1)));
        stack.set(DataComponents.POTION_DURATION_SCALE, 1f);
        return stack;
    }

    static boolean clear(EventRun run, Vec3 from, Vec3 to) {
        var a = BlockPos.containing(from);
        var b = BlockPos.containing(to);
        var level = run.player.level();
        if (!run.scans.canTrace(1) || !CommonClass.loadedArea(level, Math.min(a.getX(), b.getX())-1,
                Math.min(a.getZ(), b.getZ())-1, Math.max(a.getX(), b.getX())+1, Math.max(a.getZ(), b.getZ())+1))
            return false;
        run.scans.chargeRay();
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, run.player)).getType() == HitResult.Type.MISS;
    }

    AttackArrow(EventRun run, Vec3 from, Mob shooter) {
        this.run = run;
        this.shooter = shooter;
        tipped = shooter == null;
        var p = run.player;
        var stack = tipped ? poisonArrow() : new ItemStack(Items.ARROW);
        arrow = new Arrow(p.level(), from.x, from.y, from.z, stack, null);
        // Aim once. Compensate for drag and gravity over the flight, never steer after release.
        var delta = p.getBoundingBox().getCenter().subtract(from);
        int ticks = Math.max(3, (int)Math.ceil(delta.length() / (tipped ? 2.8 : 1.6)));
        double travel = (1 - Math.pow(.99, ticks)) / .01;
        var velocity = delta.add(0, arrow.getGravity() * (ticks - travel) / .01, 0).scale(1 / travel);
        arrow.shoot(velocity.x, velocity.y, velocity.z, (float)velocity.length(), 0);
        StagedAttack.show(p, arrow);
        PrivateSound.sound(p, from.x, from.y, from.z, SoundEvents.ARROW_SHOOT, SoundSource.HOSTILE,
                tipped ? 2.2f : 1, 1);
    }

    boolean finished() {
        var p = run.player;
        var from = arrow.position();
        var v = arrow.getDeltaMovement();
        var to = from.add(v);
        var target = p.getBoundingBox().inflate(.12);
        var hit = target.contains(from) ? java.util.Optional.of(from) : target.clip(from, to);
        if (++age > 30 || !clear(run, from, hit.orElse(to))) return true;
        if (hit.isPresent()) {
            var source = p.damageSources().arrow(arrow, shooter);
            if (tipped ? StagedAttack.damage(p, source, 2, 2) : AttackWave.mayTarget(shooter, p) && p.hurtServer(p.level(), source, 4)) {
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
        arrow.setDeltaMovement(v.scale(.99).add(0, -arrow.getGravity(), 0));
        return false;
    }

    void remove() { run.player.connection.send(new ClientboundRemoveEntitiesPacket(arrow.getId())); }
}
