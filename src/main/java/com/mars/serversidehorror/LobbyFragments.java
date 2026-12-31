package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Unit;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.List;
import java.util.Map;
import java.util.Random;

/** Frozen for the visit. Terrain workers only inspect the current protochunk. */
record LobbyFragments(List<Piece> pieces, List<Message> messages) {
    static final LobbyFragments EMPTY = new LobbyFragments(List.of(),List.of());
    record Piece(int width, int depth, Map<BlockPos,BlockState> cells) {}
    record Message(List<String> lines, List<String> filtered) {
        SignText text() {
            return new SignText(lines.stream().<Component>map(Component::literal).toList(),
                    filtered.stream().<Component>map(Component::literal).toList(), DyeColor.BLACK,false);
        }
    }

    void scatter(ChunkAccess chunk, long seed, int rx, int rz) {
        scatter(chunk.getPos().getMinBlockX(),chunk.getPos().getMinBlockZ(),seed,rx,rz,chunk::getBlockState,
                (pos,state) -> chunk.setBlockState(pos,state), chunk);
    }

    void scatter(int x0, int z0, long seed, int rx, int rz,
                 java.util.function.Function<BlockPos,BlockState> read,
                 java.util.function.BiConsumer<BlockPos,BlockState> place, ChunkAccess chunk) {
        if (pieces.isEmpty() && messages.isEmpty()) return;
        int index = (x0-rx*48)/16 + 3*((z0-rz*48)/16);
        var random = new Random(seed ^ (rx*341873128712L + rz*132897987541L));
        int build = random.nextInt(27), sign = random.nextInt(27);
        // Give the first ring more chances. Elsewhere each type gets one try per three rooms.
        if (Math.abs(rx)<=1 && Math.abs(rz)<=1) {
            build %= 9;
            sign %= 9;
        }
        if (build==index && !pieces.isEmpty()) {
            var piece = pieces.get(random.nextInt(pieces.size()));
            var site = clearSite(read,x0,z0,piece.width,piece.depth,random);
            if (site!=null) piece.cells.forEach((offset,state) -> place.accept(site.offset(offset),state));
        }
        if (chunk != null && sign==index && !messages.isEmpty()) {
            var site = clearSite(read,x0,z0,1,1,random);
            if (site==null) return;
            var state = Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION,random.nextInt(4)*4);
            var text = messages.get(random.nextInt(messages.size())).text();
            var entity = ((SignBlock)state.getBlock()).newBlockEntity(site,state);
            entity.applyComponents(DataComponentMap.builder().set(DataComponents.SIGN_TEXT_FRONT,text)
                    .set(DataComponents.SIGN_TEXT_BACK,text).set(DataComponents.WAXED,Unit.INSTANCE).build(),
                    DataComponentPatch.EMPTY);
            chunk.setBlockState(site,state);
            chunk.setBlockEntity(entity);
        }
    }

    // Require four clear blocks of headroom and a full walkable ring on the original floor.
    private static BlockPos clearSite(java.util.function.Function<BlockPos,BlockState> read, int x0, int z0, int w, int d, Random random) {
        var pos = new BlockPos.MutableBlockPos();
        int cols = 13-w, rows = 13-d, start = random.nextInt(cols*rows);
        search: for (int i=0; i<cols*rows; i++) {
            int n = (start+i)%(cols*rows);
            int x = x0+2+n%cols, z = z0+2+n/cols;
            for (int dx=-1; dx<=w; dx++) for (int dz=-1; dz<=d; dz++) {
                if (!read.apply(pos.set(x+dx,1,z+dz)).is(Blocks.STRIPPED_BIRCH_WOOD)) continue search;
                for (int y=2; y<=5; y++)
                    if (!read.apply(pos.set(x+dx,y,z+dz)).isAir()) continue search;
            }
            return new BlockPos(x,2,z);
        }
        return null;
    }
}
