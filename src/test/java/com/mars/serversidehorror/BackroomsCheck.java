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

import java.util.HashSet;
import java.util.UUID;

public final class BackroomsCheck {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("Backrooms: " + message);
    }

    private static void generation(MinecraftServer server) {
        var lobby = BackroomsLevel.LOBBY;
        check(VanillaBackrooms.pool(lobby, 0, 0, 0).equals("level_0/start"), "start");
        check(VanillaBackrooms.pool(lobby, 0, -2, 0).equals("level_0/ring0"), "inner ring");
        check(VanillaBackrooms.pool(lobby, 0, -2, 1).equals("level_0/ring1"), "radial threshold");
        check(VanillaBackrooms.pool(lobby, 0, 19, 0).equals("level_0/ring9"), "outer ring");
        check(VanillaBackrooms.pool(BackroomsLevel.HOTEL, 0, 17, 0).equals("level_5/ring4"), "hotel edge");
        for (var area : BackroomsLevel.values()) {
            var world = server.getLevel(area.key);
            check(world != null && BackroomsLevel.current(world) == area, "missing " + area);
            var source = ((BackroomsGenerator)world.getChunkSource().getGenerator()).source;
            check(source != null, "missing data");
            var seen = new HashSet<String>();
            boolean parking = false, nested = false;
            for (int x = -25; x <= 25; x++) for (int z = -25; z <= 25; z++) {
                var plan = source.plan(area, 2468, x, z);
                var parent = plan.getFirst();
                check(plan.equals(source.plan(area, 2468, x, z)), "generation depends on order");
                check(parent.y() + parent.template().anchor == 1, "wrong jigsaw height");
                seen.add(parent.template().key);
                if (parent.template().key.contains("/parking/")) {
                    parking = true;
                    check(parent.rotation() == 0, "rotated garage");
                }
                if (area == BackroomsLevel.UTILITY) check(parent.rotation() == 0, "rotated pipes");
                if (plan.size() > 1) {
                    nested = true;
                    check(plan.size() == 5, "missing child");
                    for (var p : plan.subList(1,5)) check(p.template().width == 23 &&
                            (p.x()==1 || p.x()==24) && (p.z()==1 || p.z()==24), "child outside frame");
                }
            }
            check(seen.size() > 4, "insufficient variety " + area);
            if (area == BackroomsLevel.GARAGE) check(parking, "missing parking");
            if (area == lobby || area == BackroomsLevel.GARAGE) check(nested, "missing multirooms");
            var home = source.plan(area, world.getSeed(), 0, 0);
            check(home.getFirst().template().key.equals("level_" + area.number + "/start"), "wrong start");
            inspect(world, home, 0, 0);
            inspect(world, source.plan(area, world.getSeed(), -3, 2), -3, 2);
            if (nested) {
                boolean placed = false;
                for (int x = 0; x <= 48 && !placed; x++) for (int z = 0; z <= 48; z++) {
                    var plan = source.plan(area, world.getSeed(), x, z);
                    if (plan.size() != 5) continue;
                    inspect(world, plan, x, z);
                    placed = true;
                    break;
                }
                check(placed, "missing nested room in test world");
            }
            System.out.println("NIGHTCHECK OK original pools " + area + " distinct roots " + seen.size());
        }
    }

    private static void inspect(ServerLevel world, java.util.List<VanillaBackrooms.Piece> plan, int rx, int rz) {
        var chunks = new HashSet<net.minecraft.world.level.ChunkPos>();
        int lights = 0;
        for (int x = 0; x < 48; x++) for (int z = 0; z < 48; z++) {
            var pos = new BlockPos(rx*48+x, 1, rz*48+z);
            var chunk = world.getChunkAt(pos);
            chunks.add(chunk.getPos());
            var parent = plan.getFirst();
            for (int y = parent.y(); y < parent.y() + parent.template().height; y++) {
                var expected = parent.state(x,y-parent.y(),z);
                for (var p : plan.subList(1,plan.size())) {
                    int u=x-p.x(), v=y-p.y(), w=z-p.z();
                    if (u>=0 && u<23 && w>=0 && w<23 && v>=0 && v<4) expected = p.state(u,v,w);
                }
                var actual = chunk.getBlockState(pos.atY(y));
                check(!actual.is(Blocks.JIGSAW) && !actual.is(Blocks.COMMAND_BLOCK), "active marker");
                if (actual.getLightEmission() > 0) lights++;
                if (expected != actual && !(expected.isAir() && actual.isAir()))
                    throw new AssertionError(parent.template().key + " " + pos.atY(y) + " expected " + expected + " got " + actual);
            }
        }
        check(chunks.size()==9, "incomplete segment");
        if (rx == 0 && rz == 0) check(lights > 0, "dark entrance");
        System.out.println("NIGHTCHECK OK placed " + plan.getFirst().template().key + " lights " + lights);
    }

    static ServerPlayer player(MinecraftServer server, String name, BlockPos at) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var level = server.overworld();
        var p = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), p,
                CommonListenerCookie.createInitial(profile, false));
        p.snapTo(at.getX() + .5, at.getY(), at.getZ() + .5, 37, -10);
        TestSettings.operator(p, true);
        server.getPlayerList().getPlayers().add(p);
        level.addNewPlayer(p);
        return p;
    }

    static int command(ServerPlayer p, String suffix) throws Exception {
        var s = p.level().getServer();
        var op = s.createCommandSourceStack().withEntity(p).withPermission(LevelBasedPermissionSet.GAMEMASTER);
        int result = s.getCommands().getDispatcher().execute("horror backrooms" + suffix, op);
        if (p.isChangingDimension()) p.hasChangedDimension();
        return result;
    }

    public static void run(MinecraftServer server) throws Exception {
        check(server.getCommands().getDispatcher().getRoot().getChild("horror").getChild("backrooms") != null,
                "command missing");
        generation(server);
        var level = server.getLevel(BackroomsLevel.LOBBY.key);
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
            EditCheck.fairness(a, b);
            var origin = new BackroomsReturns.Origin(a);
            var legacy = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    net.minecraft.resources.Identifier.parse("serversidehorror:backrooms_1")));
            check(legacy != null && BackroomsLevel.current(legacy) == null, "old dimension unavailable");
            data.set(a, origin);
            check(a.teleportTo(legacy, 0.5, -62, 0.5, java.util.Set.of(), 0, 0, true), "legacy login");
            a.hasChangedDimension();
            check(command(a, " 1") == 1 && a.level() == server.getLevel(BackroomsLevel.GARAGE.key)
                    && origin.equals(data.get(a)), "old save lost origin");
            check(command(a, " leave") == 1 && origin.equals(new BackroomsReturns.Origin(a)), "legacy exit");
            System.out.println("NIGHTCHECK OK legacy Level 1 to new Level 1 and back to saved origin");
            check(command(a, " leave") == 0 && command(a, " spawn") == 0 && command(a, " room") == 0
                    && command(a, " next") == 0, "Backrooms subcommands from outside");
            var notices = new java.util.ArrayList<EventOutcome>();
            var runtime = EventRuntime.of(a);
            runtime.observe(notices::add);
            var pending = runtime.request(EventId.JUMPSCARE, EventCause.OPERATOR);
            try (var solo = new TestSettings()) {
                solo.isolate(EventId.BACKROOMS).apply();
                check(command(a, "") == 1 && a.level() == level && b.level() == world, "private entry");
            }
            check(pending.phase() == EventOutcome.Phase.CANCELLED && PlayerEvents.find(a) == null,
                    "level transition cancelled old work");
            check(notices.stream().filter(n -> n.id() == EventId.BACKROOMS).map(EventOutcome::phase).toList()
                    .equals(java.util.List.of(EventOutcome.Phase.STARTED, EventOutcome.Phase.COMPLETED)),
                    "successful transfer notified original viewer session once");
            check(command(a, "") == 0 && data.get(a).equals(origin), "repeat entry overwrote origin");
            check(command(b, "") == 1 && b.level() == level, "second entry");
            var entry = b.blockPosition();
            try (var config = new TestSettings()) {
                config.set("events.backrooms.tuning.levels", java.util.List.of(0, 5))
                        .set("events.backrooms.tuning.boiler", false).set("events.backrooms.tuning.next", false)
                        .set("events.backrooms.tuning.room", false).apply();
                check(command(a, " 1") == 0 && command(a, " next") == 0 && command(a, " boiler") == 0
                        && command(a, " room") == 0 && a.level() == level && origin.equals(data.get(a)), "route veto");
            }
            check(command(a, " room") == 1 && Math.floorDiv(a.getBlockX(),48) == 16, "explore outer ring");
            check(command(a, " room") == 1 && Math.floorDiv(a.getBlockX(),48) == 17, "adjacent segment");
            check(b.blockPosition().equals(entry) && data.get(a).equals(origin), "changed visitor or origin");
            for (var step : new BackroomsLevel[]{BackroomsLevel.GARAGE, BackroomsLevel.UTILITY,
                    BackroomsLevel.STATION, BackroomsLevel.OFFICE, BackroomsLevel.HOTEL}) {
                check(command(a, " next") == 1 && a.level().dimension().equals(step.key), "advance " + step);
                check(data.get(a).equals(origin) && b.level() == level, "tour changed origin or bystander");
                check(a.level().noCollision(a.getBoundingBox()), "unsafe entry " + step);
                System.out.println("NIGHTCHECK OK arrived " + step + " " + a.blockPosition());
            }
            check(command(a, " next") == 1 && a.getY()<1, "boiler floor");
            check(command(a, " next") == 1 && a.level()==level, "full tour");
            check(command(a, " boiler") == 1 && BackroomsLevel.current(a.level()) == BackroomsLevel.HOTEL
                    && a.getY()<1, "direct boiler shortcut");
            check(command(a, " room") == 1 && a.getY()<1, "room travel changed floor");
            check(command(a, " level 4") == 1 && command(a, " 0") == 1 && a.level() == level, "level selectors");
            var json = BackroomsReturns.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow();
            var saved = BackroomsReturns.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
            check(saved.get(a).equals(origin) && saved.get(b).equals(data.get(b)), "return persistence");
            world.setBlock(first, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
            check(command(a, " leave") == 0 && a.level() == level && data.get(a) != null, "blocked return");
            try (var config = new TestSettings()) {
                config.set("enabled", false).apply();
                check(command(b, " next") == 0 && command(b, " leave") == 1 && b.level() == world
                        && b.blockPosition().equals(second) && data.get(b) == null && a.level() == level,
                        "independent return after disable");
            }
            world.setBlock(first, before, Block.UPDATE_NONE);
            check(command(a, " leave") == 1 && origin.equals(new BackroomsReturns.Origin(a)), "exact return");
            for (var step : BackroomsLevel.values()) {
                check(command(a, " " + step.command) == 1 && a.level().dimension().equals(step.key), "direct " + step);
                check(command(a, " leave") == 1 && origin.equals(new BackroomsReturns.Origin(a)), "return " + step);
            }
            check(command(a, " boiler") == 1 && command(a, " spawn") == 1 && a.level() == world, "spawn exit");
            System.out.println("NIGHTCHECK OK all six levels plus boiler, tour, room, direct and return");
            System.out.println("NIGHTCHECK OK Level 0 two players, saved return, blocked destination, emergency exit");
        } finally {
            for (var p : new ServerPlayer[]{a, b}) {
                data.set(p, null);
                PlayerEvents.stop(p);
                server.getPlayerList().getPlayers().remove(p);
                TestSettings.operator(p, false);
                p.level().removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
            }
            world.setBlock(first, before, Block.UPDATE_NONE);
            world.setBlock(first.below(), floorA, Block.UPDATE_NONE);
            world.setBlock(second.below(), floorB, Block.UPDATE_NONE);
        }
    }
}
