package com.mars.serversidehorror;

import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Unit;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Only inert vanilla blocks and literal, waxed signs enter the lobby copies. */
final class LobbyDecor {
    private static final Pattern DECOR = Pattern.compile(
            "stone|dirt|grass_block|cobblestone|bricks|bookshelf|obsidian|glass|glass_pane|terracotta|"
            + ".*_(planks|log|wood|stairs|slab|fence|wall|wool|carpet|glass|glass_pane|terracotta|"
            + "concrete|bricks|tiles|sandstone|quartz|quartz_block|stone|cobblestone)");

    // Registry names are fixed. Waterlogging and block entities must still be checked per state.
    private static final Set<Block> COPYABLE = BuiltInRegistries.BLOCK.stream().filter(block -> {
        var id = BuiltInRegistries.BLOCK.getKey(block);
        return id.getNamespace().equals("minecraft") && !id.getPath().startsWith("infested_")
                && DECOR.matcher(id.getPath()).matches();
    }).collect(Collectors.toUnmodifiableSet());

    static boolean canCopy(BlockState state) {
        return COPYABLE.contains(state.getBlock()) && !state.isAir() && !state.hasBlockEntity()
                && state.getFluidState().isEmpty();
    }

    /** Called on a verified clear site in the current protochunk. */
    static void placeSign(ChunkAccess chunk, BlockPos pos, BlockState state, SignText front, SignText back) {
        var data = DataComponentMap.builder().set(DataComponents.SIGN_TEXT_FRONT, front)
                .set(DataComponents.WAXED, Unit.INSTANCE);
        if (back != null) data.set(DataComponents.SIGN_TEXT_BACK, back);
        var entity = ((SignBlock)state.getBlock()).newBlockEntity(pos, state);
        entity.applyComponents(data.build(), DataComponentPatch.EMPTY);
        chunk.setBlockState(pos, state);
        chunk.setBlockEntity(entity);
    }
}
