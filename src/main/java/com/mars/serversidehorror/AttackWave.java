package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.Comparator;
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
    private final Map<Mob, Double> angles = new IdentityHashMap<>();
    private final List<Monster> fighters = new ArrayList<>();
    private final List<AttackArrow> shots = new ArrayList<>();
    private boolean released;
    private final EventRun run;
    private final ServerPlayer p;
    private final Vec3 origin;
    private int age;

    AttackWave(EventRun run) {
        this.run = run;
        p = run.player;
        origin = p.position();
    }

    // Estimate how many hits it takes to reach three hearts versus time to kill a 20 HP attacker.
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
        int meleeIndex = run.random.nextInt(Math.max(1, melee.size())), bowIndex = 0;
        for (int i = 0; i < count; i++) {
            var type = !bows.isEmpty() && (melee.isEmpty() || i % 3 == 1)
                    ? bows.get(bowIndex++ % bows.size()) : melee.get(meleeIndex++ % melee.size());
            if (!(type.create(level, EntitySpawnReason.EVENT) instanceof Monster mob)) continue;
            boolean bow = ranged(type);
            for (int n = 0; n < 20; n++) {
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
        return !released && run.live() && p.isAlive() && !p.isSpectator() && !p.getAbilities().instabuild
                && p.position().distanceToSqr(origin) <= 144;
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
        goals.addGoal(1, new Surround(mob));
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

    // Preserve the attackers' circular order. Orient the ring to minimize their angular travel,
    // then keep those world-space bearings as the player moves or turns.
    private void surround() {
        var group = fighters.stream().filter(m -> m.isAlive() && m.level() == p.level())
                .sorted(Comparator.comparingDouble(m -> bearing(m, p))).toList();
        double step = 2 * Math.PI / group.size();
        double start = 0;
        for (int i = 0; i < group.size(); i++) start += bearing(group.get(i), p) - i * step;
        start /= group.size();
        angles.clear();
        for (int i = 0; i < group.size(); i++) angles.put(group.get(i), start + i * step);
    }

    private static double bearing(Mob mob, ServerPlayer player) {
        return Math.atan2(mob.getZ() - player.getZ(), mob.getX() - player.getX());
    }

    /** Close in from different sides, including bow users. No forced movement or teleports. */
    private static final class Surround extends Goal {
        private final Monster mob;
        private int repath, cooldown;

        Surround(Monster mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override public boolean canUse() {
            var wave = active.get(mob);
            return wave != null && wave.angles.containsKey(mob) && mob.getTarget() == wave.p && wave.canFight();
        }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void start() {
            mob.setAggressive(true);
            mob.getNavigation().stop();
            repath = 0;
        }

        @Override public void stop() {
            mob.getNavigation().stop();
            mob.stopUsingItem();
        }

        @Override public void tick() {
            if (!canUse()) return;
            var wave = active.get(mob);
            var player = wave.p;
            approach(player, wave.angles.get(mob));
            mob.getLookControl().setLookAt(player, 35, 30);
            if (cooldown > 0) cooldown--;
            if (cooldown > 0 || !canHit(mob, player) || !mob.getSensing().hasLineOfSight(player)) return;
            if (mob instanceof AbstractSkeleton skeleton && ranged(mob.getType())) {
                if (!mob.isUsingItem()) mob.startUsingItem(InteractionHand.MAIN_HAND);
                else if (mob.getTicksUsingItem() >= 20) {
                    mob.stopUsingItem();
                    skeleton.performRangedAttack(player, 1);
                    cooldown = 16;
                }
            } else if (player.damageCooldownTime <= 10 && mob.isWithinMeleeAttackRange(player)) {
                strike(mob, player);
                cooldown = 20;
            }
        }

        private void approach(ServerPlayer player, double angle) {
            var nav = mob.getNavigation();
            // Walk around the player instead of cutting straight across them to the far side.
            double current = bearing(mob, player);
            double turn = Math.atan2(Math.sin(angle - current), Math.cos(angle - current));
            double next = current + Mth.clamp(turn, -Math.PI / 3, Math.PI / 3);
            double radius = 1.1 + Math.max(0, mob.getBbWidth() - .6) / 2;
            var goal = player.position().add(radius * Math.cos(next), 0, radius * Math.sin(next));
            var delta = goal.subtract(mob.position());
            var level = player.level();
            // Give slower mobs a short burst to catch up, without speeding up an angry Enderman.
            double speed = Math.max(1, Math.min(1.4, .34 / mob.getAttributeValue(Attributes.MOVEMENT_SPEED)));
            // Navigation rounds destinations to blocks. Steer the last short, clear step precisely.
            if (delta.lengthSqr() < 4 && Math.abs(delta.y) < .5
                    && level.isLoaded(BlockPos.containing(goal)) && level.getWorldBorder().isWithinBounds(goal)
                    && level.noCollision(mob, mob.getBoundingBox().expandTowards(delta))
                    && !level.noCollision(mob, mob.getBoundingBox().move(delta).move(0, -.15, 0))) {
                nav.stop();
                if (delta.lengthSqr() > .04)
                    mob.getMoveControl().setWantedPosition(goal.x, goal.y, goal.z, Math.min(speed, delta.length() * 1.5));
                repath = 0;
            } else if (--repath <= 0) {
                repath = 5;
                if (!level.isLoaded(BlockPos.containing(goal)) || !nav.moveTo(goal.x, goal.y, goal.z, speed))
                    nav.moveTo(player, speed);
            }
        }
    }

    void engage() { fighters.forEach(this::engage); }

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

    public static float limit(ServerPlayer player, DamageSource source, float amount) {
        if (!marked(source.getEntity())) return amount;
        var attacker = (Mob)source.getEntity();
        if (Horde.lingering(attacker)) return amount;
        if (!mayTarget(attacker, player)) return 0;
        return Math.min(amount, Math.max(0, Encounter.health(player) - LAST_HALF_HEART));
    }

    boolean done(boolean low) {
        if (++age > 300 || !canFight()) return true;
        int alive = 0;
        for (var mob : fighters) {
            if (!mob.isAlive() || mob.level() != p.level()) continue;
            alive++;
            if (mob.getTarget() != p || mob instanceof Enderman e && !e.isAngry()) engage(mob);
        }
        if (alive == 0) return true;
        if ((low || !angles.isEmpty()) && angles.size() != alive) surround();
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
            if (mob.isAlive()) calm(mob);
        }
        if (connected) shots.forEach(AttackArrow::remove);
        shots.clear();
    }
}
