package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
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

    private static void signs(VanillaBackrooms rooms, boolean russian) {
        var found = new HashSet<String>();
        var designs = new HashSet<String>();
        int signs = 0, exits = 0, backs = 0, blank = 0;
        for (var level : new BackroomsLevel[]{BackroomsLevel.LOBBY, BackroomsLevel.STATION}) {
            for (int x = -25; x <= 25; ++x) for (int z = -25; z <= 25; ++z) {
                var root = rooms.plan(level,2468,x,z).getFirst().template();
                if (root.signs.isEmpty() || !found.add(root.key)) continue;
                for (var sign : root.signs.values()) {
                    signs++;
                    StringBuilder design = new StringBuilder();
                    for (var side : java.util.List.of(DataComponents.SIGN_TEXT_FRONT, DataComponents.SIGN_TEXT_BACK)) {
                        var lines = sign.get(side).getMessages(false).stream().map(Component::getString).toList();
                        check(lines.size() == 4, "sign line count");
                        String text = String.join("\n",lines);
                        design.append(text).append('|');
                        if (!text.isBlank() && side == DataComponents.SIGN_TEXT_BACK) backs++;
                        if (text.isBlank() && side == DataComponents.SIGN_TEXT_FRONT) blank++;
                        if (lines.contains(russian ? "ВЫХОД" : "EXIT")) exits++;
                        check(text.codePoints().noneMatch(c -> russian ? c < 128 && Character.isLetter(c)
                                : Character.UnicodeScript.of(c) == Character.UnicodeScript.CYRILLIC), "sign language " + text);
                    }
                    designs.add(design.toString());
                }
            }
        }
        check(found.size() == 9 && signs == 282 && designs.size() == 32 && blank == 26 && backs == 7 && exits == 8,
                "sign coverage " + found + " " + signs + " " + designs.size() + " " + blank + " " + backs + " " + exits);
        System.out.println("NIGHTCHECK OK 282 Backrooms signs, both faces, " + (russian ? "ru" : "en"));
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
            if (area == lobby) {
                var language = Text.language();
                try {
                    signs(source, Text.ru());
                    Text.install(Text.parse(Text.pick("{\"language\":\"ru\"}", "{\"language\":\"en\"}")));
                    signs(VanillaBackrooms.load(), Text.ru());
                } finally {
                    Text.install(language);
                }
            }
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
                check((parent.walls() != null) == parent.template().key.startsWith("level_0/multiroom/"),
                        "changed a stock room " + parent.template().key);
                if (parent.walls() != null) connected(parent);
                if (plan.size() > 1) {
                    nested = true;
                    check(plan.size() == 5, "missing child");
                    for (var p : plan.subList(1,5)) check(p.template().width == 23 &&
                            (p.x()==1 || p.x()==24) && (p.z()==1 || p.z()==24), "child outside frame");
                }
            }
            check(seen.size() > 4, "insufficient variety " + area);
            if (area == BackroomsLevel.GARAGE) check(parking, "missing parking");
            if (area == BackroomsLevel.GARAGE) check(nested, "missing multirooms");
            var home = source.plan(area, world.getSeed(), 0, 0);
            check(home.getFirst().template().key.equals("level_" + area.number + "/start"), "wrong start");
            inspect(world, home, 0, 0);
            check(area.start.equals(Backrooms.landing(world, area, 0, 0, false)), "wrong start position " + area);
            inspect(world, source.plan(area, world.getSeed(), -3, 2), -3, 2);
            if (nested || area == lobby) {
                boolean placed = false;
                for (int x = 0; x <= 48 && !placed; x++) for (int z = 0; z <= 48; z++) {
                    var plan = source.plan(area, world.getSeed(), x, z);
                    if (area == lobby ? plan.getFirst().walls() == null : plan.size() != 5) continue;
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

    private static boolean travelTick(ServerPlayer p) {
        boolean moved=EventCatalog.backroomsTick(p);
        if (p.isChangingDimension()) p.hasChangedDimension();
        return moved;
    }

    private static void connected(VanillaBackrooms.Piece room) {
        var queue = new java.util.ArrayDeque<Integer>();
        var seen = new java.util.BitSet(48*48);
        queue.add(7);
        while (!queue.isEmpty()) {
            int pos = queue.removeFirst();
            int x = pos%48, z = pos/48;
            if (seen.get(pos) || !room.state(x,1,z).isAir()) continue;
            seen.set(pos);
            if (x > 0) queue.add(pos-1);
            if (z > 0) queue.add(pos-48);
            if (x < 47) queue.add(pos+1);
            if (z < 47) queue.add(pos+48);
        }
        int openings = 0;
        for (int i=0; i<48*48; i++) {
            int x = i%48, z = i/48;
            var block = room.state(x,1,z);
            check(block.isAir() == seen.get(i), "isolated lobby floor");
            if (x==0 || x==47 || z==0 || z==47) {
                if (block.isAir()) openings++;
            } else {
                check(block.isAir() || block.is(Blocks.STRIPPED_BAMBOO_BLOCK), "foreign material");
                check(room.state(x,4,z) == block, "partial column");
            }
        }
        check(openings == 32, "eight connected doorways");
    }

    private static BlockPos exit(ServerLevel world, String name, int expected) {
        var area = BackroomsLevel.current(world);
        var gen = (BackroomsGenerator)world.getChunkSource().getGenerator();
        for (int rx = -25; rx <= 25; rx++) for (int rz = -25; rz <= 25; rz++) {
            var room = gen.source.plan(area, world.getSeed(), rx, rz).getFirst();
            if (!room.template().key.equals("level_" + area.number + "/" + name)) continue;
            int count = 0;
            BlockPos marker = null;
            boolean sign = false;
            for (int x=0; x<48; x++) for (int z=0; z<48; z++) for (int v=0; v<room.template().height; v++) {
                var state = room.state(x,v,z);
                if (state.is(Blocks.STRUCTURE_VOID)) {
                    marker = new BlockPos(rx*48+x,room.y()+v,rz*48+z);
                    check(world.getBlockState(marker).is(Blocks.STRUCTURE_VOID) && gen.exitAt(marker), "missing noclip");
                    count++;
                } else if (state.getBlock() instanceof net.minecraft.world.level.block.SignBlock) {
                    var pos = new BlockPos(rx*48+x,room.y()+v,rz*48+z);
                    if (world.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity entity)
                        sign |= entity.getText(net.minecraft.world.level.block.entity.SignTextSlot.FRONT)
                                .getMessages(false).stream().anyMatch(line -> line.getString().equals(Text.pick("EXIT", "ВЫХОД")));
                }
            }
            check(count == expected && (area.number != 0 || sign), "exit volume or signs " + name + " " + count);
            System.out.println("NIGHTCHECK OK exit " + room.template().key + " blocks " + count);
            return marker;
        }
        throw new AssertionError("missing exit " + area + "/" + name);
    }

    private static net.minecraft.util.RandomSource roll(int value) {
        return new net.minecraft.world.level.levelgen.LegacyRandomSource(42) {
            @Override public int nextInt(int bound) {
                check(value < bound, "roll out of bounds");
                return value;
            }
        };
    }

    private static void survival(ServerPlayer p, ServerPlayer other, BlockPos start) {
        var world=p.level();
        var data=world.getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var head=start.above();
        var old=world.getBlockState(head);
        var floor=start.east().below();
        var before=world.getBlockState(floor);
        var health=p.getHealth();
        var previousSpawn=p.getRespawnConfig();
        var outside=start.west(3);
        var footing=world.getBlockState(outside.below());
        try (var config=new TestSettings()) {
            TestSettings.operator(p,false);
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            config.only("backrooms").isolate(EventId.BACKROOMS).set("manual",false)
                    .set("events.backrooms.tuning.suffocationHits",2).apply();
            world.setBlock(outside.below(),Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            p.setRespawnPosition(new ServerPlayer.RespawnConfig(
                    net.minecraft.world.level.storage.LevelData.RespawnData.of(world.dimension(),outside,0,0),true),false);
            world.setBlock(head,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            world.setBlock(floor,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            p.snapTo(start,0,0);
            check(p.isInWall(),"real suffocation");
            config.set("eventWhitelist",java.util.List.of("SomeoneElse")).apply();
            for (int i=0;i<2;i++) {
                EventCatalog.suffocating(p);
                check(!travelTick(p),"whitelist must gate entry");
            }
            config.set("eventWhitelist",java.util.List.of()).set("events.backrooms.tuning.noclip",false).apply();
            for (int i=0;i<2;i++) {
                EventCatalog.suffocating(p);
                check(!travelTick(p),"noclip switch");
            }
            config.set("events.backrooms.tuning.noclip",true).apply();
            for (int i=0;i<2;i++) {
                p.damageCooldownTime=0; // Simulate successive damage windows in this single GameTest tick.
                check(p.hurtServer(world,world.damageSources().inWall(),1),"accepted in-wall hit "+i);
                check(travelTick(p)==(i==1),"sustained wall damage "+i);
            }
            check(BackroomsLevel.current(p.level())==BackroomsLevel.LOBBY && other.level()==world,
                    "survival entry is personal");
            var returnPoint=data.get(p);
            check(returnPoint!=null && TravelSafety.clear(world,returnPoint.pos(),false),"clear return");
            var lobby = p.level();
            var enabled = java.util.List.of(0,1,2,3,4,5);
            int[][] counts = {{0,101,4,0,0,0,0},{0,0,1,0,0,0,0},{5,6,0,200,9,0,0},
                    {0,0,0,0,1,0,0},{0,0,0,4,0,201,0},{2,5,8,16,32,0,199}};
            for (var area : BackroomsLevel.values()) {
                int[] actual = new int[7];
                int[] expected = counts[area.number];
                int size = java.util.Arrays.stream(expected).sum();
                for (int i=0; i<size; i++) {
                    int to = area.exit(roll(i),enabled);
                    actual[to < 0 ? 6 : to]++;
                }
                check(java.util.Arrays.equals(actual,expected), "route weights " + area);
            }
            check(BackroomsLevel.LOBBY.exit(roll(0),java.util.List.of(0,2)) == 2, "disabled route");
            exit(lobby,"epic/1",480);
            var falseExit = p.blockPosition();
            var original = lobby.getBlockState(falseExit);
            try {
                lobby.setBlock(falseExit,Blocks.STRUCTURE_VOID.defaultBlockState(),Block.UPDATE_NONE);
                check(!travelTick(p), "unrelated structure void");
            } finally {
                lobby.setBlock(falseExit,original,Block.UPDATE_NONE);
            }
            p.setShiftKeyDown(true);
            p.setXRot(-90);
            for (int i=0; i<100; i++) check(!travelTick(p), "unrestricted gesture shortcut");
            p.setShiftKeyDown(false);
            String[] names = {"epic/3","exit","exit","exit","exit1","exit"};
            int[] volumes = {123,3,21,18,18,44};
            int[] rolls = {0,0,50,0,0,100};
            for (int i=0; i<=5; i++) {
                var here = p.level();
                check(BackroomsLevel.current(here).number == i && data.get(p).equals(returnPoint),
                        "progress and saved origin " + i);
                if (i == 4) exit(here,"exit2",40);
                var pos = exit(here,names[i],volumes[i]);
                p.snapTo(pos.getX()+.5,pos.getY()+.1,pos.getZ()+.5,0,0);
                p.setOnGround(false);
                if (i == 0) {
                    config.set("events.backrooms.tuning.automaticTransitions",false).apply();
                    check(!travelTick(p),"automatic transition switch");
                    config.set("events.backrooms.tuning.automaticTransitions",true).apply();
                }
                PlayerEvents.of(p).random = roll(rolls[i]);
                check(travelTick(p) && p.level()!=here && other.level()==world,"automatic crossing " + i);
            }
            check(p.level()==world && p.blockPosition().equals(outside) && data.get(p)==null
                    && world.getBlockState(head).is(Blocks.STONE),
                    "automatic respawn exit");
            data.set(p,returnPoint);
            check(p.teleportTo(lobby,24,2,24,java.util.Set.of(),0,-90,true),"emergency setup");
            p.hasChangedDimension();
            config.set("enabled",false).apply();
            p.setShiftKeyDown(true);
            for (int i=0;i<99;i++) travelTick(p);
            check(p.level()==lobby,"short crouch");
            travelTick(p);
            check(p.level()==world && data.get(p)==null,"non-operator recovery after disable");
            System.out.println("NIGHTCHECK OK survival noclip, all automatic transitions, safe return and unprivileged recovery");
        } finally {
            p.setRespawnPosition(previousSpawn,false);
            world.setBlock(outside.below(),footing,Block.UPDATE_NONE);
            world.setBlock(head,old,Block.UPDATE_NONE);
            world.setBlock(floor,before,Block.UPDATE_NONE);
            p.setShiftKeyDown(false);
            p.setHealth(health);
            TestSettings.operator(p,true);
            PlayerEvents.stop(p);
        }
    }

    static ServerPlayer player(MinecraftServer server, String name, BlockPos at) {
        var profile = new GameProfile(UUID.randomUUID(), name);
        var level = server.overworld();
        var p = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), p,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public boolean hasClientLoaded() { return true; }
        };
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
            check(command(a, " leave") == 0 && command(a, " spawn") == 0 && command(a, " room") == 0
                    && command(a, " next") == 0, "Backrooms subcommands from outside");
            var notices = new java.util.ArrayList<EventOutcome>();
            var runtime = EventRuntime.of(a);
            runtime.observe(notices::add);
            var pending = runtime.request(EventId.JUMPSCARE, EventCause.MANUAL, EventRun::queue);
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
            survival(a,b,first);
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
