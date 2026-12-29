package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import static com.mars.serversidehorror.EventId.*;

/** Worldgen can run on workers. Publish only the age snapshot, never an active ServerLevel. */
public final class WorldRules {
    private static volatile long age = Long.MIN_VALUE;
    public static void age(long ticks) { age = ticks; }
    public static void reset() { age = Long.MIN_VALUE; }

    public static boolean generate(Identifier structure, Identifier dimension) {
        return structure == null || !Constants.MOD_ID.equals(structure.getNamespace())
                || permitted(structure.getPath(), dimension.toString(), age);
    }

    public static boolean locate(ServerLevel level, String key) {
        var id = Identifier.tryParse(key);
        return id == null || !Constants.MOD_ID.equals(id.getNamespace())
                || permitted(id.getPath(), level.dimension().identifier().toString(), level.getGameTime());
    }

    static boolean permitted(String path, String dimension, long gameTime) {
        var state = Settings.current();
        if (!state.capabilities.structures()) return false;
        EventId id;
        if (path.equals("village_old_plains")) id = OLD_VILLAGES;
        else if (path.startsWith("traps/trap_")) id = WORLD_TRAPS;
        else if (path.startsWith("small_traps/trap_")) id = TRAP;
        else if (path.equals("rejoin_dungeon")) id = DUNGEON;
        else return state.enabled && state.natural;
        if (EventPolicy.blocked(state, id, EventCause.NATURAL, dimension, gameTime) != null) return false;
        if (id == WORLD_TRAPS || id == TRAP) {
            int number;
            try { number = Integer.parseInt(path.substring(path.lastIndexOf('_') + 1)); }
            catch (NumberFormatException invalid) { return false; }
            return id == WORLD_TRAPS ? ((Tuning.Structures)state.rule(id).tuning()).templates().contains(number)
                    : ((Tuning.Trap)state.rule(id).tuning()).templates().contains(number);
        }
        return true;
    }

    /** Structure templates use unobtainable furnace inputs as placement markers. */
    public static void marker(ServerLevel level, BlockPos pos, BlockState state, AbstractFurnaceBlockEntity entity) {
        var stack = entity.getItem(0);
        if (stack.isEmpty() || !(stack.is(Items.BEDROCK) || stack.is(Items.STRUCTURE_VOID)
                || stack.is(Items.STRUCTURE_BLOCK) || stack.is(Items.JIGSAW) || stack.is(Items.BARRIER))) return;
        if (!EventPolicy.natural(STRUCTURE_MARKERS, level)) return;
        var options = STRUCTURE_MARKERS.options(Tuning.Markers.class);
        if (options.excludedWorlds().contains(level.getServer().getWorldData().getLevelName())) return;
        Direction facing = state.getValue(AbstractFurnaceBlock.FACING);
        var replacement = Blocks.COBBLESTONE.defaultBlockState();
        BlockState stair = null;
        if (stack.is(Items.BEDROCK) && options.stoneStairs()) stair = Blocks.COBBLESTONE_STAIRS.withPropertiesOf(state);
        else if (stack.is(Items.STRUCTURE_VOID) && options.oakStairs()) stair = Blocks.OAK_STAIRS.withPropertiesOf(state);
        else if (stack.is(Items.STRUCTURE_BLOCK) && options.plankStairs()) {
            replacement = Blocks.OAK_PLANKS.defaultBlockState();
            stair = Blocks.OAK_STAIRS.withPropertiesOf(state);
        } else if (stack.is(Items.JIGSAW) && options.observer())
            replacement = Blocks.OBSERVER.withPropertiesOf(state).setValue(BlockStateProperties.FACING, facing);
        else if (stack.is(Items.BARRIER) && options.torch()) replacement = Blocks.TORCH.defaultBlockState();
        else return;
        var at = pos.relative(facing.getOpposite());
        if (stair != null && (!level.isLoaded(at) || !level.getWorldBorder().isWithinBounds(at))) return;
        entity.setItem(0, Items.AIR.getDefaultInstance());
        if (stair != null) level.setBlockAndUpdate(at, stair);
        level.setBlockAndUpdate(pos, replacement);
    }
}
