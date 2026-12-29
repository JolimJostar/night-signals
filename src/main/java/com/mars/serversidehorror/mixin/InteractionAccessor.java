package com.mars.serversidehorror.mixin;

import net.minecraft.world.entity.Interaction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Interaction.class)
public interface InteractionAccessor {
    @Invoker("setWidth") void nightSignalsWidth(float width);
    @Invoker("setHeight") void nightSignalsHeight(float height);
    @Invoker("setResponse") void nightSignalsResponse(boolean response);
}
