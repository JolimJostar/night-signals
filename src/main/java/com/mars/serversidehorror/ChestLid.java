package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;

import static com.mars.serversidehorror.EventId.CHEST;

/** A viewer-only lid. No inventory changes, block events or sounds are sent to neighbors. */
final class ChestLid extends SessionPart {
    static final SessionKey<ChestLid> KEY = new SessionKey<>(ChestLid::new);
    private final ServerPlayer owner;
    private final ServerLevel level;
    private Chest chest;
    private EventRun run;
    private int waiting, openTicks;

    private ChestLid(ServerPlayer owner) {
        this.owner = owner;
        level = owner.level();
    }

    private Tuning.Chest options() { return CHEST.options(Tuning.Chest.class); }
    private boolean ready() { return !owner.isSpectator() && !owner.isSleeping() && owner.isAlive(); }
    private boolean near(BlockPos pos) {
        int range = options().range();
        return owner.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= range * range;
    }

    private record Chest(BlockPos first, BlockPos second, BlockState state) {}

    private boolean idle(BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.CHEST)
                && level.getBlockEntity(pos) instanceof ChestBlockEntity
                && ChestBlockEntity.getOpenCount(level,pos)==0 && !ChestBlock.isChestBlockedAt(level,pos);
    }

    // Keep the whole lid behind the viewer, including both halves of a double chest.
    private boolean behind(BlockPos pos) {
        var look=owner.getLookAngle();
        var delta=Vec3.atCenterOf(pos).subtract(owner.getEyePosition());
        return near(pos) && delta.dot(look)<-1.0 && delta.x*look.x+delta.z*look.z < -0.8;
    }

    private boolean valid(Chest c, boolean hidden) {
        if (!idle(c.first) || level.getBlockState(c.first)!=c.state ||
                (hidden ? !behind(c.first) : !near(c.first))) return false;
        if (c.second==null) return true;
        return idle(c.second) && (!hidden || behind(c.second))
                && level.getBlockState(c.second)==c.state.setValue(ChestBlock.TYPE,
                    c.state.getValue(ChestBlock.TYPE)==ChestType.LEFT ? ChestType.RIGHT : ChestType.LEFT);
    }

    static boolean request(EventRun run) {
        return KEY.of(run.player).start(run);
    }

    private boolean start(EventRun request) {
        if (chest != null || (!request.manual() && !ready())) return false;
        int r = options().range();
        var center=BlockPos.containing(owner.getEyePosition());
        for (var at:BlockPos.betweenClosed(center.offset(-r,-r,-r),center.offset(r,r,r))) {
            if (!behind(at) || !level.isLoaded(at)) continue;
            var state=level.getBlockState(at);
            if (!state.is(Blocks.CHEST)) continue;
            var second=state.getValue(ChestBlock.TYPE)==ChestType.SINGLE ? null
                    : ChestBlock.getConnectedBlockPos(at,state).immutable();
            var candidate=new Chest(at.immutable(),second,state);
            if (!valid(candidate,true)) continue;
            chest=candidate;
            run = request;
            waiting = run.manual() ? 0 : options().waitTicks();
            if (waiting == 0) openChest();
            else run.queue();
            return true;
        }
        return request.fail(Text.pick("Stand with an unused, unblocked chest behind you within " + r + " blocks.",
                "Встаньте спиной к свободному сундуку на расстоянии до " + r + " блоков."));
    }

    private void lid(BlockPos pos, int count) {
        owner.connection.send(new ClientboundBlockEventPacket(pos,Blocks.CHEST,ChestBlock.EVENT_SET_OPEN_COUNT,count));
    }

    private void openChest() {
        openTicks=options().openTicks();
        lid(chest.first,1);
        if (chest.second!=null) lid(chest.second,1);
        if (options().openSound()) PrivateSound.sound(owner,chest.first,((ChestBlock)Blocks.CHEST).getOpenChestSound(),
                SoundSource.BLOCKS, options().volume(), options().pitch());
        run.start();
    }

    private void restore(BlockPos pos) {
        if (level.isLoaded(pos) && level.getBlockState(pos).is(Blocks.CHEST))
            lid(pos,ChestBlockEntity.getOpenCount(level,pos));
    }

    @Override void stop(boolean connected) {
        if (connected) clearChest();
    }

    private void cancel() {
        run.cancel("Chest no longer eligible.");
        clearChest();
    }

    private void clearChest() {
        if (openTicks>0 && owner.level()==level) {
            restore(chest.first);
            if (chest.second!=null) restore(chest.second);
        }
        openTicks=waiting=0;
        chest=null;
        run=null;
    }

    boolean active() { return openTicks>0; }

    @Override void tick() {
        if (chest == null) return;
        if (!run.valid()) { clearChest(); return; }
        if (waiting>0) {
            if (!ready() || !valid(chest,false)) { cancel(); return; }
            if (--waiting>0) return;
            if (!valid(chest,true)) { cancel(); return; }
            openChest();
        } else if (!valid(chest,false)) {
            cancel();
        } else if (openTicks==1) {
            if (options().closeSound()) PrivateSound.sound(owner,chest.first,((ChestBlock)Blocks.CHEST).getCloseChestSound(),
                SoundSource.BLOCKS, options().volume(), options().pitch());
            run.complete();
            clearChest();
        } else openTicks--;
    }
}
