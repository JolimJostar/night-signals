package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

import static net.minecraft.world.level.block.Blocks.*;

/**
 * Four 16x16 bays face the shared aisles of each 32x32 room. Coordinates here run
 * from the outer corner toward the centre. Each invocation writes one chunk only.
 * Heights are relative to the walkable floor (-1). Keep routes across all four sides.
 */
final class BackroomsWings {
    enum Floor {
        GARAGE(POLISHED_ANDESITE, SMOOTH_STONE, 5),
        UTILITY(STONE_BRICKS, TUFF_BRICKS, 5),
        STATION(DEEPSLATE_TILES, POLISHED_BASALT, 8),
        OFFICE(WOOL.lightGray(), SMOOTH_QUARTZ, 4),
        HOTEL(DARK_OAK_PLANKS, CUT_SANDSTONE, 8),
        BOILER(POLISHED_BLACKSTONE_BRICKS, DEEPSLATE_BRICKS, 12);

        final Block floor, ceiling;
        final int height;
        Floor(Block floor, Block ceiling, int height) {
            this.floor = floor;
            this.ceiling = ceiling;
            this.height = height;
        }
    }
    private static final Block COPPER = CUT_COPPER.waxed().unaffected();
    private static final Block PATINA = CUT_COPPER.waxed().oxidized();
    private static final Block GRATE = COPPER_GRATE.waxed().exposed();
    private static final Block DARK = POLISHED_BLACKSTONE;
    private final ChunkAccess chunk;
    private final Floor level;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private final int x0, z0, dx, dz, feet;
    private final XoroshiroRandomSource random;
    private final boolean entry;

    BackroomsWings(ChunkAccess chunk, long seed, Floor level) {
        this.chunk = chunk;
        this.level = level;
        ChunkPos cp = chunk.getPos();
        dx = (cp.x() & 1) == 0 ? 1 : -1;
        dz = (cp.z() & 1) == 0 ? 1 : -1;
        x0 = cp.getMinBlockX() + (dx < 0 ? 15 : 0);
        z0 = cp.getMinBlockZ() + (dz < 0 ? 15 : 0);
        feet = level == Floor.BOILER ? BackroomsGenerator.BOILER_Y : level == Floor.OFFICE ? 1 : 2;
        random = new XoroshiroRandomSource(seed ^ cp.pack() ^ (0x9e3779b97f4a7c15L * level.ordinal()));
        entry = x0 == 0 && z0 == 0;
    }

    void build() {
        box(level.floor, 0,-1,0, 15,-1,15);
        box(AIR, 0,0,0, 15,level.height-1,15);
        box(level.ceiling, 0,level.height,0, 15,level.height,15);
        switch (level) {
            case GARAGE -> garage();
            case UTILITY -> utility();
            case STATION -> station();
            case OFFICE -> office();
            case HOTEL -> hotel();
            case BOILER -> boiler();
        }
        breakSightLines();
        // An aisle is open in every bay. One threshold per 32-block group, away from arrivals.
        if (dx == 1 && dz == 1) {
            for (int z = 8; z <= 9; z++) {
                put(CRYING_OBSIDIAN, 14,-2,z);
                put(CONCRETE.black(), 14,-1,z);
                put(OCHRE_FROGLIGHT, 13,-1,z);
                put(OCHRE_FROGLIGHT, 15,-1,z);
            }
        }
    }

    // Stagger obstructions across the central aisles without cutting off the cross streets.
    // The outer lane at local coordinate 14 stays continuous around each obstruction.
    private void breakSightLines() {
        if (entry || level == Floor.GARAGE) return;
        Block pillar = switch (level) {
            case UTILITY -> TUFF_BRICKS;
            case STATION -> POLISHED_BASALT;
            case OFFICE -> SMOOTH_QUARTZ;
            case HOTEL -> STRIPPED_DARK_OAK_WOOD;
            case BOILER -> BRICKS;
            case GARAGE -> STONE;
        };
        if (random.nextBoolean()) {
            int z = 5 + random.nextInt(5);
            box(pillar, 15,0,z, 15,level.height-1,z+2);
            if (level == Floor.HOTEL) put(SHROOMLIGHT, 15,2,z);
        }
        if (random.nextBoolean()) {
            int x = 5 + random.nextInt(5);
            box(pillar, x,0,15, x+2,level.height-1,15);
            if (level == Floor.BOILER) box(COPPER, x,0,15, x,8,15);
        }
    }

    private void put(Block block, int x, int y, int z) {
        chunk.setBlockState(pos.set(x0 + x * dx, feet + y, z0 + z * dz), block.defaultBlockState());
    }

    private void box(Block block, int x1, int y1, int z1, int x2, int y2, int z2) {
        for (int x = x1; x <= x2; x++) for (int z = z1; z <= z2; z++)
            for (int y = y1; y <= y2; y++) put(block, x, y, z);
    }

    // Painted concrete, expansion joints, lines of fluorescent tubes and loading pens.
    private void garage() {
        Block stripe = random.nextBoolean() ? CONCRETE.yellow() : CONCRETE.orange();
        box(CONCRETE.gray(), 0,-1,0, 0,-1,15);
        for (int z = 0; z <= 12; z += 4) box(CONCRETE.white(), 3,-1,z, 10,-1,z);
        box(CONCRETE.yellow(), 12,-1,0, 12,-1,15);
        box(CONCRETE.white(), 15,-1,4, 15,-1,8);
        put(CONCRETE.white(), 14,-1,7);
        box(SMOOTH_STONE, 0,4,3, 15,4,4);
        box(SMOOTH_STONE, 0,4,12, 15,4,12);
        for (int x : new int[]{2, 10}) {
            for (int z : new int[]{3, 11}) {
                box(STONE, x,0,z, x+1,3,z+1);
                box(stripe, x,1,z, x+1,1,z+1);
                box(DARK, x,0,z, x+1,0,z+1);
            }
        }
        box(SEA_LANTERN, 13,5,6, 13,5,9);
        if (random.nextInt(4) != 0) box(SEA_LANTERN, 6,5,6, 6,5,8);
        switch (entry ? 0 : random.nextInt(4)) {
            case 0 -> {
                // Glazed attendant booth, open toward the road.
                box(CONCRETE.blue(), 2,0,4, 8,0,10);
                box(STAINED_GLASS.lightBlue(), 2,1,4, 8,2,10);
                box(SMOOTH_STONE, 2,3,4, 8,3,10);
                box(AIR, 3,0,5, 7,2,9);
                box(AIR, 8,0,6, 8,2,7);
                box(DARK_OAK_SLAB, 3,0,5, 6,0,5);
                put(SEA_LANTERN, 5,3,7);
            }
            case 1 -> {
                box(CONCRETE.lightGray(), 0,0,4, 9,3,4);
                box(stripe, 0,1,4, 9,1,4);
                box(CONCRETE.lightGray(), 0,0,5, 0,4,10);
                box(POLISHED_ANDESITE, 1,0,6, 1,2,9);
            }
            case 2 -> {
                for (int z = 5; z <= 9; z += 2)
                    box(z == 7 ? SPRUCE_PLANKS : DARK_OAK_PLANKS, 4,0,z, 6,random.nextInt(3),z+1);
            }
            default -> { /* empty parking bays */ }
        }
    }

    // Narrow service tunnels with bends, low brick arches and paired supply/return pipes.
    private void utility() {
        int gap = 3 + random.nextInt(6);
        box(TUFF_BRICKS, 0,0,0, 12,4,0);
        box(STONE_BRICKS, 0,0,1, 0,4,12);
        box(CRACKED_STONE_BRICKS, 11,0,1, 11,4,12);
        box(AIR, 11,0,gap, 11,2,gap+2);
        box(BRICKS, 1,0,11, 10,4,11);
        box(AIR, 4,0,11, 6,2,11);
        box(GRATE, 14,-1,0, 14,-1,15);
        box(GRATE, 0,-1,14, 13,-1,14);
        for (int z : new int[]{1, 7, 12}) {
            box(DEEPSLATE_BRICKS, 12,3,z, 15,4,z);
            box(DEEPSLATE_BRICKS, 12,0,z, 12,2,z);
            put(SHROOMLIGHT, 14,3,z);
        }
        box(COPPER, 13,3,0, 13,3,15);
        box(PATINA, 15,4,0, 15,4,15);
        box(COPPER, 0,3,13, 13,3,13);
        box(PATINA, 0,4,15, 15,4,15);
        box(DARK, 12,0,3, 12,3,3);
        put(COPPER, 13,1,3);
        put(CONCRETE.red(), 13,2,3);
        box(PATINA, 1,0,1, 1,3,10);
        box(COPPER, 2,3,1, 9,3,1);
        box(OCHRE_FROGLIGHT, 4,5,5, 5,5,5);
        switch (random.nextInt(3)) {
            case 0 -> {
                box(BRICKS, 3,0,4, 8,4,4);
                box(BRICKS, 8,0,5, 8,4,7);
            }
            case 1 -> {
                for (int x : new int[]{3, 7}) {
                    box(DARK, x,0,3, x+1,0,7);
                    box(PATINA, x,1,3, x+1,2,7);
                    box(GRATE, x,3,3, x+1,3,7);
                }
            }
            default -> {
                box(TUFF_BRICKS, 4,0,5, 6,4,7);
                box(COPPER, 3,0,6, 3,4,6);
                box(STRIPPED_SPRUCE_LOG, 7,0,6, 7,2,6);
            }
        }
    }

    private void station() {
        box(BRICKS, 0,0,0, 0,7,12);
        box(BRICKS, 1,0,0, 12,7,0);
        for (int x : new int[]{2, 9, 13}) {
            box(DARK, x,6,0, x,6,15);
            box(x == 9 ? CONCRETE.red() : CONCRETE.black(), x,5,0, x,5,15);
            for (int z : new int[]{3, 11}) put(IRON_CHAIN, x,7,z);
        }
        box(POLISHED_BASALT, 0,7,7, 15,7,8);
        box(SEA_LANTERN, 14,6,7, 15,6,8);
        for (int i = 0; i < 12; ++i) {
            put(i % 2 == 0 ? CONCRETE.yellow() : DARK, 12,-1,i);
            put(i % 2 == 0 ? DARK : CONCRETE.yellow(), i,-1,12);
        }
        // Switchboard with recessed status lights.
        box(POLISHED_ANDESITE, 2,0,1, 10,3,1);
        for (int x = 2; x <= 10; x += 2) {
            put(CHISELED_POLISHED_BLACKSTONE, x,1,1);
            put(random.nextBoolean() ? SHROOMLIGHT : VERDANT_FROGLIGHT, x,2,1);
            put(STAINED_GLASS.orange(), x,2,2);
        }
        int banks = entry || random.nextBoolean() ? 2 : 1;
        for (int i = 0; i < banks; ++i) {
            int x = banks == 1 ? 5 : 2 + 6 * i;
            int z = 4 + random.nextInt(2);
            box(POLISHED_BASALT, x,0,z, x+3,0,z+5);
            box(CONCRETE.gray(), x,1,z, x+3,3,z+5);
            for (int k = z; k <= z+5; k+=2) box(GRATE, x,1,k, x+3,3,k);
            box(DARK, x,4,z, x+3,4,z+5);
            for (int k : new int[]{x+1, x+2}) {
                box(QUARTZ_PILLAR, k,5,z+2, k,6,z+2);
                put(COPPER, k,7,z+2);
            }
        }
        if (random.nextBoolean()) box(BRICKS, 2,0,12, 7,5,12);
    }

    private void office() {
        // A bright false exterior behind a strip of windows and mullions.
        box(SMOOTH_QUARTZ, 0,0,0, 11,3,0);
        box(SEA_LANTERN, 2,1,0, 10,2,0);
        box(STAINED_GLASS.lightBlue(), 2,1,1, 10,2,1);
        box(SMOOTH_QUARTZ, 2,0,1, 10,0,1);
        for (int x = 2; x <= 10; x+=4) box(CONCRETE.lightGray(), x,1,1, x,2,1);
        box(WOOL.gray(), 13,-1,0, 15,-1,15);
        box(WOOL.gray(), 0,-1,13, 12,-1,15);
        for (int x = 2; x < 16; x+=6) for (int z = 3; z < 16; z+=6)
            if (random.nextInt(5) != 0 || x == 14) box(SEA_LANTERN, x,4,z, x+1,4,z);
        box(QUARTZ_PILLAR, 12,0,12, 12,3,12);
        int furnishing = entry ? 0 : random.nextInt(4);
        if (furnishing == 0 || furnishing == 1) {
            Block divider = furnishing == 0 ? WOOL.cyan() : WOOL.blue();
            for (int x : new int[]{2, 8}) for (int z : new int[]{4, 9}) {
                if (furnishing == 1 && x == 8 && z == 4) continue;
                box(divider, x,0,z, x+3,1,z);
                box(divider, x,0,z+1, x,1,z+3);
                box(BIRCH_PLANKS, x+1,0,z+1, x+3,0,z+1);
                put(CONCRETE.black(), x+2,1,z+1);
                put(DARK_OAK_STAIRS, x+2,0,z+3);
            }
        } else if (furnishing == 2) {
            // Glass conference room with a gap on the short side.
            box(STAINED_GLASS.gray(), 1,0,3, 1,3,12);
            box(STAINED_GLASS.gray(), 2,0,12, 11,3,12);
            box(STAINED_GLASS.gray(), 11,0,3, 11,3,11);
            box(AIR, 11,0,6, 11,2,8);
            box(DARK_OAK_PLANKS, 5,0,4, 7,0,10);
            for (int z = 4; z <= 10; z+=2) {
                put(CONCRETE.gray(), 4,0,z);
                put(CONCRETE.gray(), 8,0,z);
            }
            box(CONCRETE.black(), 2,1,5, 2,2,9);
        } else {
            box(CONCRETE.white(), 0,0,5, 9,3,5);
            box(CONCRETE.white(), 9,0,6, 9,3,10);
            box(SMOOTH_STONE, 2,0,7, 5,1,7);
            box(SMOOTH_STONE_SLAB, 2,2,7, 5,2,7);
            box(CONCRETE.white(), 2,0,11, 6,3,11);
        }
    }

    private void hotel() {
        // Gold-edged runners, timber dado, coffered ceiling and paired arches.
        for (int i = 0; i <= 15; i++) {
            box(WOOL.red(), 13,-1,i, 15,-1,i);
            box(WOOL.red(), i,-1,13, i,-1,15);
            if (i < 13) {
                put(WOOL.yellow(), 12,-1,i);
                put(WOOL.yellow(), i,-1,12);
            }
        }
        for (int i = 0; i < 16; i+=4) {
            put(WOOL.brown(), 15,-1,i);
            put(WOOL.brown(), i,-1,15);
            box(DARK_OAK_PLANKS, 0,7,i, 15,7,i);
            box(DARK_OAK_PLANKS, i,7,0, i,7,15);
        }
        box(CUT_SANDSTONE, 0,0,0, 0,7,11);
        box(CUT_SANDSTONE, 1,0,0, 11,7,0);
        box(STRIPPED_DARK_OAK_WOOD, 0,0,0, 0,1,11);
        box(STRIPPED_DARK_OAK_WOOD, 1,0,0, 11,1,0);
        for (int i : new int[]{1, 11}) {
            hotelPillar(11,i);
            hotelPillar(i,11);
            box(DARK_OAK_PLANKS, 12,6,i, 15,7,i);
            box(DARK_OAK_PLANKS, i,6,12, i,7,15);
            box(SMOOTH_SANDSTONE, 12,5,i, 13,5,i);
            box(SMOOTH_SANDSTONE, i,5,12, i,5,13);
        }
        // One chandelier straddles the four bays at the centre.
        box(IRON_CHAIN, 15,5,15, 15,7,15);
        box(COPPER, 13,4,15, 15,4,15);
        box(COPPER, 15,4,13, 15,4,14);
        put(OCHRE_FROGLIGHT, 13,5,15);
        put(OCHRE_FROGLIGHT, 15,5,13);
        put(OCHRE_FROGLIGHT, 15,3,15);
        box(IRON_CHAIN, 6,5,6, 6,7,6);
        put(OCHRE_FROGLIGHT, 6,4,6);
        switch (entry ? 0 : random.nextInt(4)) {
            case 0 -> {
                // Reception counter and wall of dark pigeonholes.
                box(BOOKSHELF, 1,1,2, 1,3,9);
                box(STRIPPED_DARK_OAK_WOOD, 4,0,2, 5,0,9);
                box(DARK_OAK_SLAB, 4,1,2, 5,1,9);
                box(DARK_OAK_PLANKS, 2,0,9, 3,0,9);
                box(WOOL.red(), 8,0,2, 8,0,6);
                box(WOOL.red(), 9,0,2, 9,1,6);
            }
            case 1 -> {
                // Recessed guest suite with four-poster and bedside lights.
                box(MANGROVE_PLANKS, 11,0,2, 11,5,10);
                box(CUT_SANDSTONE, 1,0,11, 10,5,11);
                box(AIR, 11,0,5, 11,3,7);
                box(WOOL.white(), 3,0,2, 7,0,3);
                box(WOOL.red(), 3,0,4, 7,0,7);
                for (int x : new int[]{2, 8}) {
                    for (int z : new int[]{1, 8}) box(STRIPPED_DARK_OAK_LOG, x,0,z, x,3,z);
                    put(SHROOMLIGHT, x,1,2);
                }
                box(MANGROVE_PLANKS, 2,4,1, 8,4,8);
            }
            case 2 -> {
                box(BOOKSHELF, 1,0,2, 1,5,10);
                box(BOOKSHELF, 3,0,1, 10,5,1);
                box(BOOKSHELF, 5,0,4, 5,3,9);
                box(BOOKSHELF, 9,0,4, 9,3,9);
            }
            default -> {
                for (int x = 2; x <= 10; x++) for (int z = 2; z <= 10; z++)
                    put((x+z)%2 == 0 ? POLISHED_DIORITE : DARK, x,-1,z);
                box(DARK_OAK_PLANKS, 4,0,4, 8,0,8);
                put(OCHRE_FROGLIGHT, 6,1,6);
            }
        }
    }

    private void hotelPillar(int x, int z) {
        box(QUARTZ_PILLAR, x,0,z, x,7,z);
        put(DARK_OAK_PLANKS, x,0,z);
        put(CHISELED_SANDSTONE, x,5,z);
        put(COPPER, x,6,z);
        put(SHROOMLIGHT, x,3,z);
    }

    private void boiler() {
        // Twelve-block fire hall. Copper mains run continuously over the aisles.
        box(BRICKS, 0,0,0, 0,11,12);
        box(BRICKS, 1,0,0, 12,11,0);
        box(DEEPSLATE_BRICKS, 0,0,0, 0,1,12);
        box(DEEPSLATE_BRICKS, 1,0,0, 12,1,0);
        box(GRATE, 14,-1,0, 14,-1,15);
        box(GRATE, 0,-1,14, 13,-1,14);
        box(COPPER, 13,8,0, 13,8,15);
        box(PATINA, 0,9,13, 15,9,13);
        box(DARK, 0,10,5, 15,10,5);
        box(DARK, 5,10,0, 5,10,15);
        box(IRON_CHAIN, 14,7,5, 14,9,5);
        put(SHROOMLIGHT, 14,6,5);
        box(IRON_CHAIN, 5,6,14, 5,9,14);
        put(SHROOMLIGHT, 5,5,14);
        box(POLISHED_BASALT, 12,0,12, 12,10,12);
        box(GRATE, 11,5,0, 12,5,11);
        box(GRATE, 0,5,11, 11,5,12);
        for (int i : new int[]{2, 6, 10}) {
            box(IRON_CHAIN, 12,6,i, 12,11,i);
            box(IRON_CHAIN, i,6,12, i,11,12);
        }
        if (!entry && random.nextInt(4) == 0) {
            // Heat exchanger bay among the main boilers.
            for (int x : new int[]{3, 6, 9}) {
                box(PATINA, x,0,2, x+1,6,8);
                for (int y = 1; y < 7; y+=2) box(GRATE, x,y,2, x+1,y,8);
                box(COPPER, x,7,6, x,9,6);
                box(COPPER, x,9,7, x,9,13);
                put(SHROOMLIGHT, x,2,9);
            }
            return;
        }
        int cx = 6 + random.nextInt(2), cz = 6 + random.nextInt(2);
        int height = 6 + random.nextInt(3);
        Block casing = entry || random.nextBoolean() ? COPPER : PATINA;
        // Stepped cylindrical pressure vessel with black hoops and a tapered crown.
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
            int r = x*x + z*z;
            if (r > 18) continue;
            for (int y = 0; y <= height; y++)
                put(y == 0 || y == 4 || y == height ? DARK : casing, cx+x,y,cz+z);
            if (r <= 10) put(casing, cx+x,height+1,cz+z);
            if (r <= 4) put(DARK, cx+x,height+2,cz+z);
        }
        box(POLISHED_BASALT, cx-1,height+2,cz-1, cx+1,11,cz+1);
        box(COPPER, cx,8,cz, 13,8,cz);
        box(PATINA, cx,9,cz, cx,9,13);
        // Glowing fireboxes behind grilles are safe to approach in Survival.
        for (int d = -1; d <= 1; d++) {
            box(SHROOMLIGHT, cx+4,1,cz+d, cx+4,2,cz+d);
            box(GRATE, cx+5,1,cz+d, cx+5,2,cz+d);
            box(SHROOMLIGHT, cx+d,1,cz+4, cx+d,2,cz+4);
            box(GRATE, cx+d,1,cz+5, cx+d,2,cz+5);
        }
        put(CHISELED_QUARTZ_BLOCK, cx+4,3,cz);
        put(CHISELED_QUARTZ_BLOCK, cx,3,cz+4);
        box(COPPER, 12,0,2, 12,8,2);
        put(CONCRETE.red(), 13,2,2);
        put(CHISELED_POLISHED_BLACKSTONE, 13,1,2);
    }
}
