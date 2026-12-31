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
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Visit-local navigation. Plan against templates, never against loaded or neighboring chunks. */
final class LobbyRoutes {
    private static final int SIDE=48, TILE=8;
    private static final Direction[] DIRS={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    private final long seed;
    private final VanillaBackrooms source;
    private final LobbyFragments fragments;
    private final Map<Long,Map<Long,List<Mark>>> cache = new LinkedHashMap<>(16,.75f,true);

    LobbyRoutes(VanillaBackrooms source,long seed,LobbyFragments fragments) {
        this.source=source;
        this.seed=seed;
        this.fragments=fragments;
    }

    record Mark(BlockPos pos, Direction facing, Direction toward, int distance, boolean torch) {
        String arrow() { return toward==facing.getOpposite().getClockWise() ? "--->" : "<---"; }
    }

    static int spacing(int distance,Random r) {
        return distance<50 ? r.nextInt(10,16) : distance<100 ? r.nextInt(20,31)
                : distance<250 ? r.nextInt(25,46) : distance<400 ? r.nextInt(35,56) : r.nextInt(45,71);
    }

    static int chance(int d) { return d<50 ? 50 : d<100 ? 40 : d<250 ? 30 : 20; }

    private static long key(int x,int z) { return ((long)x<<32) ^ (z&0xffffffffL); }

    synchronized List<Mark> marks(int rx,int rz) {
        int tx=Math.floorDiv(rx+4,TILE)*TILE-4, tz=Math.floorDiv(rz+4,TILE)*TILE-4;
        long key=key(tx,tz);
        var tile=cache.get(key);
        if (tile==null) {
            // Cache only the finished signs. All flood-fill buffers die with the planning job.
            tile = new Grid(tx,tz, Math.max(Math.abs(tx+4),Math.abs(tz+4))<=8 ? 13 : 7).plan();
            if (cache.size()>=16) cache.remove(cache.keySet().iterator().next());
            cache.put(key,tile);
        }
        return tile.getOrDefault(key(rx,rz),List.of());
    }

    void place(ChunkAccess chunk,int rx,int rz) {
        for (var mark : marks(rx,rz)) {
            var pos=mark.pos;
            if (pos.getX()>>4 != chunk.getPos().getMinBlockX()>>4
                    || pos.getZ()>>4 != chunk.getPos().getMinBlockZ()>>4
                    || !chunk.getBlockState(pos).isAir() || !chunk.getBlockState(pos.below()).isAir()) continue;
            var support=pos.relative(mark.facing.getOpposite());
            if (!chunk.getBlockState(support).isSolidRender()) continue;
            var state=(mark.torch ? Blocks.WALL_TORCH : Blocks.OAK_WALL_SIGN).defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING,mark.facing);
            chunk.setBlockState(pos,state);
            if (mark.torch) continue;
            var entity=((SignBlock)state.getBlock()).newBlockEntity(pos,state);
            var lines=List.of("",Text.pick("EXIT","ВЫХОД"),mark.arrow(),"");
            var text=new LobbyFragments.Message(lines,lines).text();
            entity.applyComponents(DataComponentMap.builder().set(DataComponents.SIGN_TEXT_FRONT,text)
                    .set(DataComponents.WAXED,Unit.INSTANCE).build(),DataComponentPatch.EMPTY);
            chunk.setBlockEntity(entity);
        }
    }

    private final class Grid {
        private final int tx,tz,pad,width;
        private final int[] step, queue;
        private final short[] distance;
        private int end;
        private static final short WALL=-1, OPEN=Short.MAX_VALUE, UNKNOWN=-2;

        Grid(int tx,int tz,int pad) {
            this.tx=tx;
            this.tz=tz;
            this.pad=pad;
            width=(TILE+pad*2)*SIDE+2;
            step=new int[]{-width,1,width,-1};
            distance=new short[width*width];
            Arrays.fill(distance,WALL);
            queue=new int[distance.length];
        }

        int index(int x,int z) { return (z-(tz-pad)*SIDE+1)*width+x-(tx-pad)*SIDE+1; }

        private void room(int rx,int rz,VanillaBackrooms.Piece piece) {
            int offset=index(rx*SIDE,rz*SIDE);
            int v=2-piece.y();
            for (int z=0;z<SIDE;z++) for (int x=0;x<SIDE;x++) {
                int i=offset+z*width+x;
                if (rx==1 && rz==0) {
                    if (!BedRoom.wall(x,z) && !BedRoom.reserved(x,z)) distance[i]=OPEN;
                    continue;
                }
                var feet=piece.state(x,v,z);
                var head=piece.state(x,v+1,z);
                if ((!feet.isAir() && !(feet.getBlock() instanceof SignBlock))
                        || (!head.isAir() && !(head.getBlock() instanceof SignBlock))) continue;
                if (piece.state(x,v-1,z).isSolidRender()) distance[i]=OPEN;
                else if (piece.template().exits) {
                    // A drop counts only if it really intersects a noclip volume before any floor.
                    for (int y=v-1;y>=0;y--) {
                        var state=piece.state(x,y,z);
                        if (state.is(Blocks.STRUCTURE_VOID)) { distance[i]=0; queue[end++]=i; break; }
                        if (!state.isAir()) break;
                    }
                }
            }
            if (piece.template().exits || rx==0 && rz==0 || rx==1 && rz==0 || fragments.pieces().isEmpty()) return;
            for (int u=0;u<48;u+=16) for (int w=0;w<48;w+=16)
                fragments.scatter(rx*48+u,rz*48+w,seed,rx,rz,
                        p -> piece.state(p.getX()-rx*48,p.getY()-piece.y(),p.getZ()-rz*48),
                        (p,s) -> { if (p.getY()<=3 && !s.isAir()) distance[index(p.getX(),p.getZ())]=WALL; },null);
        }

        private void boundary(int i) {
            if (distance[i]==OPEN) { distance[i]=UNKNOWN; queue[end++]=i; }
        }

        Map<Long,List<Mark>> plan() {
            var rooms=new ArrayList<BlockPos>();
            for (int z=tz-pad;z<tz+TILE+pad;z++) for (int x=tx-pad;x<tx+TILE+pad;x++) {
                var piece=source.plan(BackroomsLevel.LOBBY,seed,x,z).getFirst();
                room(x,z,piece);
                if (x>=tx && x<tx+TILE && z>=tz && z<tz+TILE && !piece.template().exits
                        && !(z==0 && (x==0 || x==1))) rooms.add(new BlockPos(x,0,z));
            }
            // Race the exits against the edge of our known map. Only emit proven shortest paths.
            for (int n=1;n<width-1;n++) {
                boundary(width+n); boundary(width*(width-2)+n);
                boundary(n*width+1); boundary(n*width+width-2);
            }
            for (int j=0;j<end;j++) {
                int p=queue[j];
                for (int d : step) if (distance[p+d]==OPEN) {
                    distance[p+d]=distance[p]<0 ? UNKNOWN : (short)(distance[p]+1);
                    queue[end++]=p+d;
                }
            }
            var result=new HashMap<Long,List<Mark>>();
            for (var pos : rooms) {
                int rx=pos.getX(),rz=pos.getZ();
                result.put(key(rx,rz),select(rx,rz));
            }
            return result;
        }

        private boolean descends(int p,int dir,int length) {
            int d=distance[p];
            if (d<length || d==OPEN) return false;
            for (int i=1;i<=length;i++) if (distance[p+step[dir]*i]!=d-i) return false;
            return true;
        }

        private int branches(int p) {
            int total=0;
            for (int dir : step) {
                int n=1;
                while (n<=5 && distance[p+n*dir]>=0) n++;
                if (n>5) total++;
            }
            return total;
        }

        private Mark wall(int x,int z,int dir,boolean torch) {
            int p=index(x,z);
            if (!descends(p,dir,2)) return null;
            for (int side : new int[]{(dir+1)%4,(dir+3)%4}) {
                if (distance[p+step[side]]!=WALL || distance[p-step[side]]<0) continue;
                var pos=new BlockPos(x,3,z);
                var support=pos.relative(DIRS[side]);
                if (support.getX()>>4!=x>>4 || support.getZ()>>4!=z>>4) continue;
                return new Mark(pos,DIRS[side].getOpposite(),DIRS[dir],distance[p],torch);
            }
            return null;
        }

        private List<Mark> select(int rx,int rz) {
            var random=new Random(seed ^ (rx*341873128712L+rz*132897987541L));
            var signs=new ArrayList<Mark>();
            var result=new ArrayList<Mark>();
            var crossings=new ArrayList<BlockPos>();
            for (int u=1;u<47;u++) for (int w=1;w<47;w++) {
                int x=rx*SIDE+u,z=rz*SIDE+w,p=index(x,z);
                if (distance[p]<=0 || distance[p]==OPEN) continue;
                for (int dir=0;dir<4;dir++) {
                    if (!descends(p,dir,4)) continue;
                    var sign=wall(x,z,dir,false);
                    if (sign!=null) signs.add(sign);
                    if (branches(p)<3) continue;
                    var at=new BlockPos(x,3,z);
                    if (near(crossings,at,9)) continue;
                    // Find a real wall 2–4 blocks into a valid branch, never point into an open hall.
                    Mark torch=null;
                    for (int n=2;n<=4 && torch==null;n++) {
                        var q=at.relative(DIRS[dir],n);
                        if (Math.floorDiv(q.getX(),48)!=rx || Math.floorDiv(q.getZ(),48)!=rz) break;
                        torch=wall(q.getX(),q.getZ(),dir,true);
                    }
                    if (torch!=null) {
                        crossings.add(at);
                        if (random.nextInt(100)<chance(distance[p])) result.add(torch);
                    }
                }
            }
            if (signs.isEmpty()) return List.copyOf(result);
            Collections.shuffle(signs,random);
            int spacing=spacing(signs.getFirst().distance,random);
            // Number of reminders per segment, with stochastic rounding for long intervals.
            int count=(SIDE+random.nextInt(spacing))/spacing;
            var used=new ArrayList<BlockPos>();
            for (var mark : result) used.add(mark.pos);
            for (var sign : signs) {
                if (count==0) break;
                if (near(used,sign.pos,Math.min(12,spacing/2))) continue;
                result.add(sign);
                used.add(sign.pos);
                count--;
            }
            return List.copyOf(result);
        }

        private boolean near(List<BlockPos> points,BlockPos p,int range) {
            for (var other : points) if (other.distSqr(p)<range*range) return true;
            return false;
        }
    }
}
