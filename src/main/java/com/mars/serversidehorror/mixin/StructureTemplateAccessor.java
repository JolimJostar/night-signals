package com.mars.serversidehorror.mixin;

import java.util.List;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Inspect every alternative before vanilla chooses a palette. */
@Mixin(StructureTemplate.class)
public interface StructureTemplateAccessor {
    @Accessor("palettes") List<StructureTemplate.Palette> nightSignalsPalettes();
    @Accessor("entityInfoList") List<StructureTemplate.StructureEntityInfo> nightSignalsEntities();
}
