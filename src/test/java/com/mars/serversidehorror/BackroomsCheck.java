package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.FilteredText;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.HashSet;
import java.util.UUID;

public final class BackroomsCheck {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError("Backrooms: " + message);
    }

    private static void signs(VanillaBackrooms rooms, boolean russian) {
        String notes = String.join("\n",BedRoom.notes()).replaceAll("\\s+"," ").trim();
        check(BedRoom.notes().length==6 && java.util.Arrays.stream(BedRoom.notes())
                .allMatch(n -> n.split("\n",-1).length==4), "guide length");
        if (russian) check(notes.equals("Привет, надеюсь смогу помочь кому-то перед тем выйду сам "
                + "Строить базу бесполезно, лабиринт каждый раз меняется "
                + "Я следовал за табличками и нашел что-то вроде портала "
                + "Не задерживайся на одном месте, бог в помощь"), "guide wording");
        var found = new HashSet<String>();
        var designs = new HashSet<String>();
        var fronts = new java.util.HashMap<String, Integer>();
        int signs = 0, exits = 0, backs = 0, blank = 0;
        for (var level : new BackroomsLevel[]{BackroomsLevel.LOBBY, BackroomsLevel.STATION}) {
            for (int x = -25; x <= 25; ++x) for (int z = -25; z <= 25; ++z) {
                var root = rooms.plan(level,2468,x,z).getFirst().template();
                if (root.signs.isEmpty() || !found.add(root.key)) continue;
                int physical = 0;
                for (short block : root.blocks)
                    if (root.palette[0][block].getBlock() instanceof net.minecraft.world.level.block.SignBlock) physical++;
                check(physical == root.signs.size(), "orphan sign in " + root.key);
                for (var sign : root.signs.values()) {
                    signs++;
                    StringBuilder design = new StringBuilder();
                    for (var side : java.util.List.of(DataComponents.SIGN_TEXT_FRONT, DataComponents.SIGN_TEXT_BACK)) {
                        var lines = sign.get(side).getMessages(false).stream().map(Component::getString).toList();
                        check(lines.size() == 4, "sign line count");
                        String text = String.join("\n",lines);
                        if (side == DataComponents.SIGN_TEXT_FRONT) fronts.merge(text.strip(), 1, Integer::sum);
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
        check(found.size() == 9 && signs == 115 && designs.size() == 21 && blank == 26 && backs == 7 && exits == 4,
                "sign coverage " + found + " " + signs + " " + designs.size() + " " + blank + " " + backs + " " + exits);
        if (russian) {
            var edits = java.util.Map.of("Я уже устал\nздесь сидеть,\nкогда оно\nуже уйдет",1,
                    "Выхода тут нет",1, "Почему я здесь?",9, "Ответь мне",23,
                    "Похоже я\nне вернусь",2, "Хотя бы\nесть еда",1, "тупик, заебись",1);
            edits.forEach((text,n) -> check(fronts.getOrDefault(text,0).equals(n), "sign edit " + text));
        }
        System.out.println("NIGHTCHECK OK 115 Backrooms signs, both faces, " + (russian ? "ru" : "en"));
    }

    private static void garageSpawn(VanillaBackrooms source) {
        var garage = BackroomsLevel.GARAGE;
        var variants = new HashSet<String>();
        for (long seed : new long[]{0, 1, -1, 2468, Long.MIN_VALUE, Long.MAX_VALUE}) {
            check(VanillaBackrooms.pool(garage,seed,0,0).equals("level_1/start"),"lost garage arrival");
            for (int x=-5;x<=5;x++) for (int z=-5;z<=5;z++) {
                if (x==0 && z==0) continue;
                var room=source.plan(garage,seed,x,z).getFirst();
                check(room.template().key.startsWith("level_1/parking/") && room.rotation()==0,
                        "non-garage at "+x+","+z+" seed "+seed);
                variants.add(room.template().key);
            }
        }
        check(variants.size()==4,"missing parking variants "+variants);
        for (var side : new Direction[]{Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST}) {
            var pools=new HashSet<String>();
            for (int seed=0;seed<64;seed++)
                pools.add(VanillaBackrooms.pool(garage,seed,6*side.getStepX(),6*side.getStepZ()));
            check(pools.equals(java.util.Set.of("level_1/parking","level_1/ring1")),"outer garage boundary "+side+" "+pools);
        }
        System.out.println("NIGHTCHECK OK garage arrival, 120 parking rooms across six seeds, four variants and outer boundaries");
    }

    private static void generation(MinecraftServer server) {
        var lobby = BackroomsLevel.LOBBY;
        check(VanillaBackrooms.pool(lobby, 0, 0, 0).equals("level_0/start"), "start");
        check(VanillaBackrooms.pool(lobby, 0, -2, 0).equals("level_0/ring0"), "inner ring");
        check(VanillaBackrooms.pool(lobby, 0, -2, 1).equals("level_0/ring1"), "radial threshold");
        check(VanillaBackrooms.pool(lobby, 0, 19, 0).equals("level_0/ring9"), "outer ring");
        check(VanillaBackrooms.pool(BackroomsLevel.HOTEL, 0, 17, 0).equals("level_5/ring4"), "hotel edge");
        for (var area : BackroomsLevel.values()) {
            var world = BackroomsVisit.of(server).open(area,null);
            check(world != null && BackroomsLevel.current(world) == area, "missing " + area);
            var source = ((BackroomsGenerator)world.getChunkSource().getGenerator()).source;
            check(source != null, "missing data");
            if (area == BackroomsLevel.GARAGE) garageSpawn(source);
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
                if (area == lobby) {
                    var exit = source.lobbyExit(2468, x, z);
                    check(parent.template().exits ? parent.equals(exit) : exit == null,
                            "navigation disagrees with seeded terrain " + x + "," + z);
                }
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
            if (area == lobby) check(seen.size() == 36 && java.util.Collections.disjoint(seen,
                    java.util.Set.of("level_0/common/7","level_0/common/11","level_0/common/20")), "Level 0 pool " + seen);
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
                    if (area == lobby && x == 1 && z == 0) continue;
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
                if (expected.isAir() && (actual.is(Blocks.WALL_TORCH) || actual.is(Blocks.OAK_WALL_SIGN) || actual.is(Blocks.OAK_SIGN))) {
                    var generator=(BackroomsGenerator)world.getChunkSource().getGenerator();
                    var location=pos.atY(y);
                    check(generator.routes!=null,"marker outside lobby");
                    var mark=generator.routes.marks(rx,rz).stream().filter(m -> m.pos().equals(location))
                            .findFirst().orElseThrow();
                    checkMarker(world,mark);
                    continue;
                }
                if (expected != actual && !(expected.isAir() && actual.isAir()))
                    throw new AssertionError(parent.template().key + " " + pos.atY(y) + " expected " + expected + " got " + actual);
            }
        }
        check(chunks.size()==9, "incomplete segment");
        if (rx == 0 && rz == 0) check(lights > 0, "dark entrance");
        System.out.println("NIGHTCHECK OK placed " + plan.getFirst().template().key + " lights " + lights);
    }

    private static void checkMarker(ServerLevel world,LobbyRoutes.Mark mark) {
        var state=world.getBlockState(mark.pos());
        boolean ground=mark.facing()==null;
        check(state.is(mark.torch() ? Blocks.WALL_TORCH : ground ? Blocks.OAK_SIGN : Blocks.OAK_WALL_SIGN)
                && state.canSurvive(world,mark.pos()),"unsupported marker "+mark);
        if (ground) check(state.getValue(net.minecraft.world.level.block.StandingSignBlock.ROTATION)==mark.rotation(),
                "ground sign rotation");
        else check(state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                ==mark.facing(),"wall direction");
        if (mark.torch()) return;
        var sign=(SignBlockEntity)world.getBlockEntity(mark.pos());
        for (var side : ground ? java.util.List.of(SignTextSlot.FRONT,SignTextSlot.BACK) : java.util.List.of(SignTextSlot.FRONT)) {
            var lines=sign.getText(side).getMessages(false);
            check(lines.get(1).getString().equals(Text.pick("EXIT","ВЫХОД")) &&
                    lines.get(2).getString().equals(mark.arrow(side==SignTextSlot.BACK)),"sign text "+mark);
        }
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
            if (area==BackroomsLevel.LOBBY) {
                for (var mark : gen.routes.marks(rx,rz)) {
                    checkMarker(world,mark);
                    if (!mark.torch()) sign=true;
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

    private static void recovery(ServerPlayer p, ServerPlayer other, BlockPos first, BlockPos spawn) throws Exception {
        var world = p.level();
        var returns = world.getDataStorage().computeIfAbsent(BackroomsReturns.TYPE);
        var oldSpawn = p.getRespawnConfig();
        var initial = world.getBlockState(first);
        var stack = new ItemStack(Items.GOLD_INGOT, 11);
        p.getInventory().setItem(22, stack);
        p.giveExperiencePoints(329);
        int xp = p.experienceLevel;
        float progress = p.experienceProgress;
        p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        p.setRespawnPosition(new ServerPlayer.RespawnConfig(
                net.minecraft.world.level.storage.LevelData.RespawnData.of(world.dimension(), spawn,0,0),true),false);
        p.snapTo(first, 40, 0);
        var origin = new BackroomsReturns.Origin(p);
        try {
            for (int test=0; test<6; test++) {
                check(command(p, test == 1 ? " boiler" : "") == 1, "recovery entry " + test);
                var level = p.level();
                BackroomsRecovery.of(p).recover(p);
                check(p.level() == level && p.getInventory().getItem(22) == stack, "normal arrival " + test);
                if (test == 0) mining(p, world, first);
                if (test < 4) {
                    if (test == 2) returns.set(p, null);
                    if (test == 3) {
                        world.setBlock(first, Blocks.STONE.defaultBlockState(), Block.UPDATE_NONE);
                        checkFallbackSave(p, origin.pos());
                    }
                    p.snapTo(24, test == 1 ? -64.01 : 48, 24, 0, 0);
                    p.setDeltaMovement(0,-3,0);
                } else {
                    p.damageCooldownTime = 0;
                    if (test == 4) p.kill(level);
                    else p.hurtServer(level,level.damageSources().lava(),1000);
                    check(p.isAlive() && p.getInventory().getItem(22) == stack, "death intercepted " + test);
                    check(BackroomsRecovery.of(p).awaitingRespawn()
                            && !p.entityTags().contains(BackroomsRecovery.RESPAWN), "death recovery needs no player tag");
                    checkFallbackSave(p, origin.pos());
                }
                try (var disabled = new TestSettings()) {
                    disabled.set("enabled",false).apply();
                    BackroomsRecovery.of(p).recover(p);
                }
                if (p.isChangingDimension()) p.hasChangedDimension();
                check(p.level()==world && returns.get(p)==null && other.level()==world, "personal recovery " + test);
                check(test < 2 ? origin.equals(new BackroomsReturns.Origin(p)) : p.blockPosition().equals(spawn),
                        "wrong recovery target " + test + " " + p.position());
                check(p.getInventory().getItem(22)==stack && stack.getCount()==11 && p.experienceLevel==xp
                        && p.totalExperience==329 && p.experienceProgress==progress, "equipment or XP " + test);
                check(p.getDeltaMovement().lengthSqr()==0 && p.isAlive(), "unsafe recovery " + test);
                if (test == 3) world.setBlock(first,initial,Block.UPDATE_NONE);
                p.snapTo(first,40,0);
            }
            System.out.println("NIGHTCHECK OK roof, void, missing and blocked origins, kill and lava keep gear and XP");
        } finally {
            world.setBlock(first,initial,Block.UPDATE_NONE);
            p.setRespawnPosition(oldSpawn,false);
        }
    }

    private static java.util.List<Entity> drops;

    public static void observeLoot(Entity entity) {
        if (drops != null && (entity instanceof ItemEntity || entity instanceof ExperienceOrb)) drops.add(entity);
    }

    private static net.minecraft.nbt.CompoundTag snapshot(ServerPlayer player) {
        var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(
                net.minecraft.util.ProblemReporter.DISCARDING, player.registryAccess());
        player.saveWithoutId(out);
        return out.buildResult();
    }

    private static void checkFallbackSave(ServerPlayer player, net.minecraft.world.phys.Vec3 origin) {
        var tag = snapshot(player);
        var recovery = new BackroomsRecovery();
        recovery.load(net.minecraft.world.level.storage.TagValueInput.create(
                net.minecraft.util.ProblemReporter.DISCARDING, player.registryAccess(), tag));
        check(recovery.awaitingRespawn() && tag.getStringOr("Dimension", "").equals("minecraft:overworld")
                && !tag.read("Pos", net.minecraft.world.phys.Vec3.CODEC).orElseThrow().equals(origin)
                && Backrooms.inside(player.level()), "blocked origin or pending death saves outside without live travel");
    }

    private static void mining(ServerPlayer p, ServerLevel outside, BlockPos start) {
        var rule = net.minecraft.world.level.gamerules.GameRules.BLOCK_DROPS;
        boolean original = outside.getGameRules().get(rule);
        drops = new java.util.ArrayList<>();
        try {
            outside.getGameRules().set(rule,true,outside.getServer());
            check(p.level().getGameRules().get(rule), "vanilla drops enabled for control");
            breakBlocks(p,outside,start);
        } finally {
            outside.getGameRules().set(rule,original,outside.getServer());
            drops.forEach(Entity::discard);
            drops = null;
        }
    }

    private static void breakBlocks(ServerPlayer p, ServerLevel outside, BlockPos start) {
        var level = p.level();
        var pos = p.blockPosition().east(2);
        check(level.isEmptyBlock(pos), "mining fixture");
        var tool = new ItemStack(Items.DIAMOND_PICKAXE);
        p.getInventory().setItem(0,tool);
        for (var block : new Block[]{Blocks.DIAMOND_ORE, Blocks.CHEST}) {
            level.setBlock(pos,block.defaultBlockState(),Block.UPDATE_NONE);
            if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container chest)
                chest.setItem(0,new ItemStack(Items.EMERALD,5));
            check(p.gameMode.destroyBlock(pos) && level.isEmptyBlock(pos), "real mining " + block);
        }
        Block.popResource(level,pos,new ItemStack(Items.APPLE));
        check(drops.isEmpty(), "block drops or XP " + drops);
        var item = new ItemEntity(level,pos.getX(),pos.getY(),pos.getZ(),new ItemStack(Items.APPLE));
        check(level.addFreshEntity(item) && drops.equals(java.util.List.of(item)), "ordinary item blocked");
        Block.popResource(outside,start,new ItemStack(Items.APPLE));
        check(drops.size() == 2 && drops.getLast().level() == outside, "outside drops changed " + drops);
        System.out.println("NIGHTCHECK OK Backrooms ore and chest no drops, outside and voluntary drops unaffected");
    }

    static ServerPlayer player(MinecraftServer server, String name, BlockPos at) {
        return player(server, new GameProfile(UUID.randomUUID(), name), at);
    }

    static ServerPlayer player(MinecraftServer server, GameProfile profile, BlockPos at) {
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

    private static void temporary(ServerPlayer a, ServerPlayer b, BlockPos first, BlockPos second) throws Exception {
        var stairs = Blocks.OAK_STAIRS.defaultBlockState();
        check(LobbyDecor.canCopy(stairs) && !LobbyDecor.canCopy(stairs.setValue(
                        net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true))
                && !LobbyDecor.canCopy(Blocks.INFESTED_STONE.defaultBlockState())
                && !LobbyDecor.canCopy(Blocks.CHEST.defaultBlockState()), "copy only dry, inert blocks");
        var world = a.level();
        var server = world.getServer();
        BackroomsVisit.tick(server);
        for (var area : BackroomsLevel.values()) check(server.getLevel(area.key)==null,"still registered " + area);
        var head = first.north(14);
        var foot = head.south();
        var old = a.getRespawnConfig();
        var bed = Blocks.BED.red().defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING, net.minecraft.core.Direction.NORTH);
        var part = net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART;
        var restore = new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        for (var pos : java.util.List.of(head,foot,head.east(),head.west(),head.below(),foot.below())) {
            check(world.isEmptyBlock(pos),"occupied test fixture");
            restore.put(pos,world.getBlockState(pos));
        }
        a.snapTo(first,0,0);
        b.snapTo(second,0,0);
        try {
            world.setBlock(head.below(),Blocks.OAK_PLANKS.defaultBlockState(),Placement.FLAGS);
            world.setBlock(foot.below(),Blocks.OAK_PLANKS.defaultBlockState(),Placement.FLAGS);
            world.setBlock(head,bed.setValue(part,net.minecraft.world.level.block.state.properties.BedPart.HEAD),Placement.FLAGS);
            world.setBlock(foot,bed.setValue(part,net.minecraft.world.level.block.state.properties.BedPart.FOOT),Placement.FLAGS);
            world.setBlock(head.east(),Blocks.GLASS.defaultBlockState(),Placement.FLAGS);
            world.setBlock(head.west(),Blocks.CHEST.defaultBlockState(),Placement.FLAGS);
            var chest = (net.minecraft.world.level.block.entity.ChestBlockEntity)world.getBlockEntity(head.west());
            chest.setItem(0,new ItemStack(Items.DIAMOND,3));
            a.setRespawnPosition(new ServerPlayer.RespawnConfig(
                    net.minecraft.world.level.storage.LevelData.RespawnData.of(world.dimension(),head,0,0),false),false);
            check(command(b,"")==1,"initial guest");
            var lobby = (BackroomsVisit.MazeLevel)b.level();
            for (int z : new int[]{7,10,37,40}) {
                check(lobby.isEmptyBlock(new BlockPos(48,5,z))
                        && lobby.getBlockState(new BlockPos(48,6,z)).is(Blocks.STRIPPED_BIRCH_WOOD)
                        && lobby.getBlockState(new BlockPos(48,7,z)).is(Blocks.STRIPPED_BIRCH_WOOD),"door trim");
            }
            var slot = new BlockPos(54,3,6);
            check(lobby.isEmptyBlock(slot),"unexpected copy without bed");
            lobby.setBlock(slot,Blocks.GOLD_BLOCK.defaultBlockState(),Placement.FLAGS);
            check(command(a,"")==1 && a.level()==lobby,"shared visit");
            var copy = slot.east(12);
            check(lobby.getBlockState(slot).is(Blocks.GOLD_BLOCK) && lobby.isEmptyBlock(copy)
                    && lobby.isEmptyBlock(copy.south()) && lobby.getBlockState(copy.below()).is(Blocks.OAK_PLANKS)
                    && lobby.getBlockState(copy.south().below()).is(Blocks.OAK_PLANKS)
                    && lobby.getBlockState(copy.east()).is(Blocks.GLASS) && lobby.isEmptyBlock(copy.west()),
                    "bed surroundings without either bed half");
            check(!(lobby.getBlockEntity(new BlockPos(30,2,28)) instanceof SignBlockEntity), "unexpected seventh guide board");
            for (int x : new int[]{20,22,23,25,26,28}) {
                var sign = lobby.getBlockEntity(new BlockPos(x,2,28));
                check(sign instanceof net.minecraft.world.level.block.entity.SignBlockEntity note
                        && note.getText(net.minecraft.world.level.block.entity.SignTextSlot.FRONT).hasMessage(false)
                        && note.getText(net.minecraft.world.level.block.entity.SignTextSlot.BACK).hasMessage(false),
                        "guide " + x);
            }
            var tag = snapshot(a);
            check(tag.getBooleanOr(BackroomsRecovery.RETURN,false) && tag.getStringOr("Dimension","").equals("minecraft:overworld")
                    && tag.read("Pos",net.minecraft.world.phys.Vec3.CODEC).orElseThrow()
                    .equals(net.minecraft.world.phys.Vec3.atBottomCenterOf(first)),
                    "save while visiting " + tag.get("Pos"));
            check(command(a," 1")==1 && command(b," leave")==1,"split party");
            BackroomsVisit.tick(server);
            check(server.getLevel(lobby.dimension())==lobby && command(a," 0")==1 && a.level()==lobby
                    && lobby.getBlockState(slot).is(Blocks.GOLD_BLOCK) && lobby.isEmptyBlock(new BlockPos(77,2,6)),
                    "reset or duplicate while occupied");
            check(command(a," leave")==1,"last guest left");
            check(command(b,"")==1 && b.level()!=lobby
                    && b.level().getSeed()!=lobby.getSeed() && b.level().isEmptyBlock(slot)
                    && b.level().isEmptyBlock(copy.below()) && b.level().isEmptyBlock(copy.east()),"fresh generation");
            check(command(b," leave")==1 && chest.getItem(0).getCount()==3
                    && world.getBlockState(head)==bed.setValue(part,net.minecraft.world.level.block.state.properties.BedPart.HEAD)
                    && world.getBlockState(foot)==bed.setValue(part,net.minecraft.world.level.block.state.properties.BedPart.FOOT),
                    "original build and chest");
            BackroomsVisit.tick(server);
            System.out.println("NIGHTCHECK OK shared visit, bed surroundings only, guide, safe save and last exit reset");
        } finally {
            a.setRespawnPosition(old,false);
            restore.forEach((pos,state) -> world.setBlock(pos,state,Placement.FLAGS));
        }
    }

    private static void build(ServerPlayer author, BlockPos pos, Block block) {
        var stack = new ItemStack(block);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
        var context = new BlockPlaceContext(author,net.minecraft.world.InteractionHand.MAIN_HAND,stack,hit);
        check(((BlockItem)stack.getItem()).place(context).consumesAction()
                && author.level().getBlockState(pos).is(block),"real placement " + block);
    }

    private static void write(ServerPlayer author, SignBlockEntity sign, String text) {
        var empty = FilteredText.passThrough("");
        sign.setAllowedPlayerEditor(author.getUUID());
        sign.updateSignText(author,SignTextSlot.FRONT,java.util.List.of(FilteredText.passThrough(text),
                FilteredText.fullyFiltered("Секрет"),empty,empty));
    }

    private static void fragments(ServerPlayer guest, ServerPlayer author, BlockPos start) throws Exception {
        var world = guest.level();
        var server = world.getServer();
        var archive = BackroomsVisit.of(server).archive;
        var a = start.south(7);
        var b = a.east(7);
        var s = a.west(4);
        var positions = java.util.List.of(a,a.above(),a.above(2),b,b.above(),s,s.below(),s.east(),s.east().above());
        for (var pos : positions) check(world.isEmptyBlock(pos),"occupied fragment fixture");
        try {
            build(author,a,Blocks.BOOKSHELF);
            build(author,a.above(),Blocks.GLASS);
            build(author,a.above(2),Blocks.CHEST);
            build(author,b,Blocks.BRICKS);
            build(author,b.above(),Blocks.OAK_PLANKS);
            build(guest,s.east(),Blocks.COBBLESTONE);
            build(guest,s.east().above(),Blocks.COBBLESTONE);
            world.setBlock(s.below(),Blocks.STONE.defaultBlockState(),Placement.FLAGS);
            world.setBlock(s,Blocks.OAK_SIGN.defaultBlockState(),Placement.FLAGS);
            var source = (SignBlockEntity)world.getBlockEntity(s);
            write(author,source,"Первое");
            write(author,source,"Второе");
            write(guest,source,"Своё");
            try (var options = new TestSettings()) {
                options.set("privacy.recordSigns",false).set("privacy.rememberLocations",false).apply();
                write(author,source,"Скрыто");
                check(archive.draw(guest.getUUID(),1,LobbyFragments.EMPTY).equals(LobbyFragments.EMPTY),"private replay");
            }
            check(command(guest,"")==1,"open gallery");
            var lobby = (BackroomsVisit.MazeLevel)guest.level();
            var first = lobby.trip.fragments;
            check(first.pieces().size()==1 && first.messages().size()==1, "other authors " + first);
            var piece = first.pieces().getFirst();
            var message = first.messages().getFirst();
            check(piece.cells().size()==2 && !piece.cells().containsValue(Blocks.COBBLESTONE.defaultBlockState())
                    && java.util.Set.of("Первое","Второе").contains(message.lines().getFirst())
                    && !message.filtered().equals(message.lines()), "author or filter " + first);
            check(command(author,"")==1 && author.level()==lobby,"same fragments for late arrivals");
            boolean seenBuild=false, seenSign=false;
            for (int r=1; r<=3 && !(seenBuild && seenSign); r++) {
                for (int rx=-r; rx<=r && !(seenBuild && seenSign); rx++) for (int rz=-r; rz<=r; rz++) {
                    if (Math.max(Math.abs(rx),Math.abs(rz))!=r || rx==1 && rz==0) continue;
                    for (var pos : BlockPos.betweenClosed(new BlockPos(rx*48,2,rz*48),new BlockPos(rx*48+47,2,rz*48+47))) {
                        var state = lobby.getBlockState(pos);
                        if (state==piece.cells().get(BlockPos.ZERO) && lobby.getBlockState(pos.above())==
                                piece.cells().get(BlockPos.ZERO.above())) seenBuild=true;
                        if (state.is(Blocks.OAK_SIGN) && lobby.getBlockEntity(pos) instanceof SignBlockEntity copy
                                && copy.getText(SignTextSlot.FRONT).getMessages(false).stream()
                                .map(Component::getString).toList().equals(message.lines())) {
                            check(copy.getText(SignTextSlot.BACK).getMessages(true).stream()
                                    .map(Component::getString).toList().equals(message.filtered()), "filtered sign");
                            seenSign=true;
                        }
                    }
                    if (seenBuild && seenSign) break;
                }
            }
            check(seenBuild && seenSign,"generated build and sign " + seenBuild + " " + seenSign);
            EventCatalog.signEdited(author, net.minecraft.world.level.block.entity.SignText.EMPTY,
                    source.getText(SignTextSlot.FRONT), true);
            check(command(author," leave")==1 && command(guest," leave")==1 && command(guest,"")==1,"regenerate");
            var second = ((BackroomsVisit.MazeLevel)guest.level()).trip.fragments;
            check(second.pieces().size()==1 && second.messages().size()==1
                    && !first.pieces().equals(second.pieces()) && !first.messages().equals(second.messages())
                    && !second.messages().getFirst().lines().contains("Скрыто"),"rotation " + second);
            check(command(guest," leave")==1 && world.getBlockEntity(s)==source
                    && world.getBlockState(a).is(Blocks.BOOKSHELF),"untouched originals");
            BackroomsVisit.tick(server);
        } finally {
            for (var p : positions.reversed()) world.setBlock(p,Blocks.AIR.defaultBlockState(),Placement.FLAGS);
        }
        check(archive.draw(guest.getUUID(),2,LobbyFragments.EMPTY).pieces().isEmpty(),"remove stale placements");
        System.out.println("NIGHTCHECK OK real Overworld placements, filtered signs, guest exclusion and visit rotation");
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
            MazeCheck.run(a,b);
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
            recovery(a,b,first,second);
            temporary(a,b,first,second);
            fragments(a,b,first);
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
