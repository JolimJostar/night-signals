package com.mars.serversidehorror.mixin;

import net.minecraft.world.damagesource.CombatTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CombatTracker.class)
public interface CombatAccessor {
    @Accessor("inCombat")
    boolean nightSignalsInCombat();
}
