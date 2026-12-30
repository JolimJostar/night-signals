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
        int suites=0, count=0, open=0;
        for (int x=-16;x<=16;x++) for (int z=-16;z<=16;z++) {
            var plan=new LobbyLayout(2468,x,z);
            var repeat=new LobbyLayout(2468,x,z);
            var east=new LobbyLayout(2468,x+1,z);
            var south=new LobbyLayout(2468,x,z+1);
            int crossX=0,crossZ=0;
            for (int n=0;n<16;n++) {
                if (!plan.wall(15,n) && !east.wall(0,n)) crossX++;
                if (!plan.wall(n,15) && !south.wall(n,0)) crossZ++;
            }
            check(crossX>=3 && crossZ>=3,"broken lobby seam "+x+","+z);
            var reach=new java.util.HashSet<Integer>();
            var queue=new java.util.ArrayDeque<Integer>();
            queue.add(136);
            while (!queue.isEmpty()) {
                int i=queue.remove();
                if (plan.wall(i%16,i/16) || !reach.add(i)) continue;
                if (i%16>0) queue.add(i-1);
                if (i%16<15) queue.add(i+1);
                if (i>=16) queue.add(i-16);
                if (i<240) queue.add(i+16);
            }
            for (int i=0;i<256;i++) {
                boolean wall=plan.wall(i%16,i/16);
                check(wall==repeat.wall(i%16,i/16),"non-deterministic layout");
                check(wall!=reach.contains(i),"isolated lobby floor");
            }
            if (plan.suite()) suites++;
            open+=reach.size();
            count++;
        }
        check(suites>count/5 && suites<count/2 && open>count*256*0.68 && open<count*256*0.93,
                "mix of suites and halls with room to walk");
        System.out.println("NIGHTCHECK OK lobby connectivity "+count+" chunks, "+suites+" suites, "
                +open*100/(count*256)+"% open");
        for (var area : BackroomsLevel.values()) {
            var world=server.getLevel(area.key);
            check(world!=null && BackroomsLevel.current(world)==area,"missing "+area);
            for (var start : new int[]{0,-48}) {
                int lights=0;
                var chunks = new HashSet<net.minecraft.world.level.ChunkPos>();
                int feet=area==BackroomsLevel.OFFICE ? 1 : 2;
                for (int x=start;x<start+48;x++) for (int z=start;z<start+48;z++) {
                    var pos=new BlockPos(x,feet,z);
                    var chunk=world.getChunkAt(pos);
                    chunks.add(chunk.getPos());
                    check(!chunk.getBlockState(pos.below()).isAir(),"floor "+area);
                    for (int y=feet;y<=feet+8;y++) {
                        var state=chunk.getBlockState(pos.atY(y));
                        if (state.getLightEmission()>0) lights++;
                        check(!state.is(Blocks.COMMAND_BLOCK) && !state.is(Blocks.JIGSAW)
                                && !state.is(Blocks.CHEST) && !state.is(Blocks.BARREL),"marker or loot");
                        if (area==BackroomsLevel.LOBBY && x>=14 && x<34 && z>=14 && z<34 && y<8)
                            check(state.isAir(),"cramped spawn "+pos);
                    }
                }
                check(chunks.size()==9 && lights>0,"incomplete or unlit "+area);
                check(Backrooms.landing(world,area,start/48,start/48,false)!=null,"unsafe landing "+area);
            }
            System.out.println("NIGHTCHECK OK independent terrain "+area);
        }
    }

    private static boolean travelTick(ServerPlayer p) {
        boolean moved=EventCatalog.backroomsTick(p);
        if (p.isChangingDimension()) p.hasChangedDimension();
        return moved;
    }

    private static void cross(ServerPlayer p, int x, int y, int z) {
        var feet=new BlockPos(x,y,z);
        var world=p.level();
        world.getChunkAt(feet);
        check(BackroomsSurvival.marked(world,feet.below()) && world.isEmptyBlock(feet)
                && world.isEmptyBlock(feet.above()),"threshold "+feet+" in "+world.dimension());
        p.snapTo(x+0.5,y,z+0.5,0,0);
        p.setOnGround(true);
        check(travelTick(p) && (p.level()!=world || p.getY()!=y),"automatic crossing "+world.dimension());
    }

    private static void survival(ServerPlayer p, ServerPlayer other, BlockPos start) {
        var world=p.level();
        var server=world.getServer();
        var data=world.getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var head=start.above();
        var old=world.getBlockState(head);
        var floor=start.east().below();
        var before=world.getBlockState(floor);
        var health=p.getHealth();
        try (var config=new TestSettings()) {
            TestSettings.operator(p,false);
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            config.only("backrooms").isolate(EventId.BACKROOMS).set("manual",false)
                    .set("events.backrooms.tuning.suffocationHits",2).apply();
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
            config.set("events.backrooms.tuning.automaticTransitions",false).apply();
            p.snapTo(72.5,2,22.5,0,0);
            p.setOnGround(true);
            check(!travelTick(p),"automatic transition switch");
            config.set("events.backrooms.tuning.automaticTransitions",true).apply();
            p.setOnGround(false);
            check(!travelTick(p),"airborne above threshold");
            cross(p,72,2,22);
            for (int i=1;i<=5;i++) {
                check(BackroomsLevel.current(p.level()).number==i && data.get(p).equals(returnPoint),
                        "progress and saved origin "+i);
                cross(p,14,i==4 ? 1 : 2,8);
            }
            check(p.getY()<1 && BackroomsLevel.current(p.level())==BackroomsLevel.HOTEL,"boiler transition");
            cross(p,14,BackroomsGenerator.BOILER_Y,8);
            check(p.level()==world && p.position().equals(returnPoint.pos()) && data.get(p)==null
                    && world.getBlockState(head).is(Blocks.STONE),"automatic safe exit");
            var lobby=server.getLevel(BackroomsLevel.LOBBY.key);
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
