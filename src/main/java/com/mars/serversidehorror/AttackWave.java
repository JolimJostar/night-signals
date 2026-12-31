package com.mars.serversidehorror;

import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import static net.minecraft.world.entity.EntityTypes.*;

/** Unregistered actors. Their AI, loot, reinforcements and block contacts never run in the shared world. */
final class AttackWave {
    private static final List<EntityType<?>> TYPES = List.of(HUSK, ZOMBIE, DROWNED, STRAY, PARCHED,
            BOGGED, SKELETON, SPIDER, WITHER_SKELETON, PIGLIN, ENDERMAN);
    private final List<Fighter> fighters = new ArrayList<>();
    private final List<AttackArrow> shots = new ArrayList<>();
    private final java.util.Set<Integer> seenArrows = new java.util.HashSet<>();
    private final EventRun run;
    private final ServerPlayer p;
    private final Vec3 origin;
    private int age;

    AttackWave(EventRun run) {
        this.run = run;
        p = run.player;
        origin = p.position();
    }

    // Estimate how many hits it takes to reach five hearts versus time to kill a 20 HP attacker.
    static int count(ServerPlayer p, int nearby) {
        var source = new DamageSource(p.damageSources().mobAttack(p).typeHolder(), p.position());
        float hit = CombatRules.getDamageAfterAbsorb(p, 4, source, p.getArmorValue(),
                (float)p.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        hit = CombatRules.getDamageAfterMagicAbsorb(hit, EnchantmentHelper.getDamageProtection(p.level(), p, source));
        var resist = p.getEffect(MobEffects.RESISTANCE);
        if (resist != null) hit *= Math.max(.2f, 1 - .2f * (resist.getAmplifier() + 1));
        var food = p.getFoodData();
        float recovery = 0;
        if (p.level().getGameRules().get(GameRules.NATURAL_HEALTH_REGENERATION) && food.getFoodLevel() >= 18)
            recovery = food.getFoodLevel() == 20 ? 2 + Math.min(8, food.getSaturationLevel()) : 2;
        if (p.hasEffect(MobEffects.REGENERATION)) recovery += 4;
        double hits = (StagedAttack.health(p) - 10 + recovery) / Math.max(.6f, hit);
        double dps = p.getAttributeValue(Attributes.ATTACK_DAMAGE) * p.getAttributeValue(Attributes.ATTACK_SPEED);
        if (p.getMainHandItem().is(Items.BOW) || p.getMainHandItem().is(Items.CROSSBOW)) dps = Math.max(9, dps);
        double pressure = hits / 3 + Math.min(2, dps / 8);
        if (p.getOffhandItem().is(Items.SHIELD)) pressure += .5;
        return Mth.clamp((int)Math.ceil(pressure) - nearby / 2, 1, 6);
    }

    boolean spawn() {
        var level = p.level();
        var nearby = new ArrayList<Monster>();
        level.getEntities(EntityTypeTest.forClass(Monster.class),
                p.getBoundingBox().inflate(14, 6, 14), Monster::isAlive, nearby, 8);
        boolean crowded = nearby.size() >= 3;
        if (!crowded && level.getMaxLocalRawBrightness(p.blockPosition()) > 7) return false;
        var types = new ArrayList<EntityType<?>>();
        var table = level.getChunkSource().getGenerator().getMobsAt(level, level.structureManager(),
                MobCategory.MONSTER, p.blockPosition()).unwrap();
        for (var type : TYPES) {
            if (table.stream().anyMatch(entry -> entry.value().type() == type)
                    || nearby.stream().anyMatch(m -> m.getType() == type)) types.add(type);
        }
        if (types.isEmpty()) return false;
        // Alternate a local melee type and a local archer before filling out the group.
        var melee = types.stream().filter(type -> !ranged(type)).toList();
        var bows = types.stream().filter(AttackWave::ranged).toList();
        int count = count(p, nearby.size());
        int side = run.random.nextBoolean() ? 1 : -1;
        int meleeIndex = 0, bowIndex = 0;
        for (int i = 0; i < count; i++) {
            var type = !bows.isEmpty() && (melee.isEmpty() || i % 3 == 1)
                    ? bows.get(bowIndex++ % bows.size()) : melee.get(meleeIndex++ % melee.size());
            if (!(type.create(level, EntitySpawnReason.EVENT) instanceof Mob mob)) continue;
            boolean bow = ranged(type);
            for (int n = 0; n < 12; n++) {
                if (!run.scans.take()) break;
                int angle = (i + n) % 2 == 0 ? side : -side;
                var dir = Vec3.directionFromRotation(0, p.getYRot() + angle * (92 + run.random.nextInt(89)));
                var pos = BlockPos.containing(origin.add(dir.scale((bow ? 6 : 3.5) + run.random.nextDouble() * 2)));
                if (!level.isLoaded(pos)) continue;
                pos = floor(pos);
                if (pos == null || !crowded && level.getMaxLocalRawBrightness(pos) > 7) continue;
                var start = Vec3.atBottomCenterOf(pos);
                if (start.subtract(origin).dot(Vec3.directionFromRotation(0, p.getYRot())) > 0) continue;
                mob.snapTo(start, yaw(origin.subtract(start)), 0);
                mob.setYHeadRot(mob.getYRot());
                if (!open(mob, Vec3.ZERO) || !AttackArrow.clear(run, mob.getEyePosition(), p.getEyePosition())) continue;
                fighters.add(new Fighter(mob, bow, 10 + i * 6));
                break;
            }
        }
        return !fighters.isEmpty();
    }

    private static boolean ranged(EntityType<?> type) {
        return type == SKELETON || type == STRAY || type == PARCHED || type == BOGGED;
    }

    private static float yaw(Vec3 delta) { return (float)Math.toDegrees(Math.atan2(-delta.x, delta.z)); }

    private BlockPos floor(BlockPos pos) {
        var level = p.level();
        if (level.getBlockState(pos).isCollisionShapeFullBlock(level, pos)) return pos.above();
        if (level.getBlockState(pos.below()).isCollisionShapeFullBlock(level, pos.below())) return pos;
        return level.getBlockState(pos.below(2)).isCollisionShapeFullBlock(level, pos.below(2)) ? pos.below() : null;
    }

    private Vec3 stride(Mob mob, Vec3 step) {
        var feet = BlockPos.containing(mob.position().add(step));
        if (!p.level().isLoaded(feet)) return null;
        var ground = floor(feet);
        if (ground == null) return null;
        int dy = ground.getY() - mob.blockPosition().getY();
        var move = step.add(0, dy, 0);
        if (open(mob, move)) return move;
        // The leading edge can reach the next stair before the center crosses the block boundary.
        if (dy == -1 && open(mob, step)) return step;
        if (dy == 0) {
            var ahead = BlockPos.containing(mob.position().add(step).add(step.normalize().scale(mob.getBbWidth() / 2)));
            if (p.level().isLoaded(ahead) && p.level().getBlockState(ahead).isCollisionShapeFullBlock(p.level(), ahead)
                    && open(mob, step.add(0, 1, 0))) return step.add(0, 1, 0);
        }
        return null;
    }

    private boolean open(Mob mob, Vec3 move) {
        // Climb before crossing a lip, descend after clearing it.
        var box = mob.getBoundingBox().move(0, Math.max(0, move.y), 0).expandTowards(move.x, 0, move.z);
        var level = p.level();
        var feet = BlockPos.containing(mob.position().add(move));
        if (!CommonClass.loadedArea(level, Mth.floor(box.minX)-1, Mth.floor(box.minZ)-1,
                Mth.floor(box.maxX)+1, Mth.floor(box.maxZ)+1) || !level.getWorldBorder().isWithinBounds(box)
                || !level.getFluidState(feet).isEmpty()
                || level.noCollision(mob, mob.getBoundingBox().move(move).move(0, -.05, 0))
                || !level.noCollision(mob, box)
                || move.y > 0 && !level.noCollision(mob, mob.getBoundingBox().expandTowards(0, move.y, 0))
                || move.y < 0 && !level.noCollision(mob, mob.getBoundingBox().move(move))) return false;
        for (var other : fighters)
            if (other.mob != mob && box.intersects(other.mob.getBoundingBox())) return false;
        return true;
    }

    private final class Fighter {
        final Mob mob;
        final boolean bow;
        final VecDeltaCodec codec = new VecDeltaCodec();
        int next, hurt;
        float hp;

        Fighter(Mob mob, boolean bow, int delay) {
            this.mob = mob;
            this.bow = bow;
            hp = mob.getMaxHealth();
            next = delay;
            mob.setAggressive(true);
            codec.setBase(mob.position());
            StagedAttack.show(p, mob);
            if (bow || mob.getType() == WITHER_SKELETON || mob.getType() == PIGLIN) {
                var weapon = bow ? Items.BOW : mob.getType() == PIGLIN ? Items.GOLDEN_SWORD : Items.STONE_SWORD;
                p.connection.send(new ClientboundSetEquipmentPacket(mob.getId(),
                        List.of(Pair.of(EquipmentSlot.MAINHAND, new ItemStack(weapon)))));
            }
        }

        void tick() {
            if (!run.scans.take() || !p.level().isLoaded(mob.blockPosition())) return;
            var delta = p.position().subtract(mob.position());
            float facing = yaw(delta);
            Vec3 direction = new Vec3(delta.x, 0, delta.z).normalize();
            if (delta.horizontalDistance() > (bow ? 5 : 1.35)) {
                var move = stride(mob, direction.scale(mob.getType() == SPIDER ? .20 : .13));
                if (move != null) {
                    mob.setPos(mob.position().add(move));
                    if ((age + mob.getId()) % 9 == 0) {
                        var sound = mob instanceof AbstractSkeleton ? SoundEvents.SKELETON_STEP
                                : mob.getType() == SPIDER ? SoundEvents.SPIDER_STEP : SoundEvents.ZOMBIE_STEP;
                        PrivateSound.sound(p, mob.blockPosition(), sound, SoundSource.HOSTILE, .25f, 1);
                    }
                }
            }
            byte angle = Mth.packDegrees(facing);
            if (!codec.getBase().equals(mob.position()) || angle != Mth.packDegrees(mob.getYRot())) {
                p.connection.send(new ClientboundMoveEntityPacket.PosRot(mob.getId(), codec.tryEncode(mob.position()),
                        angle, (byte)0, true));
                codec.setBase(mob.position());
                mob.setYRot(facing);
                mob.setYHeadRot(facing);
                p.connection.send(new ClientboundRotateHeadPacket(mob, angle));
            }
            if (age < next || age < hurt || delta.length() > (bow ? 14 : 1.95)
                    || !AttackArrow.clear(run, mob.getEyePosition(), p.getEyePosition())) return;
            next = age + (bow ? 36 : 22);
            if (bow) shots.add(new AttackArrow(run, mob.getEyePosition(), false));
            else {
                p.connection.send(new ClientboundSwingAnimationPacket(mob, InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT));
                var source = new DamageSource(p.damageSources().mobAttack(mob).typeHolder(), mob.position());
                StagedAttack.damage(p, source, mob.getType() == SPIDER ? 2 : 4, 10);
            }
        }

        void take(float power) {
            if (age < hurt) return;
            hp -= power;
            hurt = age + 8;
            p.connection.send(new ClientboundHurtAnimationPacket(mob.getId(), 0));
            PrivateSound.sound(p, mob.blockPosition(), mob instanceof AbstractSkeleton ? SoundEvents.SKELETON_HURT
                    : mob.getType() == SPIDER ? SoundEvents.SPIDER_HURT : mob.getType() == ENDERMAN ? SoundEvents.ENDERMAN_HURT
                    : mob.getType() == PIGLIN ? SoundEvents.PIGLIN_HURT : SoundEvents.ZOMBIE_HURT, SoundSource.HOSTILE, 1, 1);
            if (hp <= 0) {
                remove();
                fighters.remove(this);
            }
        }

        void remove() { p.connection.send(new ClientboundRemoveEntitiesPacket(mob.getId())); }
    }

    void strike(int id) {
        for (var f : fighters) {
            if (f.mob.getId() != id || !p.isWithinAttackRange(p.getMainHandItem(), f.mob.getBoundingBox(), 0)
                    || !AttackArrow.clear(run, p.getEyePosition(), f.mob.getEyePosition())) continue;
            float strength = p.getAttackStrengthScale(.5f);
            float base = (float)p.getAttributeValue(Attributes.ATTACK_DAMAGE);
            float damage = EnchantmentHelper.modifyDamage(p.level(), p.getMainHandItem(), f.mob,
                    p.damageSources().playerAttack(p), base);
            f.take(base * (.2f + strength * strength * .8f) + (damage - base) * strength);
            p.resetAttackStrengthTicker();
            return;
        }
    }

    private void incoming() {
        // Read only the owner's arrows. Never consume a real projectile or let it hit two staged actors.
        if (seenArrows.size() >= 64) return;
        var arrows = new ArrayList<AbstractArrow>();
        p.level().getEntities(EntityTypeTest.forClass(AbstractArrow.class),
                p.getBoundingBox().inflate(16), a -> a.getOwner() == p && !seenArrows.contains(a.getId()), arrows, 12);
        for (var arrow : arrows) {
            var velocity = arrow.getDeltaMovement();
            if (velocity.lengthSqr() < .04) continue;
            var from = arrow.position();
            var to = from.add(velocity);
            for (var f : fighters) {
                var hit = f.mob.getBoundingBox().inflate(.2).clip(from, to);
                if (hit.isEmpty() || !AttackArrow.clear(run, from, hit.get())) continue;
                seenArrows.add(arrow.getId());
                f.take((float)Math.ceil(velocity.length() * 2));
                break;
            }
        }
    }

    boolean done() {
        if (++age > 300 || origin.distanceToSqr(p.position()) > 12 * 12 || fighters.isEmpty()
                || StagedAttack.health(p) <= 10.1f) return true;
        incoming();
        shots.removeIf(shot -> {
            if (!shot.finished()) return false;
            shot.remove();
            return true;
        });
        for (var f : fighters) {
            if (StagedAttack.health(p) <= 10.1f) break;
            f.tick();
        }
        return fighters.isEmpty() || StagedAttack.health(p) <= 10.1f;
    }

    void remove() {
        fighters.forEach(Fighter::remove);
        shots.forEach(AttackArrow::remove);
    }
}
