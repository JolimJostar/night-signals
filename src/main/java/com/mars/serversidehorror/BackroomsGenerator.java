package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** A chunk-local adapter for the upstream 48-block grid. Adjacent chunks select the
 * same plan without shared random state or writes to neighbours. */
final class BackroomsGenerator extends FlatLevelSource {
    static final int BEDROCK_LAYERS = 112;
    final BackroomsLevel level;
    final VanillaBackrooms source;
    final LobbyRoutes routes;
    private final long seed;
    private final LobbyFragments fragments;
    private static final int MAX_PLANS = 128;
    private final LinkedHashMap<Long, List<VanillaBackrooms.Piece>> plans = new LinkedHashMap<>(32, .75f, true);

    BackroomsGenerator(RegistryAccess registries, long seed, BackroomsLevel level, VanillaBackrooms source,
                       LobbyFragments fragments) {
        super(settings(registries));
        this.fragments = fragments;
        this.level = level;
        this.seed = seed;
        this.source = source;
        routes = source!=null && level==BackroomsLevel.LOBBY ? new LobbyRoutes(source,seed,fragments) : null;
    }

    private static FlatLevelGeneratorSettings settings(RegistryAccess registries) {
        var biome = registries.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID);
        var settings = new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct()), biome, List.of());
        // The original dimension is solid through Y=47. The vanilla Overworld type begins at -64.
        settings.getLayersInfo().add(new FlatLayerInfo(BEDROCK_LAYERS, Blocks.BEDROCK));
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

    // Nine chunks share a room. Cache only seeded plans, scoped to this visit and level.
    // No world or chunk reads occur under this lock.
    private synchronized List<VanillaBackrooms.Piece> plan(int rx, int rz) {
        long key = ChunkPos.pack(rx, rz);
        var plan = plans.get(key);
        if (plan == null) {
            plan = source.plan(level, seed, rx, rz);
            if (plans.size() >= MAX_PLANS) plans.pollFirstEntry();
            plans.put(key, plan);
        }
        return plan;
    }

    // Return template fixtures, independent of any later construction in the visit.
    List<BlockPos> lamps(int rx, int rz) {
        var fixtures = new java.util.ArrayList<BlockPos>();
        int side = VanillaBackrooms.SIDE;
        if (rx == 1 && rz == 0) {
            for (int x = 2; x < side; x += 4) for (int z = 2; z < side; z += 4)
                fixtures.add(new BlockPos(side + x, 8, z));
            return fixtures;
        }
        var piece = plan(rx, rz).getFirst();
        for (int x = 0; x < side; x++) for (int z = 0; z < side; z++) {
            for (int y = 5; y <= 6; y++) {
                int v = y - piece.y();
                if (v >= 0 && v < piece.template().height && piece.state(x, v, z).is(Blocks.REDSTONE_LAMP))
                    fixtures.add(new BlockPos(rx * side + x, y, rz * side + z));
            }
        }
        return fixtures;
    }

    boolean exitAt(BlockPos pos) {
        if (source == null) return false;
        int side = VanillaBackrooms.SIDE;
        if (level == BackroomsLevel.LOBBY && Math.floorDiv(pos.getX(),side)==1
                && Math.floorDiv(pos.getZ(),side)==0) return false;
        var piece = plan(Math.floorDiv(pos.getX(), side), Math.floorDiv(pos.getZ(), side)).getFirst();
        int y = pos.getY() - piece.y();
        return piece.template().exits && y >= 0 && y < piece.template().height
                && piece.state(Math.floorMod(pos.getX(), side), y, Math.floorMod(pos.getZ(), side)).is(Blocks.STRUCTURE_VOID);
    }

    private ChunkAccess place(ChunkAccess chunk) {
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        int side = VanillaBackrooms.SIDE;
        int rx = Math.floorDiv(x0,side), rz = Math.floorDiv(z0,side);
        if (level == BackroomsLevel.LOBBY && rx == 1 && rz == 0) {
            BedRoom.generate(chunk, x0, z0);
            return chunk;
        }
        var pos = new BlockPos.MutableBlockPos();
        var plan = plan(rx, rz);
        for (var piece : plan) {
            int px = rx * side + piece.x(), pz = rz * side + piece.z();
            int width = piece.template().width;
            for (int z = Math.max(z0,pz); z < Math.min(z0+16,pz+width); z++)
                for (int x = Math.max(x0,px); x < Math.min(x0+16,px+width); x++)
                    for (int y = 0; y < piece.template().height; y++) {
                        var state = piece.state(x-px,y,z-pz);
                        chunk.setBlockState(pos.set(x,piece.y()+y,z), state);
                        if (state.getBlock() instanceof SignBlock sign) {
                            var entity = sign.newBlockEntity(pos.immutable(), state);
                            var text = piece.template().signs.get(piece.index(x-px,y,z-pz));
                            entity.applyComponents(text, DataComponentPatch.EMPTY);
                            chunk.setBlockEntity(entity);
                        }
                    }
        }
        if (level == BackroomsLevel.LOBBY && (rx!=0 || rz!=0)) {
            if (!plan.getFirst().template().exits) fragments.scatter(chunk,seed,rx,rz);
            routes.place(chunk,rx,rz);
        }
        return chunk;
    }
}
