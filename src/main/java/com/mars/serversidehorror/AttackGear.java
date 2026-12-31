package com.mars.serversidehorror;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.gamerules.GameRules;

/** Compare clean hits at spawn without damaging either combatant or inserting a projectile. */
final class AttackGear {
    static float healthToRemove(ServerPlayer p) {
        var food = p.getFoodData();
        float recovery = 0;
        if (p.level().getGameRules().get(GameRules.NATURAL_HEALTH_REGENERATION) && food.getFoodLevel() >= 18)
            recovery = food.getFoodLevel() == 20 ? 2 + Math.min(8, food.getSaturationLevel()) : 2;
        if (p.hasEffect(MobEffects.REGENERATION)) recovery += 4;
        return Encounter.health(p) - 6 + recovery;
    }

    static float afterDefense(LivingEntity target, DamageSource source, float raw) {
        float hit = CombatRules.getDamageAfterAbsorb(target, raw, source, target.getArmorValue(),
                (float)target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        var resist = target.getEffect(MobEffects.RESISTANCE);
        if (resist != null) hit *= Math.max(0, 1 - .2f * (resist.getAmplifier() + 1));
        return CombatRules.getDamageAfterMagicAbsorb(hit,
                EnchantmentHelper.getDamageProtection((ServerLevel)target.level(), target, source));
    }

    private static DamageSource arrow(LivingEntity shooter, ItemStack bow) {
        var probe = new Arrow(shooter.level(), shooter, new ItemStack(Items.ARROW), bow);
        return shooter.damageSources().arrow(probe, shooter);
    }

    private static double playerDps(ServerPlayer p, Monster mob) {
        var held = p.getMainHandItem();
        if (held.is(Items.BOW) || held.is(Items.CROSSBOW)) {
            var source = arrow(p, held);
            // One fully drawn shot per second, or a standard 25-tick crossbow reload.
            boolean bow = held.is(Items.BOW);
            float hit = AttackArrow.bowDamage(p.level(), held, mob, source, bow ? 3 : 3.15f);
            return afterDefense(mob, source, hit) / (bow ? 1 : 1.25);
        }
        var source = p.damageSources().playerAttack(p);
        float hit = EnchantmentHelper.modifyDamage(p.level(), held, mob, source,
                (float)p.getAttributeValue(Attributes.ATTACK_DAMAGE));
        // A single target has ten ticks of hurt immunity between equal hits.
        return afterDefense(mob, source, hit) * Math.min(2, p.getAttributeValue(Attributes.ATTACK_SPEED));
    }

    private static float incoming(ServerPlayer p, Monster mob, DamageSource source, ItemStack weapon) {
        float raw;
        if (weapon.is(Items.BOW)) {
            raw = AttackArrow.bowDamage(p.level(), weapon, p, source, 2);
        } else {
            // The mob is still unequipped. Include the candidate's main-hand attributes once.
            var modifiers = weapon.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
            float base = (float)modifiers.compute(Attributes.ATTACK_DAMAGE,
                    mob.getAttributeValue(Attributes.ATTACK_DAMAGE), EquipmentSlot.MAINHAND);
            raw = EnchantmentHelper.modifyDamage(p.level(), weapon, p, source, base);
        }
        if (!source.scalesWithDifficulty()) return raw;
        return switch (p.level().getDifficulty()) {
            case PEACEFUL -> 0;
            case EASY -> Math.min(raw, raw / 2 + 1);
            case NORMAL -> raw;
            case HARD -> raw * 1.5f;
        };
    }

    static ItemStack weapon(ServerPlayer p, Monster mob, boolean ranged) {
        boolean wither = mob.getType() == EntityTypes.WITHER_SKELETON;
        if (!ranged && !wither && !(mob instanceof Zombie)) return ItemStack.EMPTY;
        var plain = ranged ? new ItemStack(Items.BOW) : wither ? new ItemStack(Items.STONE_SWORD) : ItemStack.EMPTY;
        var source = ranged ? arrow(mob, plain) : mob.damageSources().mobAttack(mob);
        float raw = incoming(p, mob, source, plain);
        float damage = afterDefense(p, source, raw);
        // A strong sword or a full food bar alone shouldn't arm a wave against a fragile player.
        if (damage >= raw * .75f || damage <= 0) return plain;

        // Budget two landed hits per second until the player could defeat two such mobs.
        double seconds = (mob.getHealth() + mob.getAbsorptionAmount()) / Math.max(.1, playerDps(p, mob));
        double needed = healthToRemove(p) / (4 * Math.max(1, seconds));
        if (damage >= needed) return plain;

        var enchant = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(ranged ? Enchantments.POWER : Enchantments.SHARPNESS);
        var weapon = new ItemStack(ranged ? Items.BOW : Items.STONE_SWORD);
        for (int rank = 1; rank <= 5; rank++) {
            weapon.enchant(enchant, rank);
            if (afterDefense(p, source, incoming(p, mob, source, weapon)) >= needed) break;
        }
        return weapon;
    }
}
