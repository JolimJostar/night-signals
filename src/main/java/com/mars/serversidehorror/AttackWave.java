package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.ClipBlockStateContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import static net.minecraft.world.entity.EntityTypes.*;

/** World mobs keep their safety tag on disk. Only the active session can give them an attack target. */
public final class AttackWave {
    private static final String TAG = "night_signals.wave";
    private static final String PURSUIT = "night_signals.pursuit";
    private static final Map<Mob, AttackWave> active = new IdentityHashMap<>();
    private static final List<EntityType<?>> TYPES = List.of(HUSK, ZOMBIE, DROWNED, STRAY, PARCHED,
            BOGGED, SKELETON, SPIDER, WITHER_SKELETON, ENDERMAN);
    private final List<Monster> fighters = new ArrayList<>();
    private final List<AttackArrow> shots = new ArrayList<>();
    private boolean released, pursuit;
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
        return wave != null && wave.p == target && wave.canFight();
    }

    private boolean canFight() {
        return !released && run.live() && p.isAlive() && !p.isSpectator() && !p.getAbilities().instabuild
                && (pursuit || p.getHealth() > 10 && p.position().distanceToSqr(origin) <= 144);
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
        goals.removeAllGoals(goal -> !(goal instanceof Gaze));
        goals.addGoal(0, new FloatGoal(mob));
        if (mob instanceof AbstractSkeleton skeleton && ranged(mob.getType()))
            goals.addGoal(2, new RangedBowAttackGoal<>(skeleton, 1, 36, 14));
        else goals.addGoal(2, new MeleeAttackGoal(mob, 1, true) {
            @Override protected void checkAndPerformAttack(LivingEntity target) {
                if (!mayTarget(this.mob, target) || !canPerformAttack(target)) return;
                resetAttackCooldown();
                this.mob.swingForAttack(InteractionHand.MAIN_HAND);
                // No secondary fire, hunger or Wither after the stopping hit.
                float power = (float)this.mob.getAttributeValue(Attributes.ATTACK_DAMAGE);
                target.hurtServer(getServerLevel(this.mob),
                        this.mob.damageSources().mobAttack(this.mob), power);
            }
        });
        goals.addGoal(6, new WaterAvoidingRandomStrollGoal(mob, .8));
        goals.addGoal(7, new RandomLookAroundGoal(mob));
        calm(mob);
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
        if (wave != null && wave.p == target && wave.canFight() && skeleton.hasLineOfSight(target))
            wave.shots.add(new AttackArrow(wave.run, skeleton.getEyePosition(), skeleton));
    }

    public static float limit(ServerPlayer player, DamageSource source, float amount) {
        if (!marked(source.getEntity())) return amount;
        if (!mayTarget((Mob)source.getEntity(), player)) return 0;
        int floor = active.get((Mob)source.getEntity()).pursuit ? 6 : 10;
        return Math.min(amount, Math.max(0, StagedAttack.health(player) - floor));
    }

    public static void checkHealth(ServerPlayer player) {
        if (player.getHealth() <= 10) StagedAttack.ceaseFire(player);
    }

    // A new instance loaded from disk has already been out of sight.
    public static boolean abandoned(Mob mob) {
        return mob.entityTags().contains(PURSUIT) && !active.containsKey(mob);
    }

    boolean owns(Mob mob) { return fighters.contains(mob); }

    boolean pursuing() { return pursuit && !released; }

    void resume(Map<Monster, Integer> fading) {
        age = 0;
        released = false;
        pursuit = true;
        for (var mob : fighters) {
            if (!mob.isAlive() || mob.level() != p.level()) continue;
            mob.addTag(PURSUIT);
            fading.put(mob, 0);
            active.put(mob, this);
            engage(mob);
        }
    }

    // Only this player's surviving attackers can fade. Require three consecutive hidden samples.
    static void fade(ServerPlayer viewer, Map<Monster, Integer> fading, ScanBudget scans) {
        fading.entrySet().removeIf(entry -> {
            var mob = entry.getKey();
            if (!mob.isAlive() || mob.level() != viewer.level() || !marked(mob)) return true;
            int ticks = hidden(viewer, mob, scans) ? entry.getValue() + 1 : 0;
            if (ticks < 3) {
                entry.setValue(ticks);
                return false;
            }
            active.remove(mob);
            mob.discard();
            return true;
        });
    }

    private static boolean hidden(ServerPlayer viewer, Monster mob, ScanBudget scans) {
        var eye = viewer.getEyePosition();
        var box = mob.getBoundingBox();
        var center = box.getCenter();
        var offset = center.subtract(eye);
        if (viewer.getLookAngle().dot(offset) < -box.getSize()) return true;
        var level = viewer.level();
        var from = viewer.blockPosition();
        var to = mob.blockPosition();
        if (offset.lengthSqr() > 128 * 128) return true;
        if (!scans.canTrace(5)
                || !CommonClass.loadedArea(level, Math.min(from.getX(), to.getX()) - 1, Math.min(from.getZ(), to.getZ()) - 1,
                        Math.max(from.getX(), to.getX()) + 1, Math.max(from.getZ(), to.getZ()) + 1)) return false;
        var side = new Vec3(offset.z, 0, -offset.x).normalize().scale(mob.getBbWidth() * .48);
        for (var point : List.of(mob.getEyePosition(), center, center.add(side), center.subtract(side),
                mob.position().add(0, .1, 0))) {
            scans.chargeRay();
            if (level.isBlockInLine(new ClipBlockStateContext(eye, point, BlockState::isSolidRender))
                    .getType() != HitResult.Type.BLOCK) return false;
        }
        return true;
    }

    void ceaseFire() {
        if (released) return;
        released = true;
        for (var mob : fighters) {
            active.remove(mob);
            if (mob.isAlive()) calm(mob);
        }
    }

    boolean done() {
        if (++age > 300 || !canFight()) return true;
        boolean alive = false;
        for (var mob : fighters) {
            if (!mob.isAlive() || mob.level() != p.level()) continue;
            alive = true;
            if (mob.getTarget() != p || mob instanceof Enderman e && !e.isAngry()) engage(mob);
        }
        if (!alive) return true;
        shots.removeIf(shot -> {
            if (released || !shot.finished()) return false;
            shot.remove();
            return true;
        });
        return !canFight();
    }

    // Ambient mobs only turn. Leave their targets, pathfinding and AI flags intact.
    static void face(Mob mob, Vec3 eyes) {
        var delta = eyes.subtract(mob.getEyePosition());
        float yaw = yaw(delta);
        float pitch = (float)-Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
        mob.setYRot(Mth.approachDegrees(mob.getYRot(), yaw, 30));
        mob.setYBodyRot(mob.getYRot());
        mob.setYHeadRot(Mth.approachDegrees(mob.getYHeadRot(), yaw, 35));
        mob.setXRot(Mth.approachDegrees(mob.getXRot(), pitch, 25));
        mob.getLookControl().setLookAt(eyes.x, eyes.y, eyes.z, 35, 25);
    }

    // A temporary look goal wins over wandering without setting an attack target or anger.
    static final class Gaze extends Goal {
        private final Monster mob;
        private Vec3 eyes;

        Gaze(Monster mob, Vec3 eyes) {
            this.mob = mob;
            this.eyes = eyes;
            setFlags(java.util.EnumSet.of(Flag.MOVE, Flag.LOOK));
            mob.getGoalSelector().addGoal(1, this);
        }

        @Override public boolean canUse() { return true; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() { mob.getNavigation().stop(); }
        @Override public void tick() {
            face(mob, eyes);
        }

        void follow(Vec3 position) { eyes = position; }
        void detach() { mob.getGoalSelector().removeGoal(this); }
    }

    List<Monster> release(boolean connected) {
        ceaseFire();
        if (connected) shots.forEach(AttackArrow::remove);
        shots.clear();
        return fighters;
    }
}
