package com.mars.serversidehorror;

import com.mars.serversidehorror.mixin.StructureTemplateAccessor;
import java.util.Set;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** A world or resource pack can override the bundled room. Validate the actual template before any edit. */
final class DungeonTemplate {
    private static final Vec3i SIZE = new Vec3i(5, 5, 5);
    private static final Set<String> DECORATION_FIELDS = Set.of("id", "Invisible", "Marker", "Small",
            "NoGravity", "ShowArms", "NoBasePlate", "Silent", "Invulnerable");

    static boolean safe(StructureTemplate template, boolean includeEntities) {
        if (!SIZE.equals(template.getSize())) return false;
        var contents = (StructureTemplateAccessor) template;
        if (contents.nightSignalsPalettes().isEmpty()) return false;
        for (var palette : contents.nightSignalsPalettes()) if (!safe(palette)) return false;
        if (includeEntities)
            for (var entity : contents.nightSignalsEntities()) if (!decoration(entity)) return false;
        return true;
    }

    private static boolean safe(StructureTemplate.Palette palette) {
        if (palette.blocks().size() > 125) return false;
        var seen = new boolean[125];
        int shell = 0;
        for (var block : palette.blocks()) {
            var pos = block.pos();
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            if (x < 0 || x > 4 || y < 0 || y > 4 || z < 0 || z > 4) return false;
            int index = (y * 5 + z) * 5 + x;
            var state = block.state();
            if (seen[index] || block.nbt() != null || state.hasBlockEntity() || !state.getFluidState().isEmpty())
                return false;
            seen[index] = true;
            if (x == 0 || x == 4 || y == 0 || y == 4 || z == 0 || z == 4) {
                if (!solid(state)) return false;
                shell++;
            } else if (!state.is(Blocks.AIR)) {
                if (x == 2 && z == 2 && y <= 2) return false; // Landing and headroom.
                if (!state.is(Blocks.IRON_CHAIN) && !(y == 1 && state.is(Blocks.REDSTONE_TORCH))) return false;
            }
        }
        return shell == 125 - 27; // Closed 5x5x5 shell around a 3x3x3 interior.
    }

    private static boolean solid(BlockState state) {
        var block = state.getBlock();
        return block.getClass() == Block.class && state.isSolidRender()
                && BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft");
    }

    // Never load passengers, equipment, inventories, commands or active mobs from a replacement.
    private static boolean decoration(StructureTemplate.StructureEntityInfo entity) {
        var p = entity.pos;
        if (!(p.x >= 1.25 && p.x <= 3.75 && p.y >= 1 && p.y <= 2 && p.z >= 1.25 && p.z <= 3.75))
            return false;
        var tag = entity.nbt;
        if (tag == null || !DECORATION_FIELDS.containsAll(tag.keySet())) return false;
        return switch (tag.getStringOr("id", "")) {
            case "minecraft:marker", "minecraft:armor_stand" -> true;
            default -> false;
        };
    }
}
