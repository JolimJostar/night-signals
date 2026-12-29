package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.UUID;

public final class BackroomsCheck {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("Level 0: " + message);
    }

    private static void layouts() {
        var base = new BackroomsLayout(87654, false);
        var mixed = new BackroomsLayout(87654, true);
        var repeated = new BackroomsLayout(87654, true);
        var rooms = new HashSet<java.util.List<BackroomsLayout.Piece>>();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
            var plan = java.util.List.of(mixed.room(x, z).pieces());
            check(rooms.add(plan), "duplicate room at " + x + "," + z);
            check(plan.equals(java.util.List.of(repeated.room(x, z).pieces())), "unstable room");
        }
        System.out.println("NIGHTCHECK OK Level 0 all 81 plans distinct and reproducible around entry");
        var plain = new HashSet<String>();
        var pieces = new HashSet<BackroomsLayout.Piece>();
        for (int i = 0; i < 64; ++i)
            for (var p : base.room(i, 0).pieces()) plain.add(p.map());
        int extra = 0;
        for (int i = -512; i < 512; ++i) {
            var a = base.room(i, -i);
            var b = mixed.room(i, -i);
            for (int j = 0; j < 4; ++j) {
                var p = a.pieces()[j];
                var q = b.pieces()[j];
                check(plain.contains(p.map()), "unexpected layout in base mode");
                pieces.add(q);
                if (plain.contains(q.map())) check(p.equals(q), "base layout changed after toggle");
                else ++extra;
                check(p.rotation() == q.rotation(), "unstable orientation");
            }
        }
        check(plain.size() == 8 && pieces.size() == 96, "base-only and mixed catalogs");
        check(extra > 1850 && extra < 2250, "family selection " + extra);
        for (var p : pieces) {
            boolean[] seen = new boolean[529];
            var todo = new ArrayDeque<Integer>();
            todo.add(7);
            while (!todo.isEmpty()) {
                int n = todo.removeFirst();
                if (seen[n] || p.wall(n % 23, n / 23)) continue;
                seen[n] = true;
                if (n % 23 > 0) todo.add(n - 1);
                if (n % 23 < 22) todo.add(n + 1);
                if (n >= 23) todo.add(n - 23);
                if (n < 506) todo.add(n + 23);
            }
            for (int n = 0; n < 529; n++)
                check(seen[n] == !p.wall(n % 23, n / 23), "isolated floor");
            for (int n : new int[]{6,7,8,9,13,14,15,16})
                check(seen[n] && seen[n + 506] && seen[n * 23] && seen[n * 23 + 22], "blocked seam");
        }
        System.out.println("NIGHTCHECK OK Level 0 all 96 orientations connected, extra " + extra + "/4096, base-only 8");
    }

    private static void terrain(ServerLevel level) {
        var layout = new BackroomsLayout(level.getSeed(), true);
        int y = level.getMinY() + 2;
        for (int r : new int[]{-1, 0}) {
            var room = layout.room(r, 0);
            int lights = 0;
            for (int z = 0; z < 48; ++z) for (int x = 0; x < 48; ++x) {
                var pos = new BlockPos(48 * r + x, y, z);
                level.getChunkAt(pos);
                check(level.getBlockState(pos.below()).is(Blocks.WOOL.yellow()), "missing carpet");
                for (int dy = 0; dy < 4; dy++)
                    check(level.getBlockState(pos.above(dy)).is(room.wall(x, z)
                            ? Blocks.STRIPPED_BAMBOO_BLOCK : Blocks.AIR), "unexpected wall " + pos);
                if (level.getBlockState(pos.above(4)).is(Blocks.OCHRE_FROGLIGHT)) lights++;
                check(level.getBlockState(pos.above(5)).is(Blocks.BEDROCK), "roof");
            }
            check(lights > 0, "no lights");
        }
        System.out.println("NIGHTCHECK OK Level 0 actual blocks across 18 chunks including negative X");
    }

    private static ServerPlayer player(MinecraftServer server, String name, BlockPos at) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var level = server.overworld();
        var p = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), p,
                CommonListenerCookie.createInitial(profile, false));
        p.snapTo(at.getX() + .5, at.getY(), at.getZ() + .5, 37, -10);
        server.getPlayerList().getPlayers().add(p);
        level.addNewPlayer(p);
        return p;
    }

    private static int command(ServerPlayer p, String suffix) throws Exception {
        var s = p.level().getServer();
        var op = s.createCommandSourceStack().withEntity(p).withPermission(LevelBasedPermissionSet.GAMEMASTER);
        int result = s.getCommands().getDispatcher().execute("horror backrooms" + suffix, op);
        if (p.isChangingDimension()) p.hasChangedDimension();
        return result;
    }

    public static void run(MinecraftServer server) throws Exception {
        check(server.getCommands().getDispatcher().getRoot().getChild("horror").getChild("backrooms") != null,
                "command missing");
        layouts();
        var level = server.getLevel(Backrooms.LEVEL);
        check(level != null, "dimension absent");
        terrain(level);
        var world = server.overworld();
        var first = new BlockPos(180, 80, 180);
        var second = first.east(3);
        var floorA = world.getBlockState(first.below());
        var floorB = world.getBlockState(second.below());
        var before = world.getBlockState(first);
        world.setBlock(first.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
        world.setBlock(second.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
        var a = player(server, "RoomA", first);
        var b = player(server, "RoomB", second);
        var data = world.getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        try {
            var origin = new BackroomsReturns.Origin(a);
            check(command(a, " leave") == 0 && command(a, " spawn") == 0 && command(a, " next") == 0,
                    "Level 0 subcommands from outside");
            check(command(a, "") == 1 && a.level() == level && b.level() == world, "private entry");
            check(command(a, "") == 0 && data.get(a).equals(origin), "repeat entry overwrote origin");
            check(command(b, "") == 1 && b.level() == level, "second entry");
            var entry = b.blockPosition();
            var next = entry.east(16 * BackroomsLayout.SIDE);
            level.getChunkAt(next);
            var doorway = level.getBlockState(next);
            try {
                level.setBlock(next, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
                check(command(a, " next") == 0 && a.blockPosition().equals(entry), "blocked next doorway");
            } finally {
                level.setBlock(next, doorway, Block.UPDATE_NONE);
            }
            check(command(a, " next") == 1 && a.blockPosition().equals(next), "skip starting area");
            check(command(a, " next") == 1 && a.blockPosition().equals(next.east(BackroomsLayout.SIDE)),
                    "advance to adjacent room");
            check(b.blockPosition().equals(entry) && data.get(a).equals(origin), "next changed visitor or origin");
            System.out.println("NIGHTCHECK OK Level 0 next skips entrance, respects blocks and keeps the return point");
            var json = BackroomsReturns.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
            var saved = BackroomsReturns.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
            check(saved.get(a).equals(origin) && saved.get(b).equals(data.get(b)), "return persistence");
            world.setBlock(first, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
            check(command(a, " leave") == 0 && a.level() == level && data.get(a) != null, "blocked return");
            check(command(b, " leave") == 1 && b.level() == world && b.blockPosition().equals(second)
                    && data.get(b) == null && a.level() == level, "independent return");
            world.setBlock(first, before, Block.UPDATE_NONE);
            check(command(a, " leave") == 1 && origin.equals(new BackroomsReturns.Origin(a)), "exact return");
            check(command(a, "") == 1 && command(a, " spawn") == 1 && a.level() == world, "spawn exit");
            System.out.println("NIGHTCHECK OK Level 0 two players, saved return, blocked destination, emergency exit");
        } finally {
            for (var p : new ServerPlayer[]{a, b}) {
                data.set(p, null);
                server.getPlayerList().getPlayers().remove(p);
                p.level().removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
            }
            world.setBlock(first, before, Block.UPDATE_NONE);
            world.setBlock(first.below(), floorA, Block.UPDATE_NONE);
            world.setBlock(second.below(), floorB, Block.UPDATE_NONE);
        }
    }
}
