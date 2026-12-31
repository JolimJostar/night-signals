package com.mars.serversidehorror;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Unit;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Visit-local bearings to real drop columns, independent of chunk generation order. */
final class LobbyRoutes {
    private static final int SIDE=VanillaBackrooms.SIDE, TILE=8, CELL=8;
    private static final int TORCH_RADIUS=100;
    private static final Direction[] DIRS={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private final long seed;
    private final VanillaBackrooms source;
    private final LobbyFragments fragments;
    private final Map<Long,Grid> cache = new LinkedHashMap<>(16,.75f,true);

    LobbyRoutes(VanillaBackrooms source,long seed,LobbyFragments fragments) {
        this.source=source;
        this.seed=seed;
        this.fragments=fragments;
    }

    // The board's right edge points along the bearing. A reader behind it sees the opposite arrow.
    record Mark(BlockPos pos, BlockPos exit, int rotation, Direction facing, boolean torch) {
        int distanceSquared() { return square(exit.getX()-pos.getX())+square(exit.getZ()-pos.getZ()); }

        String arrow(boolean back) {
            boolean right = facing==null || facing==Direction.fromYRot(rotation*22.5);
            return right!=back ? "--->" : "<---";
        }
    }

    static int spacing(int distance,Random r) {
        return distance<50 ? r.nextInt(10,16) : distance<100 ? r.nextInt(20,31)
                : distance<250 ? r.nextInt(25,46) : distance<400 ? r.nextInt(35,56) : r.nextInt(45,71);
    }

    // One opportunity per 8x8 patch with a usable wall. Test the torch itself, never the room center.
    static int chance(int squared) {
        if (squared>square(TORCH_RADIUS)) return 0;
        return squared>square(75) ? 6 : squared>square(50) ? 12 : squared>square(25) ? 25 : 50;
    }

    private static int square(int n) { return n*n; }
    private static long key(int x,int z) { return ((long)x<<32) ^ (z&0xffffffffL); }
    private static boolean reserved(int x,int z) { return z==0 && (x==0 || x==1); }

    synchronized List<Mark> marks(int rx,int rz) {
        if (reserved(rx,rz)) return List.of();
        int tx=Math.floorDiv(rx+4,TILE)*TILE-4, tz=Math.floorDiv(rz+4,TILE)*TILE-4;
        long key=key(tx,tz);
        var tile=cache.get(key);
        if (tile==null) {
            tile = new Grid(tx,tz, Math.max(Math.abs(tx+4),Math.abs(tz+4))<=8 ? 13 : 7);
            if (cache.size()>=16) cache.remove(cache.keySet().iterator().next());
            cache.put(key,tile);
        }
        return tile.room(rx,rz);
    }

    private static SignText text(String arrow) {
        var lines=List.of("",Text.pick("EXIT","ВЫХОД"),arrow,"");
        return new LobbyFragments.Message(lines,lines).text();
    }

    void place(ChunkAccess chunk,int rx,int rz) {
        for (var mark : marks(rx,rz)) {
            var pos=mark.pos;
            if (pos.getX()>>4 != chunk.getPos().getMinBlockX()>>4
                    || pos.getZ()>>4 != chunk.getPos().getMinBlockZ()>>4
                    || !chunk.getBlockState(pos).isAir()) continue;
            boolean standing=mark.facing==null;
            var support=standing ? pos.below() : pos.relative(mark.facing.getOpposite());
            if (!chunk.getBlockState(support).isSolidRender()
                    || !chunk.getBlockState(standing ? pos.above() : pos.below()).isAir()) continue;
            var state=standing ? Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION,mark.rotation)
                    : (mark.torch ? Blocks.WALL_TORCH : Blocks.OAK_WALL_SIGN).defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING,mark.facing);
            chunk.setBlockState(pos,state);
            if (mark.torch) continue;
            var entity=((SignBlock)state.getBlock()).newBlockEntity(pos,state);
            var data=DataComponentMap.builder().set(DataComponents.SIGN_TEXT_FRONT,text(mark.arrow(false)))
                    .set(DataComponents.WAXED,Unit.INSTANCE);
            if (standing) data.set(DataComponents.SIGN_TEXT_BACK,text(mark.arrow(true)));
            entity.applyComponents(data.build(),DataComponentPatch.EMPTY);
            chunk.setBlockEntity(entity);
        }
    }

    private final class Grid {
        private final int x0,z0,x1,z1;
        private final List<BlockPos> drops=new ArrayList<>();
        private final Map<Long,List<Mark>> rooms=new HashMap<>();

        Grid(int tx,int tz,int pad) {
            x0=(tx-pad)*SIDE; z0=(tz-pad)*SIDE;
            x1=(tx+TILE+pad)*SIDE; z1=(tz+TILE+pad)*SIDE;
            for (int rz=tz-pad;rz<tz+TILE+pad;rz++) for (int rx=tx-pad;rx<tx+TILE+pad;rx++) {
                if (reserved(rx,rz)) continue;
                var piece=source.plan(BackroomsLevel.LOBBY,seed,rx,rz).getFirst();
                if (!piece.template().exits) continue;
                int v=2-piece.y();
                for (int z=0;z<SIDE;z++) for (int x=0;x<SIDE;x++) {
                    if (!piece.state(x,v,z).isAir() || !piece.state(x,v+1,z).isAir()) continue;
                    for (int y=v-1;y>=0;y--) {
                        var state=piece.state(x,y,z);
                        if (state.is(Blocks.STRUCTURE_VOID)) drops.add(new BlockPos(rx*SIDE+x,2,rz*SIDE+z));
                        if (!state.isAir()) break;
                    }
                }
            }
        }

        private BlockPos nearest(List<BlockPos> candidates,int x,int z) {
            // An unknown drop just beyond the scanned templates must not be able to beat our choice.
            int best=square(Math.min(Math.min(x-x0+1,x1-x),Math.min(z-z0+1,z1-z)));
            BlockPos target=null;
            for (var drop : candidates) {
                int d=square(drop.getX()-x)+square(drop.getZ()-z);
                if (d<best) { best=d; target=drop; }
            }
            return target;
        }

        List<Mark> room(int rx,int rz) {
            return rooms.computeIfAbsent(key(rx,rz),ignored -> select(rx,rz));
        }

        // Keep support in the same chunk. Prefer a wall parallel to the bearing when available.
        private Direction wall(VanillaBackrooms.Piece piece,BitSet open,int u,int w,int dx,int dz) {
            int v=2-piece.y();
            Direction face=null;
            for (var side : DIRS) {
                int a=u+side.getStepX(),b=w+side.getStepZ();
                if ((a>>4)!=(u>>4) || (b>>4)!=(w>>4) || !piece.state(a,v+1,b).isSolidRender()) continue;
                if (!open.get((w-side.getStepZ())*SIDE+u-side.getStepX())) continue;
                face=side.getOpposite();
                if (face.getStepX()*dx+face.getStepZ()*dz==0) break;
            }
            return face;
        }

        private List<Mark> select(int rx,int rz) {
            int bx=rx*SIDE,bz=rz*SIDE;
            if (drops.isEmpty()) return List.of();
            var center=nearest(drops,bx+24,bz+24);

            // Beyond the nearest center distance plus the room's diagonal, no drop can win here.
            double radius=center==null ? Double.POSITIVE_INFINITY : Math.hypot(center.getX()-bx-24,center.getZ()-bz-24)+Math.hypot(SIDE,SIDE);
            var nearby=drops.stream().filter(p -> square(p.getX()-bx-24)+square(p.getZ()-bz-24)<=radius*radius).toList();
            var piece=source.plan(BackroomsLevel.LOBBY,seed,rx,rz).getFirst();
            int v=2-piece.y();
            var open=new BitSet(SIDE*SIDE);
            for (int x=0;x<SIDE;x++) for (int z=0;z<SIDE;z++)
                if (piece.state(x,v-1,z).isSolidRender() && piece.state(x,v,z).isAir() && piece.state(x,v+1,z).isAir())
                    open.set(z*SIDE+x);
            if (!piece.template().exits && !fragments.pieces().isEmpty()) {
                for (int u=0;u<SIDE;u+=16) for (int w=0;w<SIDE;w+=16)
                    fragments.scatter(bx+u,bz+w,seed,rx,rz,
                            p -> piece.state(p.getX()-bx,p.getY()-piece.y(),p.getZ()-bz),
                            (p,s) -> { if (p.getY()<=3 && !s.isAir()) open.clear((p.getZ()-bz)*SIDE+p.getX()-bx); },null);
            }

            var random=new Random(seed ^ (rx*341873128712L+rz*132897987541L));
            var signs=new ArrayList<Mark>();
            var torches=new Mark[SIDE*SIDE/(CELL*CELL)];
            var counts=new int[torches.length];
            for (int u=1;u<SIDE-1;u++) for (int w=1;w<SIDE-1;w++) {
                if (!open.get(w*SIDE+u)) continue;
                int x=bx+u,z=bz+w;
                var exit=nearest(nearby,x,z);
                if (exit==null) continue;
                int dx=exit.getX()-x,dz=exit.getZ()-z;
                Direction face=wall(piece,open,u,w,dx,dz);
                // Reservoir sampling gives every usable wall in a patch the same chance.
                if (face!=null && chance(square(dx)+square(dz))>0) {
                    int cell=w/CELL*(SIDE/CELL)+u/CELL;
                    if (random.nextInt(++counts[cell])==0)
                        torches[cell]=new Mark(new BlockPos(x,3,z),exit,0,face,true);
                }
                int rotation=RotationSegment.convertToSegment((float)Math.toDegrees(Math.atan2(dz,dx)));
                double angle=Math.toRadians(rotation*22.5);
                double cos=Math.cos(angle),sin=Math.sin(angle);
                // Move the sign site instead of rounding the arrow past the target block.
                // A 45-degree ray with |dx| and |dz| one apart only touches a corner.
                if (Math.abs(dx*sin-dz*cos) + 1e-7 >= .5*(Math.abs(sin)+Math.abs(cos))) continue;
                if (!open.get((w+Integer.signum(dz))*SIDE+u+Integer.signum(dx))) continue;
                if (face!=null && face.getStepX()*dx+face.getStepZ()*dz==0) {
                    signs.add(new Mark(new BlockPos(x,3,z),exit,rotation,face,false));
                } else {
                    int ax=(int)Math.round(-sin),az=(int)Math.round(cos);
                    if (open.get((w+az)*SIDE+u+ax) && open.get((w-az)*SIDE+u-ax))
                        signs.add(new Mark(new BlockPos(x,2,z),exit,rotation,null,false));
                }
            }
            var result=new ArrayList<Mark>();
            Collections.shuffle(signs,random);
            if (!signs.isEmpty()) {
                int spacing=spacing((int)Math.sqrt(signs.getFirst().distanceSquared()),random);
                int count=(SIDE+random.nextInt(spacing))/spacing;
                for (var sign : signs) {
                    if (count==0) break;
                    if (near(result,sign.pos,Math.min(12,spacing/2))) continue;
                    result.add(sign);
                    count--;
                }
            }
            for (var torch : torches) if (torch!=null && random.nextInt(100)<chance(torch.distanceSquared())
                    && !near(result,torch.pos,5)) result.add(torch);
            return List.copyOf(result);
        }

        private boolean near(List<Mark> marks,BlockPos p,int range) {
            for (var other : marks) if (other.pos.distSqr(p)<range*range) return true;
            return false;
        }
    }
}
