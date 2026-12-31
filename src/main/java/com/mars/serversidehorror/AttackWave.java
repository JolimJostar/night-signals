package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import static net.minecraft.world.entity.EntityTypes.*;

/** World mobs keep their safety tag on disk. Survivors can resume normal targeting after a death. */
public final class AttackWave {
    private static final String TAG = "night_signals.wave";
    private static final Map<Mob, AttackWave> active = new IdentityHashMap<>();
    private static final List<EntityType<?>> TYPES = List.of(HUSK, ZOMBIE, DROWNED, STRAY, PARCHED,
            BOGGED, SKELETON, SPIDER, WITHER_SKELETON, ENDERMAN);
    private static final float LAST_HALF_HEART = 1;
    private static final float GOLD_ARMOR = 2 + 5 + 3 + 1; // Helmet, chestplate, leggings and boots. No toughness.
    private static final int PURSUIT_TICKS = 30 * 20;
    private static final int ESCAPE_RANGE = 35;
    private final List<Monster> fighters = new ArrayList<>();
    private final List<AttackArrow> shots = new ArrayList<>();
    private boolean released;
    private final EventRun run;
    private final ServerPlayer p;
    private int age;

    AttackWave(EventRun run) {
        this.run = run;
        p = run.player;
    }

    private static float withResistance(ServerPlayer p, float amount) {
        var effect = p.getEffect(MobEffects.RESISTANCE);
        return effect == null ? amount : amount * Math.max(0, 25 - 5 * (effect.getAmplifier() + 1)) / 25;
    }

    // Estimate how many hits it takes to reach three hearts versus time to kill a 20 HP attacker.
    static int count(ServerPlayer p, int nearby) {
        var source = new DamageSource(p.damageSources().mobAttack(p).typeHolder(), p.position());
        float hit = CombatRules.getDamageAfterAbsorb(p, 4, source, p.getArmorValue(),
                (float)p.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        hit = CombatRules.getDamageAfterMagicAbsorb(withResistance(p, hit),
                EnchantmentHelper.getDamageProtection(p.level(), p, source));
        var food = p.getFoodData();
        float recovery = 0;
        if (p.level().getGameRules().get(GameRules.NATURAL_HEALTH_REGENERATION) && food.getFoodLevel() >= 18)
            recovery = food.getFoodLevel() == 20 ? 2 + Math.min(8, food.getSaturationLevel()) : 2;
        if (p.hasEffect(MobEffects.REGENERATION)) recovery += 4;
        double hits = (Encounter.health(p) - 6 + recovery) / Math.max(.6f, hit);
        double dps = p.getAttributeValue(Attributes.ATTACK_DAMAGE) * p.getAttributeValue(Attributes.ATTACK_SPEED);
        if (p.getMainHandItem().is(Items.BOW) || p.getMainHandItem().is(Items.CROSSBOW)) dps = Math.max(9, dps);
        double pressure = hits / 3 + Math.min(2, dps / 8);
        if (p.getOffhandItem().is(Items.SHIELD)) pressure += .5;
        // Nearby monsters may be passive or fighting someone else. Keep a core group of our own.
        int target = 3 + (int)Math.ceil(pressure * 1.5);
        return Mth.clamp(target - Math.min(2, nearby / 3), 4, 10);
    }

    boolean spawn() {
        var origin = p.position();
        var level = p.level();
        var nearby = new ArrayList<Monster>();
        level.getEntities(EntityTypeTest.forClass(Monster.class),
                p.getBoundingBox().inflate(14, 6, 14), m -> m.isAlive() && !marked(m), nearby, 8);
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
        var forward = Vec3.directionFromRotation(0, p.getYRot());
        int meleeIndex = run.random.nextInt(Math.max(1, melee.size())), bowIndex = 0;
        for (int i = 0; i < count; i++) {
            var type = !bows.isEmpty() && (melee.isEmpty() || i % 3 == 1)
                    ? bows.get(bowIndex++ % bows.size()) : melee.get(meleeIndex++ % melee.size());
            if (!(type.create(level, EntitySpawnReason.EVENT) instanceof Monster mob)) continue;
            boolean bow = ranged(type);
            // Take both ends of the semicircle first, then fill inward from alternating sides.
            int slot = i % 2 == 0 ? i / 2 : count - 1 - i / 2;
            float heading = 90 + 180f * slot / (count - 1);
            for (int n = 0; n < 20; n++) {
                if (!run.scans.take()) break;
                // Retry near the intended angle before searching the whole arc around obstacles.
                float angle = heading;
                if (n >= 8) angle = 90 + run.random.nextInt(181);
                else if (i < 2) angle += i == 0 ? 2 * n : -2 * n;
                else if (n > 0) angle += run.random.nextInt(25) - 12;
                var dir = Vec3.directionFromRotation(0, p.getYRot() + side * angle);
                var pos = BlockPos.containing(origin.add(dir.scale((bow ? 6 : 3.5) + run.random.nextDouble() * 2)));
                if (!level.isLoaded(pos)) continue;
                pos = floor(pos);
                if (pos == null || !crowded && level.getMaxLocalRawBrightness(pos) > 7) continue;
                var start = Vec3.atBottomCenterOf(pos);
                // Test actual block centers after rounding, including when looking diagonally.
                if (start.subtract(origin).dot(forward) > 1e-5) continue;
                // Leave extra room in small groups without squeezing out members of a large wave.
                double spacing = count < 8 && n < 8 ? 2.5 : 2;
                if (fighters.stream().anyMatch(m -> m.position().subtract(start).horizontalDistanceSqr()
                        < spacing * spacing)) continue;
                mob.snapTo(start, yaw(origin.subtract(start)), 0);
                mob.setYHeadRot(mob.getYRot());
                if (!open(mob) || !AttackArrow.clear(run, mob.getEyePosition(), p.getEyePosition())) continue;
                enlist(mob);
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

    private boolean open(Monster mob) {
        var level = p.level();
        var box = mob.getBoundingBox();
        if (!CommonClass.loadedArea(level, Mth.floor(box.minX)-1, Mth.floor(box.minZ)-1,
                Mth.floor(box.maxX)+1, Mth.floor(box.maxZ)+1) || !level.getWorldBorder().isWithinBounds(box)
                || !level.noCollision(mob, box) || !level.getEntities(mob, box).isEmpty()) return false;
        for (var pos : BlockPos.betweenClosed(box))
            if (!level.getBlockState(pos).isAir()) return false;
        return true;
    }

    private boolean enlist(Monster mob) {
        if (!mob.addTag(TAG)) return false;
        if (ranged(mob.getType())) mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        if (mob.getType() == WITHER_SKELETON)
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_SWORD));
        configure(mob);
        var saved = p.level().getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
        if (!saved.enlist(p.getUUID(), mob) || !p.level().addFreshEntity(mob)) return false;
        fighters.add(mob);
        active.put(mob, this);
        return true;
    }

    public static boolean marked(Entity entity) {
        return entity instanceof Monster && entity.entityTags().contains(TAG);
    }

    public static boolean mayTarget(Mob mob, LivingEntity target) {
        var wave = active.get(mob);
        return wave != null ? wave.p == target && wave.canFight() : Horde.lingering(mob);
    }

    private boolean canFight() {
        if (released || !run.live() || !p.isAlive() || p.isSpectator() || p.getAbilities().instabuild) return false;
        // One surviving pursuer in range keeps the whole wave on the hunt, even behind cover.
        for (var mob : fighters) {
            if (mob.isAlive() && mob.level() == p.level() && mob.distanceToSqr(p) <= ESCAPE_RANGE * ESCAPE_RANGE)
                return true;
        }
        return false;
    }

    // Also called on first AI tick after loading. No player identity or active encounter is restored.
    public static void configure(Monster mob) {
        if (active.containsKey(mob)) return; // Already configured before insertion.
        mob.setCanPickUpLoot(false);
        mob.skipDropExperience();
        if (mob instanceof Zombie zombie) {
            zombie.setCanBreakDoors(false);
            zombie.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE).setBaseValue(0);
        }
        // Keep vanilla navigation, swimming and wandering. Exclude block handling, village raids and
        // independent target acquisition. In particular Endermen must never pick up or place blocks.
        var goals = mob.getGoalSelector();
        // A newly released mob can receive its gaze before its first AI step.
        goals.removeAllGoals(goal -> !(goal instanceof Horde.Gaze));
        goals.addGoal(0, new FloatGoal(mob));
        goals.addGoal(1, new Pursuit(mob));
        if (mob instanceof AbstractSkeleton skeleton && ranged(mob.getType()))
            goals.addGoal(2, new RangedBowAttackGoal<>(skeleton, 1, 36, 14));
        else goals.addGoal(2, new MeleeAttackGoal(mob, 1, true) {
            @Override protected void checkAndPerformAttack(LivingEntity target) {
                if (!canHit(this.mob, target) || !canPerformAttack(target)) return;
                resetAttackCooldown();
                strike(this.mob, target);
            }
        });
        goals.addGoal(6, new WaterAvoidingRandomStrollGoal(mob, .8));
        goals.addGoal(7, new RandomLookAroundGoal(mob));
        calm(mob);
    }

    private static boolean canHit(Mob mob, LivingEntity target) {
        return mayTarget(mob, target) && (Horde.lingering(mob)
                || target instanceof ServerPlayer player && Encounter.health(player) > LAST_HALF_HEART);
    }

    private static void strike(Mob mob, LivingEntity target) {
        mob.swingForAttack(InteractionHand.MAIN_HAND);
        // No secondary fire, hunger or Wither after the hit.
        float power = (float)mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
        target.hurtServer((ServerLevel)mob.level(), mob.damageSources().mobAttack(mob), power);
    }

    /** Only override normal melee and bow AI while the victim is hidden. */
    private static final class Pursuit extends Goal {
        private final Monster mob;
        private int repath;

        Pursuit(Monster mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override public boolean canUse() {
            var wave = active.get(mob);
            return wave != null && mob.getTarget() == wave.p && wave.canFight()
                    && !mob.getSensing().hasLineOfSight(wave.p);
        }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void start() {
            mob.setAggressive(true);
            mob.getNavigation().stop();
            repath = 0;
        }

        @Override public void stop() { mob.getNavigation().stop(); }

        @Override public void tick() {
            if (!canUse()) return;
            var player = active.get(mob).p;
            mob.getLookControl().setLookAt(player, 35, 30);
            // Retry blocked paths and refresh the destination as the unseen player moves.
            if (--repath <= 0) {
                repath = 5;
                mob.getNavigation().moveTo(player, 1);
            }
        }
    }

    void engage() {
        for (var mob : fighters) {
            // Allow detours even for species whose normal follow range is shorter than the chase.
            mob.getNavigation().setRequiredPathLength(ESCAPE_RANGE + 12);
            engage(mob);
        }
    }

    private void engage(Monster mob) {
        if (mob instanceof Enderman enderman) {
            enderman.setBeingStaredAt();
            enderman.setPersistentAngerTarget(EntityReference.of(p));
            enderman.startPersistentAngerTimer();
        }
        mob.setTarget(p);
        mob.setAggressive(true);
    }

    private static void calm(Monster mob) {
        for (var goal : mob.getGoalSelector().getAvailableGoals()) if (goal.isRunning()) goal.stop();
        if (mob instanceof NeutralMob neutral) neutral.stopBeingAngry();
        mob.setTarget(null);
        mob.setLastHurtByMob(null);
        mob.setAggressive(false);
        mob.stopUsingItem();
        mob.getNavigation().stop();
    }

    public static void shoot(Mob skeleton, LivingEntity target) {
        var wave = active.get(skeleton);
        if (wave != null && canHit(skeleton, target) && skeleton.hasLineOfSight(target))
            wave.shots.add(new AttackArrow(wave.run, skeleton.getEyePosition(), skeleton));
        else if (Horde.lingering(skeleton) && target instanceof ServerPlayer player && skeleton.hasLineOfSight(player))
            Horde.shoot(skeleton, player);
    }

    public static float limit(ServerPlayer player, DamageSource source, float raw, float amount) {
        if (!marked(source.getEntity())) return amount;
        var attacker = (Mob)source.getEntity();
        if (Horde.lingering(attacker)) return amount;
        if (!mayTarget(attacker, player)) return 0;
        if (amount <= 0) return 0;
        // The same landed hit against unenchanted gold. Keep Resistance and let vanilla spend absorption.
        float gold = CombatRules.getDamageAfterAbsorb(player, raw, source, GOLD_ARMOR, 0);
        gold = withResistance(player, gold);
        float available = Math.max(0, Encounter.health(player) - LAST_HALF_HEART);
        return Math.min(Math.max(amount, gold), available);
    }

    boolean done() {
        if (++age >= PURSUIT_TICKS || !canFight()) return true;
        for (var mob : fighters) {
            if (!mob.isAlive() || mob.level() != p.level()) continue;
            if (mob.getTarget() != p || mob instanceof Enderman e && !e.isAngry()) engage(mob);
        }
        shots.removeIf(shot -> {
            if (canHit(shot.shooter, p) && !shot.finished()) return false;
            shot.remove();
            return true;
        });
        return !canFight();
    }

    void release(boolean connected) {
        if (released) return;
        released = true;
        for (var mob : fighters) {
            active.remove(mob);
            if (mob.isAlive()) {
                mob.getNavigation().setRequiredPathLength(16); // Vanilla navigation default.
                calm(mob);
            }
        }
        if (connected) shots.forEach(AttackArrow::remove);
        shots.clear();
    }
}
