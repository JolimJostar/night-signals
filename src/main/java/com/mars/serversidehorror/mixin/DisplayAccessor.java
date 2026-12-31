package com.mars.serversidehorror.mixin;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Display.class)
public interface DisplayAccessor {
    @Accessor("DATA_POS_ROT_INTERPOLATION_DURATION_ID")
    static EntityDataAccessor<Integer> getMovementTicks() { throw new AssertionError(); }

    @Accessor("DATA_SCALE_ID")
    static EntityDataAccessor<org.joml.Vector3fc> getScale() { throw new AssertionError(); }

    @Accessor("DATA_BRIGHTNESS_OVERRIDE_ID")
    static EntityDataAccessor<Integer> getBrightness() { throw new AssertionError(); }
}
