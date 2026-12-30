package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

import static net.minecraft.world.level.block.Blocks.*;

/** A 48-block entrance, suites and free-form halls. Each plan owns exactly one chunk. */
final class LobbyLayout {
    private static final int SIDE = 16;
    private static final int FEET = 2;
    private static final int CENTER = 8 + 8 * SIDE;
    private final boolean[] walls = new boolean[SIDE * SIDE];
    private final XoroshiroRandomSource random;
    private final int cx, cz;
    private final long seed;
    private final boolean spawn, suite;
    private final Palette palette;

    private record Palette(Block wall, Block trim, Block floor, Block ceiling, Block lamp) {}
    private static final Palette GOLD = new Palette(STRIPPED_BIRCH_LOG, CUT_SANDSTONE,
            WOOL.yellow(), POLISHED_DIORITE, OCHRE_FROGLIGHT);
    private static final Palette RUST = new Palette(STRIPPED_ACACIA_LOG, RED_SANDSTONE,
            WOOL.orange(), POLISHED_DIORITE, OCHRE_FROGLIGHT);
    private static final Palette STONE = new Palette(COBBLESTONE, STONE_BRICKS,
            SMOOTH_STONE, POLISHED_ANDESITE, SEA_LANTERN);
    private static final Palette WOOD = new Palette(OAK_LOG, DARK_OAK_PLANKS,
            OAK_PLANKS, BIRCH_PLANKS, SHROOMLIGHT);

    LobbyLayout(long seed, int cx, int cz) {
        this.seed = seed;
        this.cx = cx;
        this.cz = cz;
        int rx = Math.floorDiv(cx, 3), rz = Math.floorDiv(cz, 3);
        spawn = rx == 0 && rz == 0;
        random = new XoroshiroRandomSource(mix(seed, cx, cz));
        var zone = new XoroshiroRandomSource(mix(~seed, rx, rz));
        suite = !spawn && zone.nextInt(3) == 0;
        palette = spawn || suite ? GOLD : switch (zone.nextInt(12)) {
            case 0 -> RUST;
            case 1 -> STONE;
            case 2 -> WOOD;
            default -> GOLD;
        };
        if (spawn) atrium();
        else if (suite) rooms();
        else halls();
        connect();
    }

    private static long mix(long seed, int x, int z) {
        return seed ^ (long)x * 0x632be59bd9b4e019L ^ (long)z * 0x9e3779b97f4a7c15L;
    }

    boolean wall(int x, int z) { return walls[x + z * SIDE]; }
    boolean suite() { return suite; }

    private void rect(int x, int z, int w, int d, boolean solid) {
        for (int i=x; i<x+w; i++) for (int j=z; j<z+d; j++) walls[i + j*SIDE] = solid;
    }

    private void atrium() {
        // Leave the middle 20 by 20 entirely clear. Broad openings lead into all four wings.
        for (int z=0;z<16;z++) for (int x=0;x<16;x++) {
            int u = Math.min(cx*16+x,47-cx*16-x), v = Math.min(cz*16+z,47-cz*16-z);
            boolean column = (u==11 || u==12) && (v==11 || v==12);
            boolean wing = (u==5 && v>=4 && v<=14) || (v==5 && u>=4 && u<=14);
            walls[x+z*16] = column || wing;
        }
    }

    private void rooms() {
        // Connected side rooms with offset doorways, occasional paired partitions and alcoves.
        int a = random.nextInt(5,11), b = random.nextInt(5,11);
        rect(a,0,1,16,true);
        rect(a,1,1,3,false);
        rect(a,12,1,3,false);
        rect(0,b,16,1,true);
        rect(1,b,3,1,false);
        rect(12,b,3,1,false);
        if (random.nextBoolean()) rect(a+2,0,1,b-2,true);
        if (random.nextBoolean()) rect(0,b+2,a-2,1,true);
        if (random.nextBoolean()) rect(12,12,2,2,true);
    }

    private void halls() {
        // Sixteen independently oriented four-block bays. Occasionally repeat one motif.
        int repeat = random.nextInt(20) == 0 ? random.nextInt(2) : -1;
        for (int z=0; z<16; z+=4) for (int x=0; x<16; x+=4) {
            int type = repeat < 0 ? random.nextInt(7) : repeat;
            int turn = random.nextInt(4);
            for (int u=0;u<4;u++) for (int v=0;v<4;v++) {
                boolean solid = switch (type) {
                    case 0 -> false;
                    case 1 -> (u==1 || u==2) && (v==1 || v==2);
                    case 2 -> u==0 || v==0;
                    case 3 -> v==1;
                    case 4 -> u==3 && v<3;
                    case 5 -> u<2 && v<3;
                    default -> v==0 || u==1 && v<3;
                };
                int i=u, j=v;
                for (int r=0;r<turn;r++) { int old=i; i=3-j; j=old; }
                walls[x+i+(z+j)*16] = solid;
            }
        }
    }

    private void connect() {
        rect(6,6,4,4,false);
        if (spawn) return;
        // Two sides of a seam derive the same three-block opening without reading neighbours.
        for (int side=0;side<4;side++) {
            int ex=cx+(side==1?1:0), ez=cz+(side==3?1:0);
            int gate = 2 + Math.floorMod(mix(seed + side/2, ex, ez) >>> 16, 10);
            int edge = (side&1)==0 ? 0 : 13;
            if (side<2) rect(edge,gate,3,3,false);
            else rect(gate,edge,3,3,false);
            if (flood()[side<2 ? edge+16*gate : gate+16*edge]) continue;
            int start = Math.min(gate,7), length = Math.abs(gate-7)+3;
            int from = Math.min(edge,7), distance = Math.abs(edge-7)+3;
            if (side<2) {
                rect(from,gate,distance,3,false);
                rect(7,start,3,length,false);
            } else {
                rect(gate,from,3,distance,false);
                rect(start,7,length,3,false);
            }
        }
        var open=flood();
        for (int i=0;i<open.length;i++) walls[i] = !open[i];
    }

    private boolean[] flood() {
        var seen = new boolean[256];
        var queue = new int[256];
        queue[0]=CENTER;
        seen[CENTER]=true;
        int end=1;
        for (int i=0;i<end;i++) {
            int at=queue[i];
            for (int n=0;n<4;n++) {
                int to = switch(n) { case 0 -> at-16; case 1 -> at+16;
                    case 2 -> at%16==0 ? -1 : at-1; default -> at%16==15 ? -1 : at+1; };
                if (to<0 || to>=256 || walls[to] || seen[to]) continue;
                seen[to]=true;
                queue[end++]=to;
            }
        }
        return seen;
    }

    static void generate(ChunkAccess chunk, long seed) {
        var cp = chunk.getPos();
        var plan = new LobbyLayout(seed, cp.x(), cp.z());
        var style = plan.palette;
        int height = plan.spawn ? 6 : 4;
        var pos = new BlockPos.MutableBlockPos();
        boolean portal = !plan.spawn && Math.floorMod(cp.x(),3)==1 && Math.floorMod(cp.z(),3)==1;
        for (int z=0;z<16;z++) for (int x=0;x<16;x++) {
            int wx=cp.getMinBlockX()+x, wz=cp.getMinBlockZ()+z;
            boolean wall=plan.wall(x,z);
            boolean strip=(wx&3)==1 && ((wz&3)==1 || (wz&3)==2);
            boolean threshold = portal && x>=7 && x<=8 && z>=6 && z<=7;
            if (threshold) chunk.setBlockState(pos.set(wx,0,wz),CRYING_OBSIDIAN.defaultBlockState());
            boolean lamp = portal && (x==6 || x==9) && z>=6 && z<=7;
            Block floor = threshold ? CONCRETE.black() : lamp ? OCHRE_FROGLIGHT : style.floor;
            chunk.setBlockState(pos.set(wx,1,wz),floor.defaultBlockState());
            for (int y=0;y<height;y++) {
                Block block = !wall ? AIR : y==0 || y==height-1 ? style.trim : style.wall;
                chunk.setBlockState(pos.set(wx,FEET+y,wz),block.defaultBlockState());
            }
            Block ceiling=strip && !wall ? style.lamp : style.ceiling;
            chunk.setBlockState(pos.set(wx,FEET+height,wz),ceiling.defaultBlockState());
        }
    }
}
