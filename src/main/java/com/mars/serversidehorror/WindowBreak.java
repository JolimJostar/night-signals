package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Manual preview. Only send changes to vanilla mining progress, never a break level event. */
final class WindowBreak {
    private static final int[] STAGES = {0, 6, 12, 25, 31, 37, 42, 47, 51, 55};
    private static final int FINISH = 63;
    private final ServerPlayer viewer;
    private final ServerLevel level;
    private BlockPos pane;
    private BlockState original;
    private int stage, age;

    WindowBreak(ServerPlayer viewer) {
        this.viewer=viewer;
        level=viewer.level();
    }

    boolean active() { return pane!=null; }

    boolean start(BlockPos at) {
        if (active() || !level.isLoaded(at) || !at.closerToCenterThan(viewer.getEyePosition(),13)) return false;
        var state=level.getBlockState(at);
        if (!state.is(Blocks.GLASS) && !state.is(Blocks.GLASS_PANE) && !state.is(Blocks.TINTED_GLASS)
                && !(state.getBlock() instanceof StainedGlassBlock)
                && !(state.getBlock() instanceof StainedGlassPaneBlock)) return false;
        pane=at.immutable();
        original=state;
        age=stage=0;
        return true;
    }

    private void show(int progress) {
        // A separate negative key keeps real players' mining overlays independent.
        viewer.connection.send(new ClientboundBlockDestructionPacket(-viewer.getId(),pane,progress));
    }

    void clear() {
        if (active() && stage>0 && viewer.level()==level) show(-1);
        pane=null;
        original=null;
    }

    void tick() {
        if (!active()) return;
        if (viewer.level()!=level || !level.isLoaded(pane) || level.getBlockState(pane)!=original
                || !pane.closerToCenterThan(viewer.getEyePosition(),16)) {
            clear();
            return;
        }
        var material=original.getSoundType();
        if (age==FINISH) {
            PlayerEvents.sound(viewer,pane,material.getBreakSound(),SoundSource.BLOCKS,.8f,1f);
            clear();
            return;
        }
        if (stage<STAGES.length && age==STAGES[stage]) {
            show(stage);
            if (stage==0 || stage==2 || stage==3 || stage==5 || stage==7 || stage==9)
                PlayerEvents.sound(viewer,pane,material.getHitSound(),SoundSource.BLOCKS,.85f,.8f+.03f*stage);
            stage++;
        }
        age++;
    }
}
