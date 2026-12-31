package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Re-light the client's view by changing lamp emission, leaving all real light sources intact. */
final class RoomLights {
    final ServerLevel world;
    private final ServerPlayer player;
    private final ArrayList<BlockPos> lamps = new ArrayList<>();
    private final BitSet altered = new BitSet();
    private final Random random;
    private int next, pulse;

    RoomLights(ServerPlayer player,java.util.List<BlockPos> fixtures) {
        world = player.level();
        this.player = player;
        random = new Random(PlayerEvents.random(player).nextLong());
        lamps.addAll(fixtures);
        Collections.shuffle(lamps,random);
    }

    void show(int age) {
        if (age < next) return;
        boolean outage = age >= 1200;
        int n = lamps.size();
        if (outage) {
            // Sweep across the last second of the flicker phase, then refresh loaded lamps periodically.
            for (int i=0;i<n;i++) update(i,true,true);
            next = age+80;
        } else {
            boolean brief = age>900 && random.nextInt(8)==0;
            int count = age>=1180 ? n*(age-1179)/21 : 1+(age-600)*n/1200;
            boolean on = pulse++%2 == 1;
            for (int i=0;i<n;i++) update(i,brief || i<count && (!on || age>=1180),age>=1180 || brief);
            next = age>=1180 ? Math.min(1200,age+2)
                    : Math.min(1180,age+(brief || !on ? 3 : 7+random.nextInt(24)));
        }
    }

    private void update(int i,boolean pulse,boolean blackout) {
        var pos = lamps.get(i);
        if (!world.isLoaded(pos)) { altered.clear(i); return; }
        var state = world.getBlockState(pos);
        if (!state.is(Blocks.REDSTONE_LAMP)) { altered.clear(i); return; }
        boolean lit = state.getValue(BlockStateProperties.LIT);
        // An already dark room briefly flickers on, too.
        boolean change = pulse && (lit || !blackout);
        if (!change && !altered.get(i)) return;
        player.connection.send(new ClientboundBlockUpdatePacket(pos,
                change ? state.setValue(BlockStateProperties.LIT,!lit) : state));
        altered.set(i,change);
    }

    void restore() {
        for (int i=altered.nextSetBit(0);i>=0;i=altered.nextSetBit(i+1)) {
            var pos = lamps.get(i);
            if (world.isLoaded(pos)) player.connection.send(new ClientboundBlockUpdatePacket(world,pos));
        }
        altered.clear();
    }
}
