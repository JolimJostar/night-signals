package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.core.Holder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Vanilla flat foundation and cap keep the heightmaps correct. Only write inside this chunk. */
final class BackroomsGenerator extends FlatLevelSource {
    private final BackroomsLayout layout;
    final BackroomsLevel level;
    private final long seed;

    BackroomsGenerator(RegistryAccess registries, long seed, BackroomsLevel level, boolean extras) {
        super(settings(registries, level));
        this.level = level;
        this.seed = seed;
        layout = level == BackroomsLevel.LOBBY ? new BackroomsLayout(seed, extras) : null;
    }

    private static FlatLevelGeneratorSettings settings(RegistryAccess registries, BackroomsLevel level) {
        var biome = registries.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID);
        var settings = new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct()), biome, List.of());
        settings.getLayersInfo().addAll(List.of(
                new FlatLayerInfo(1, Blocks.BEDROCK),
                new FlatLayerInfo(1, level.floor),
                new FlatLayerInfo(level.height, Blocks.AIR),
                new FlatLayerInfo(1, level.ceiling),
                new FlatLayerInfo(1, Blocks.BEDROCK)));
        settings.updateLayers();
        return settings;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender, RandomState random,
            StructureManager structures, BiomeManager biomes, WorldGenRegion region, Set<Holder<Biome>> neighbors) {
        return super.buildTerrain(chunk, blender, random, structures, biomes, region, neighbors)
                .thenApply(this::furnish);
    }

    private ChunkAccess furnish(ChunkAccess chunk) {
        if (level != BackroomsLevel.LOBBY) {
            new BackroomsRooms(chunk, seed, level).build();
            return chunk;
        }
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        int side = BackroomsLayout.SIDE;
        var room = layout.room(Math.floorDiv(x0, side), Math.floorDiv(z0, side));
        var pos = new BlockPos.MutableBlockPos();
        int feet = chunk.getMinY() + 2;
        for (int z = z0; z < z0 + 16; ++z) {
            for (int x = x0; x < x0 + 16; ++x) {
                int u = Math.floorMod(x, side), v = Math.floorMod(z, side);
                if (room.wall(u, v)) {
                    for (int y = feet; y < feet + 4; ++y)
                        chunk.setBlockState(pos.set(x, y, z), Blocks.STRIPPED_BAMBOO_BLOCK.defaultBlockState());
                } else if ((u % 6 == 2 || u % 6 == 3) && v % 6 == 2) {
                    chunk.setBlockState(pos.set(x, feet + 4, z), Blocks.OCHRE_FROGLIGHT.defaultBlockState());
                }
            }
        }
        return chunk;
    }
}
