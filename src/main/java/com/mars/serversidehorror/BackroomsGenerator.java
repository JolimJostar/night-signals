package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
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
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Only writes the generating chunk. Old pre-0.4.53 dimensions remain exit-only. */
final class BackroomsGenerator extends FlatLevelSource {
    static final int SIDE = 48;
    static final int BOILER_Y = -12;
    final BackroomsLevel level;
    private final long seed;

    BackroomsGenerator(RegistryAccess registries, long seed, BackroomsLevel level) {
        super(settings(registries, level != null));
        this.level = level;
        this.seed = seed;
    }

    private static FlatLevelGeneratorSettings settings(RegistryAccess registries, boolean active) {
        var biome = registries.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID);
        var settings = new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct()), biome, List.of());
        // The original dimension is solid through Y=47. The vanilla Overworld type begins at -64.
        // Older saves keep an exit-only dimension with solid footing at their original Y=-62.
        settings.getLayersInfo().add(new FlatLayerInfo(active ? 112 : 2, Blocks.BEDROCK));
        settings.updateLayers();
        return settings;
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender, RandomState random,
            StructureManager structures, BiomeManager biomes, WorldGenRegion region, Set<Holder<Biome>> neighbors) {
        var terrain = super.buildTerrain(chunk, blender, random, structures, biomes, region, neighbors);
        if (level == null) return terrain;
        return terrain.thenApply(this::place);
    }

    private ChunkAccess place(ChunkAccess chunk) {
        if (level == BackroomsLevel.LOBBY) {
            LobbyLayout.generate(chunk, seed);
        } else {
            // The hotel threshold's backing block is embedded in the boiler ceiling.
            if (level == BackroomsLevel.HOTEL)
                new BackroomsWings(chunk, seed, BackroomsWings.Floor.BOILER).build();
            new BackroomsWings(chunk, seed, BackroomsWings.Floor.valueOf(level.name())).build();
        }
        return chunk;
    }
}
