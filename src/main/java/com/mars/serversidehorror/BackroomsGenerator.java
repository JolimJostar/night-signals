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

/** A chunk-local adapter for the upstream 48-block grid. Adjacent chunks select the
 * same plan without a shared RNG, persistent marker blocks or writes to neighbours. */
final class BackroomsGenerator extends FlatLevelSource {
    final BackroomsLevel level;
    final VanillaBackrooms source;
    private final long seed;

    BackroomsGenerator(RegistryAccess registries, long seed, BackroomsLevel level, VanillaBackrooms source) {
        super(settings(registries, source != null));
        this.level = level;
        this.seed = seed;
        this.source = source;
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
        if (source == null) return terrain;
        return terrain.thenApply(this::place);
    }

    private ChunkAccess place(ChunkAccess chunk) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        int side = VanillaBackrooms.SIDE;
        int rx = Math.floorDiv(x0,side), rz = Math.floorDiv(z0,side);
        var pos = new BlockPos.MutableBlockPos();
        for (var piece : source.plan(level, seed, rx, rz)) {
            int px = rx * side + piece.x(), pz = rz * side + piece.z();
            int width = piece.template().width;
            for (int z = Math.max(z0,pz); z < Math.min(z0+16,pz+width); z++)
                for (int x = Math.max(x0,px); x < Math.min(x0+16,px+width); x++)
                    for (int y = 0; y < piece.template().height; y++) {
                        var state = piece.state(x-px,y,z-pz);
                        chunk.setBlockState(pos.set(x,piece.y()+y,z), state);
                    }
        }
        return chunk;
    }
}
