package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

/** Unknown terrain never qualifies as cover. No chunk tickets or synchronous loads. */
@FunctionalInterface
interface LoadedTerrain {
    LevelChunk loadedChunk(int chunkX, int chunkZ);

    static LoadedTerrain live(ServerLevel level) {
        return level.getChunkSource()::getChunkNow;
    }

    /** Use only within one synchronous search. Never retain the window across ticks. */
    static LoadedTerrain window(ServerLevel level, BlockPos center, int radius) {
        int x0 = (center.getX() - radius) >> 4, z0 = (center.getZ() - radius) >> 4;
        int width = ((center.getX() + radius) >> 4) - x0 + 1;
        int depth = ((center.getZ() + radius) >> 4) - z0 + 1;
        var chunks = new LevelChunk[depth * width];
        var source = level.getChunkSource();
        for (int z = 0; z < depth; z++) for (int x = 0; x < width; x++)
            chunks[z * width + x] = source.getChunkNow(x + x0, z + z0);
        return (cx, cz) -> {
            int x = cx - x0, z = cz - z0;
            return x < 0 || x >= width || z < 0 || z >= depth ? null : chunks[z * width + x];
        };
    }

    default LevelChunk at(int x, int z) { return loadedChunk(x >> 4, z >> 4); }

    /** Unknown cells cannot provide a solid wall or a mineable block. */
    default BlockState cover(BlockPos pos) {
        var chunk = at(pos.getX(), pos.getZ());
        return chunk == null ? Blocks.VOID_AIR.defaultBlockState() : chunk.getBlockState(pos);
    }

    static boolean area(ServerLevel level, int x0, int z0, int x1, int z1) {
        return live(level).area(x0, z0, x1, z1);
    }

    default boolean area(int x0, int z0, int x1, int z1) {
        int lastX = Math.max(x0, x1) >> 4, lastZ = Math.max(z0, z1) >> 4;
        for (int x = Math.min(x0, x1) >> 4; x <= lastX; x++)
            for (int z = Math.min(z0, z1) >> 4; z <= lastZ; z++)
                if (loadedChunk(x, z) == null) return false;
        return true;
    }

    static boolean visible(ServerPlayer player, BlockPos pos) {
        return !area(player.level(), player.getBlockX(), player.getBlockZ(), pos.getX(), pos.getZ())
                || visible(player.level(), ray(player, player.getEyePosition(), pos), pos);
    }

    default boolean concealedColumn(ServerPlayer player, BlockPos base, BlockPos top) {
        if (!area(player.getBlockX(), player.getBlockZ(), base.getX(), base.getZ())) return false;
        var eye = player.getEyePosition();
        return hidden(player, eye, base) && hidden(player, eye, top);
    }

    private static ClipContext ray(ServerPlayer player, Vec3 eye, BlockPos pos) {
        return new ClipContext(eye, Vec3.atCenterOf(pos), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
    }

    private boolean hidden(ServerPlayer player, Vec3 eye, BlockPos target) {
        var ray = ray(player, eye, target);
        // A point one third of the way back from the target inside a different full collision
        // cube proves occlusion. Resolve edge hits, partial shapes and open paths with vanilla.
        var sample = eye.lerp(ray.getTo(), 2.0 / 3.0);
        if (interior(sample.x) && interior(sample.y) && interior(sample.z)) {
            var cell = BlockPos.containing(sample);
            if (!cell.equals(target) && ray.getBlockShape(cover(cell), player.level(), cell) == Shapes.block())
                return true;
        }
        return !visible(player.level(), ray, target);
    }

    private static boolean interior(double axis) { return Math.abs(axis - Math.rint(axis)) > 1.0e-5; }

    private static boolean visible(ServerLevel level, ClipContext ray, BlockPos pos) {
        var result = level.clip(ray);
        return result.getType() == HitResult.Type.MISS
                || result.getType() == HitResult.Type.BLOCK && result.getBlockPos().equals(pos);
    }
}
