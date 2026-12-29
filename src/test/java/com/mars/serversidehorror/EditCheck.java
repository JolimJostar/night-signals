package com.mars.serversidehorror;

import java.util.HashSet;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import static com.mars.serversidehorror.EventCause.*;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventOutcome.Phase.*;
import static com.mars.serversidehorror.SettingsCheck.require;

public final class EditCheck {
    private static ClientboundBlockUpdatePacket lastBlock(List<Packet<?>> packets) {
        return packets.stream().filter(ClientboundBlockUpdatePacket.class::isInstance)
                .map(ClientboundBlockUpdatePacket.class::cast).reduce((a,b) -> b).orElseThrow();
    }

    private static boolean heard(List<Packet<?>> packets, String text) {
        return packets.stream().anyMatch(p -> p instanceof ClientboundSystemChatPacket chat && chat.content().getString().contains(text));
    }

    private static String lastData(List<Packet<?>> packets) {
        return packets.stream().filter(ClientboundBlockEntityDataPacket.class::isInstance)
                .map(ClientboundBlockEntityDataPacket.class::cast).reduce((a,b) -> b).orElseThrow().getTag().toString();
    }

    private static void signMessages(ServerPlayer viewer) {
        var random = net.minecraft.util.RandomSource.create(17);
        for (var pool : List.of(ConfigLists.SIGNS, ConfigLists.BED_SIGNS, ConfigLists.LOGOUT_SIGNS))
            for (String line : pool)
                require(line.isBlank() || !line.equals(Text.tr(line)), "Russian text for " + line);
        require(SignMessages.render(ConfigLists.GROUP_SIGN, List.of("A"), random) == null
                && SignMessages.render(ConfigLists.GROUP_SIGN, List.of("A","B","C","D"), random) == null,
                "group sign suppressed for one or four");
        require(SignMessages.render(ConfigLists.GROUP_SIGN, List.of("A",".B"), random).equals("Вас было 2\nA\n.B\n")
                && SignMessages.render(ConfigLists.GROUP_SIGN, List.of("A","B","C"), random).equals("Вас было 3\nA\nB\nC"),
                "one row per online player, no duplicate or placeholder");
        require(SignMessages.render(ConfigLists.COMPANY_SIGN, List.of("A","B"), random).endsWith("\nA")
                && SignMessages.render(ConfigLists.ALONE_SIGN, List.of("A"), random).startsWith("\nA\n")
                && SignMessages.render(ConfigLists.TELL_SIGN, List.of("A","B"), random).contains("\nB,\n")
                && SignMessages.render(ConfigLists.TELL_SIGN, List.of("A"), random) == null,
                "address viewer or name another player");
        require(SignMessages.row("ABCDEFGHIJKLMNOP,",true).getStyle().getFont().equals(
                new net.minecraft.network.chat.FontDescription.Resource(net.minecraft.resources.Identifier.parse("minecraft:uniform"))),
                "fit long names in one row");
        var run = EventRuntime.of(viewer).request(SIGN, MANUAL, EventRun::queue);
        require(SignMessages.pick(run, ConfigLists.BED_SIGNS).contains("кровать?")
                && SignMessages.pick(run, ConfigLists.LOGOUT_SIGNS).contains("Ты исчез здесь")
                && SignMessages.pick(run, List.of("{player}")).equals("{player}"),"specific locations, literal custom messages");
        PlayerEvents.stop(viewer);
    }

    public static void illusions(CommandSourceStack op, ServerPlayer other, ServerPlayer player, BlockPos at,
                                 List<Packet<?>> packets) throws Exception {
        var level = player.level();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var source = op.withEntity(player);
        var wall = at.south(2);
        var target = at.south(4);
        var before = new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        var storage = level.getServer().overworld().getDataStorage();
        var memory = PlayerMemory.of(level.getServer());
        var a = player.position();
        var b = other.position();
        try (var config = new TestSettings()) {
            PlayerEvents.stopAll();
            storage.set(PlayerMemory.TYPE, new PlayerMemory());
            for (var p : List.of(target,wall,wall.above(),at.east(2).south(2),at.east(2).south(2).above(),
                    at.west(6), at.west(6).above(3), at.west(6).east(2))) {
                before.put(p, level.getBlockState(p));
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            }
            config.only("sign","head").set("privacy.resolveTextures", false).set("capabilities.worldEdits", false)
                    .set("events.sign.tuning.texts", List.of("Строка 1\nСтрока 2")).apply();
            signMessages(player);
            player.snapTo(at,0,17);
            other.snapTo(at,0,17);
            packets.clear();
            try (var stock = new TestSettings()) {
                stock.only().apply();
                PlayerEvents.of(player).random = net.minecraft.util.RandomSource.create(37);
                boolean group = false;
                for (int i = 0; i < 100 && !group; i++) {
                    require(dispatcher.execute("horror sign",source) == 1, "stock sign");
                    var tag = lastData(packets);
                    require(!tag.contains("{player") && !tag.contains("Ты исчез здесь") && !tag.contains("кровать?"),
                            "no raw tokens or context-only text in general signs");
                    group = tag.contains("Вас было 2") && tag.contains(player.getScoreboardName())
                            && tag.contains(other.getScoreboardName());
                    require(Decorations.dismiss(player,target), "dismiss each sign");
                }
                require(group, "group sign with both connected names");
                PlayerEvents.stop(player);
                packets.clear();
            }
            require(dispatcher.execute("horror sign",op)==1 && dispatcher.execute("horror head Alex",op)==1
                    && packets.stream().noneMatch(p -> p instanceof ClientboundBlockUpdatePacket
                    || p instanceof ClientboundBlockEntityDataPacket), "co-located bystander sees nothing");
            PlayerEvents.stop(other);
            var runtime = EventRuntime.of(player);
            var notices = new java.util.ArrayList<EventOutcome>();
            runtime.observe(notices::add);
            require(dispatcher.execute("horror sign",source)==1 && lastBlock(packets).getPos().equals(target)
                    && lastBlock(packets).getBlockState().is(Blocks.OAK_SIGN) && lastData(packets).contains("Строка 2")
                    && lastData(packets).contains("back_text") && level.isEmptyBlock(target)
                    && level.getBlockEntity(target)==null,"private double-sided sign, empty world");
            for(int i=0;i<10;i++) PlayerEvents.tick();
            require(notices.stream().filter(n -> n.phase()==DISCOVERED && n.id()==SIGN).count()==1
                    && runtime.has(SIGN),"one sign discovery");
            player.setYRot(180);
            for (var p : List.of(wall,wall.above())) level.setBlock(p,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            PlayerEvents.tick();
            require(runtime.has(SIGN),"sign stays behind cover");
            player.snapTo(at.east(40),0,0);
            PlayerEvents.tick();
            require(!runtime.has(SIGN) && lastBlock(packets).getBlockState().isAir(),"leaving sign area");
            for (var p : List.of(wall,wall.above())) level.setBlock(p,Blocks.GLASS.defaultBlockState(),Block.UPDATE_NONE);
            player.snapTo(at,0,18);
            require(dispatcher.execute("horror head Alex",source)==1 && lastData(packets).contains("Alex")
                    && level.isEmptyBlock(target),"named skull profile");
            int first = lastBlock(packets).getBlockState().getValue(SkullBlock.ROTATION);
            for(int i=0;i<5;i++) PlayerEvents.tick();
            require(notices.stream().noneMatch(n -> n.phase()==DISCOVERED && n.id()==HEAD),"no early discovery");
            for(int i=0;i<5;i++) PlayerEvents.tick();
            require(notices.stream().filter(n -> n.phase()==DISCOVERED && n.id()==HEAD).count()==1
                    && lastBlock(packets).getBlockState().getValue(SkullBlock.ROTATION)==first,"still while watched through glass");
            player.setYRot(65);
            PlayerEvents.tick();
            require(first != 8 && lastBlock(packets).getBlockState().getValue(SkullBlock.ROTATION)==8,
                    "turns north toward player after look-away");
            player.setYRot(0);
            for (var p : List.of(wall,wall.above())) level.setBlock(p,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            PlayerEvents.tick();
            require(!runtime.has(HEAD) && lastBlock(packets).getBlockState().isAir(),"cover clears head");
            for (var p : List.of(wall,wall.above())) level.setBlock(p,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            for (var cmd : List.of("horror myhead","horror sign")) {
                require(dispatcher.execute(cmd,source)==1,"private break fixture");
                var box = new net.minecraft.world.phys.AABB(target).inflate(2);
                var items = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,box).size();
                player.gameMode.handleBlockBreakAction(target,ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                        net.minecraft.core.Direction.UP,level.getMaxY(),1);
                require(lastBlock(packets).getBlockState().isAir() && !runtime.has(SELF_HEAD) && !runtime.has(SIGN)
                        && level.isEmptyBlock(target) && level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,box).size()==items,
                        "no loot or world change for " + cmd);
            }
            require(dispatcher.execute("horror head Alex",source)==1,"replacement fixture");
            level.setBlock(target,Blocks.DIAMOND_BLOCK.defaultBlockState(),Block.UPDATE_NONE);
            PlayerEvents.tick();
            require(lastBlock(packets).getBlockState().is(Blocks.DIAMOND_BLOCK) && level.getBlockState(target).is(Blocks.DIAMOND_BLOCK)
                    && !runtime.has(HEAD),"restore real build");
            level.setBlock(target,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            player.snapTo(at,0,0);
            require(!DecorationSites.outsideView(player,at.offset(3,0,6),true) && DecorationSites.outsideView(player,at.offset(7,0,2),true),
                    "conservative 90 degree FOV");
            var sign = runtime.request(SIGN,NATURAL);
            for(int i=0;i<100 && sign.queued();i++) PlayerEvents.tick();
            require(sign.started() && DecorationSites.outsideView(player,lastBlock(packets).getPos(),true)
                    && runtime.escalation.graceTicks()>0,"open field sign outside view, no follow-up");
            PlayerEvents.stop(player);
            require(lastBlock(packets).getBlockState().isAir(),"stop restores air");
            var head = EventRuntime.of(player).request(HEAD,NATURAL);
            for(int i=0;i<100 && head.queued();i++) PlayerEvents.tick();
            require(head.started() && DecorationSites.behind(player,lastBlock(packets).getPos()),"rear head");
            PlayerEvents.stop(player);
            try (var check = new TestSettings()) {
                check.only().set("privacy.resolveTextures",false).set("events.head.tuning.maxRadius",6).apply();
                packets.clear();
                require(dispatcher.execute("horror check head corner",source)==1,"queue corner in open field");
                for (int i=0;i<20 && EventRuntime.of(player).has(HEAD);i++) PlayerEvents.tick();
                require(!EventRuntime.of(player).has(HEAD) && heard(packets,DecorationCheck.CORNER.failed())
                        && packets.stream().noneMatch(ClientboundBlockUpdatePacket.class::isInstance),"corner never falls back to behind");
                require(dispatcher.execute("horror check head behind Alex",source)==1,"named rear test");
                for (int i=0;i<20 && EventRuntime.of(player).queued(HEAD);i++) PlayerEvents.tick();
                var pos = lastBlock(packets).getPos();
                require(DecorationSites.behind(player,pos) && heard(packets,"behind · "+pos.toShortString())
                        && lastData(packets).contains("Alex") && level.isEmptyBlock(pos),"head check uses real search");
                var delta = DecorationSites.target(pos,false).subtract(player.getEyePosition());
                player.snapTo(at,(float)Math.toDegrees(Math.atan2(-delta.x,delta.z)),
                        (float)-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z))));
                for (int i=0;i<6;i++) PlayerEvents.tick();
                require(heard(packets,Text.pick("Head discovered","Голова замечена")),"check discovery feedback");
                player.snapTo(at,0,0);
                PlayerEvents.tick();
                require(heard(packets,Text.pick("Head turned","Голова повернулась")),"check turn feedback");
                require(dispatcher.execute("horror sign",source)==1 && dispatcher.execute("horror check stop",source)==1
                        && lastBlock(packets).getBlockState().isAir() && EventRuntime.of(player).has(SIGN)
                        && !EventRuntime.of(player).has(HEAD),"stop keeps ordinary previews");
                PlayerEvents.stop(player);
            }
            var obstacle = at.east(2).south(2);
            for (var p : List.of(obstacle,obstacle.above())) level.setBlock(p,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            var turn = at.south(4).east(4);
            ScanBudget.beginTick();
            var testRun = EventRuntime.of(player).request(HEAD, MANUAL, EventRun::queue);
            require(DecorationSites.corner(player,turn) && !DecorationSites.exposed(testRun,turn,false,0),"concealed walkable corner");
            PlayerEvents.stop(player);
            require(dispatcher.execute("horror check head corner Alex",source)==1,"check corner");
            for (int i=0;i<50 && EventRuntime.of(player).queued(HEAD);i++) PlayerEvents.tick();
            require(DecorationSites.corner(player,lastBlock(packets).getPos()) && heard(packets,"corner · ")
                    && dispatcher.execute("horror check stop",source)==1,"check corner only");
            PlayerEvents.stop(player);
            boolean foundCorner = false;
            for (int seed = 0; seed < 16 && !foundCorner; seed++) {
                PlayerEvents.of(player).random = net.minecraft.util.RandomSource.create(seed);
                var hidden = EventRuntime.of(player).request(EventCatalog.ranged(HEAD,4,6,"Alex"),OPERATOR);
                for (int i=0;i<10 && hidden.queued();i++) PlayerEvents.tick();
                require(hidden.started(), "operator head search");
                var site = lastBlock(packets).getPos();
                if (DecorationSites.corner(player,site)) {
                    foundCorner = true;
                    PlayerEvents.tick();
                    require(hidden.live(), "unseen corner head waits behind cover");
                    player.snapTo(at.south(site.getZ()-at.getZ()),0,0);
                    PlayerEvents.tick();
                    player.snapTo(at,0,0);
                    PlayerEvents.tick();
                    require(!hidden.live(), "corner head clears on losing sight");
                }
                PlayerEvents.stop(player);
            }
            require(foundCorner,"operator reaches a corner");
            config.only("sign").set("events.sign.tuning.texts",List.of()).set("events.sign.tuning.logoutTexts",List.of("Здесь"))
                    .set("events.sign.tuning.minRadius",3).set("events.sign.tuning.maxRadius",9).apply();
            var bed = at.west(6);
            player.snapTo(bed,0,0);
            PlayerMemory.leave(player);
            player.snapTo(at,0,0);
            var contextual = EventRuntime.of(player).request(SIGN,NATURAL);
            for(int i=0;i<30 && contextual.queued();i++) PlayerEvents.tick();
            require(contextual.started() && lastBlock(packets).getPos().distSqr(bed)<=9 && lastData(packets).contains("Здесь"),
                    "logout context restricted to original location");
            PlayerEvents.stop(player);
            require(dispatcher.execute("horror check sign logout",source)==1,"check logout");
            for (int i=0;i<30 && EventRuntime.of(player).queued(SIGN);i++) PlayerEvents.tick();
            require(heard(packets,"logout · ") && lastBlock(packets).getPos().distSqr(bed)<=9,"logout selector");
            PlayerEvents.stop(player);
            config.set("privacy.rememberLocations",false).apply();
            require(dispatcher.execute("horror check sign logout",source)==0,"check honors privacy");
            require(!EventRuntime.of(player).request(SIGN,NATURAL).accepted(),"no location lookup when disabled");
            config.set("privacy.rememberLocations",true).apply();
            homeSigns(player,other,at,packets,source);
            System.out.println("NIGHTCHECK OK private signs and skulls, discovery, gaze, cover, no drops, contexts and cleanup");
        } finally {
            PlayerEvents.stopAll();
            before.forEach((p,state) -> level.setBlock(p,state,Block.UPDATE_NONE));
            storage.set(PlayerMemory.TYPE,memory);
            player.snapTo(a.x,a.y,a.z,0,0);
            other.snapTo(b.x,b.y,b.z,0,0);
            packets.clear();
        }
    }

    private static void doorway(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos,state,Block.UPDATE_NONE);
        level.setBlock(pos.above(),state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER),Block.UPDATE_NONE);
    }

    private static DoorAccess.Entrance nearestDoor(ServerPlayer player) {
        var bed = DoorAccess.respawnBed(player);
        if (bed == null) return null;
        var scan = new DoorAccess.Nearest(player.level(),bed);
        var budget = new ScanBudget();
        for (int i=0;i<300;i++) {
            ScanBudget.beginTick();
            if (scan.advance(budget)) return scan.result(player);
        }
        throw new AssertionError("door search stalled");
    }

    private static void homeSigns(ServerPlayer player, ServerPlayer other, BlockPos at, List<Packet<?>> packets,
                                  CommandSourceStack source) throws Exception {
        var level = player.level();
        var oldSpawn = player.getRespawnConfig();
        var old = new java.util.HashMap<BlockPos,BlockState>();
        var bed = at.north(18).west(14);
        var door = bed.east(20);
        var oak = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING,Direction.EAST);
        var open = oak.setValue(DoorBlock.OPEN,true);
        var stone = Blocks.STONE.defaultBlockState();
        var air = Blocks.AIR.defaultBlockState();
        var point = LevelData.RespawnData.of(level.dimension(),bed,0,0);
        var active = new ServerPlayer.RespawnConfig(point,false);
        try (var settings = new TestSettings()) {
            PlayerEvents.stopAll();
            settings.only("sign").apply();
            player.snapTo(at,0,0);
            for (var pos : BlockPos.betweenClosed(bed.offset(-1,-1,-2),door.offset(3,4,2))) {
                var p = pos.immutable();
                old.put(p,level.getBlockState(p));
                boolean roof = p.getY()==bed.getY()+3 && p.getX()>=bed.getX() && p.getX()<=door.getX()
                        && Math.abs(p.getZ()-bed.getZ())<=1;
                level.setBlock(p,roof || p.getY()<bed.getY() ? stone : air,Block.UPDATE_NONE);
            }
            level.setBlock(bed,Blocks.BED.red().defaultBlockState(),Block.UPDATE_NONE);
            var near = bed.east(4);
            var raised = bed.east(2).above(2);
            level.setBlock(bed.above(3),air,Block.UPDATE_NONE);
            level.setBlock(bed.east(8),stone,Block.UPDATE_NONE);
            doorway(level,door,open);
            player.setRespawnPosition(active,false);
            require(nearestDoor(other)==null,"another viewer cannot borrow this bed");
            var entrance = nearestDoor(player);
            require(entrance!=null && entrance.door().equals(door) && entrance.open(),
                    "unframed door 20 blocks away beyond a wall with no roof over bed");
            doorway(level,near,oak);
            require(nearestDoor(player).door().equals(near),"nearest to bed even if player is closer to other door");
            var tied = bed.above(4);
            old.put(tied.above(),level.getBlockState(tied.above()));
            doorway(level,tied,open);
            require(nearestDoor(player).door().equals(near),"equal distance prefers lower door regardless of open state");
            level.setBlock(tied,air,Block.UPDATE_NONE);
            level.setBlock(tied.above(),air,Block.UPDATE_NONE);
            doorway(level,raised,oak);
            require(nearestDoor(player).door().equals(raised),"closer upstairs door");
            level.setBlock(raised.above(),air,Block.UPDATE_NONE);
            require(nearestDoor(player).door().equals(near),"broken door skipped");
            level.setBlock(raised,air,Block.UPDATE_NONE);
            doorway(level,near,oak.setValue(DoorBlock.POWERED,true));
            require(nearestDoor(player).door().equals(near),"powered door qualifies");
            doorway(level,near,Blocks.IRON_DOOR.defaultBlockState().setValue(DoorBlock.FACING,Direction.EAST));
            require(nearestDoor(player).door().equals(near),"iron door qualifies");
            var dispatcher = level.getServer().getCommands().getDispatcher();
            settings.set("limits.scanBlocksPerTick",256).apply();
            ScanBudget.beginTick();
            packets.clear();
            require(dispatcher.execute("horror check",source)==1 && dispatcher.execute("horror check stop",source)==1,
                    "stop pending door report");
            ScanBudget.beginTick();
            require(dispatcher.execute("horror check",source)==1,"nearest door report");
            for (int i=0;i<160 && !heard(packets,near.toShortString());i++) PlayerEvents.tick();
            require(heard(packets,near.toShortString()) && !heard(packets,door.toShortString())
                    && packets.stream().noneMatch(ClientboundBlockUpdatePacket.class::isInstance),"report closest to bed only");
            packets.clear();
            dispatcher.execute("horror check sign open",source);
            for (int i=0;i<160 && EventRuntime.of(player).queued(SIGN);i++) PlayerEvents.tick();
            require(!EventRuntime.of(player).has(SIGN) && heard(packets,DecorationCheck.OPEN.unavailable())
                    && packets.stream().noneMatch(ClientboundBlockUpdatePacket.class::isInstance),
                    "closed nearest door prevents farther open door");
            ScanBudget.beginTick();
            require(dispatcher.execute("horror check sign entrance",source)==1,"budgeted door test");
            for (int i=0;i<200 && EventRuntime.of(player).queued(SIGN);i++) PlayerEvents.tick();
            require(heard(packets,"entrance · ") && nearestDoor(player).beside(lastBlock(packets).getPos())
                    && dispatcher.execute("horror check stop",source)==1,"only the nearest door gets an entrance sign");
            settings.set("limits.scanBlocksPerTick",8192).apply();
            level.setBlock(near,air,Block.UPDATE_NONE);
            level.setBlock(near.above(),air,Block.UPDATE_NONE);
            for (var route : List.of("open","entrance","home","bed","general")) {
                packets.clear();
                ScanBudget.beginTick();
                require(dispatcher.execute("horror check sign "+route,source)==1,"check route "+route);
                for (int i=0;i<120 && EventRuntime.of(player).queued(SIGN);i++) PlayerEvents.tick();
                require(heard(packets,route+" · "),"placed "+route);
                var pos = lastBlock(packets).getPos();
                require(level.isEmptyBlock(pos) && switch (route) {
                    case "bed" -> pos.distSqr(bed)<=9;
                    case "home" -> pos.distSqr(bed)<=36 && level.getBlockState(pos.above(3)).is(Blocks.STONE);
                    case "general" -> pos.distSqr(at)>=100 && pos.distSqr(at)<=900;
                    default -> entrance.beside(pos);
                },"check placement "+route);
                require(dispatcher.execute("horror check stop",source)==1 && lastBlock(packets).getBlockState().isAir(),"clear "+route);
            }
            packets.clear();
            ScanBudget.beginTick();
            require(dispatcher.execute("horror check sign open",source)==1,"queued door sign");
            doorway(level,near,oak);
            for (int i=0;i<120 && EventRuntime.of(player).queued(SIGN);i++) PlayerEvents.tick();
            require(!EventRuntime.of(player).has(SIGN) && packets.stream().noneMatch(ClientboundBlockUpdatePacket.class::isInstance),
                    "new closer door invalidates a queued open-door sign");
            level.setBlock(near,air,Block.UPDATE_NONE);
            level.setBlock(near.above(),air,Block.UPDATE_NONE);
            require(dispatcher.execute("horror check sign",source)==1 && dispatcher.execute("horror check stop",source)==1
                    && !EventRuntime.of(player).has(SIGN),"stop pending check");
            settings.set("events.sign.selfCommand",false).apply();
            require(dispatcher.execute("horror check sign",source)==0,"self command gate");
            settings.set("events.sign.selfCommand",true).apply();
            PlayerEvents.stop(player);
            ScanBudget.beginTick();
            var landing = door.east().north();
            var context = new SignContext(SignContext.Kind.OPEN_ENTRANCE,door,2,ConfigLists.OPEN_ENTRANCE,entrance);
            var probe = EventRuntime.of(player).request(SIGN, MANUAL, EventRun::queue);
            require(context.valid(probe,landing) && !context.accepts(door.east()) && !context.accepts(door.west()),
                    "only beside the threshold");
            doorway(level,door,oak);
            require(!context.valid(probe,landing) && !nearestDoor(player).open(),
                    "a closing door cancels the open-door message");
            doorway(level,door,open);
            level.setBlock(door.above(),air,Block.UPDATE_NONE);
            require(!context.valid(probe,landing),"reject broken upper half");
            doorway(level,door,open);
            level.setBlock(bed,air,Block.UPDATE_NONE);
            require(!context.valid(probe,landing),"missing bed");
            var far = bed.west();
            level.setBlock(far,Blocks.BED.red().defaultBlockState(),Block.UPDATE_NONE);
            level.setBlock(far.above(3),stone,Block.UPDATE_NONE);
            player.setRespawnPosition(new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(level.dimension(),far,0,0),false),false);
            require(nearestDoor(player)==null,"door 21 blocks away");
            level.setBlock(bed,Blocks.BED.red().defaultBlockState(),Block.UPDATE_NONE);
            player.setRespawnPosition(new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(
                    net.minecraft.world.level.Level.NETHER,bed,0,0),false),false);
            require(!context.valid(probe,landing),"same coordinates in another dimension");
            player.setRespawnPosition(new ServerPlayer.RespawnConfig(point,true),false);
            require(!context.valid(probe,landing),"forced spawn cannot reuse remembered bed");
            player.setRespawnPosition(null,false);
            require(!context.valid(probe,landing),"cleared spawn cannot reuse remembered bed");
            player.setRespawnPosition(active,false);
            settings.set("privacy.rememberLocations",false).apply();
            require(!context.valid(probe,landing),"privacy veto");
            settings.set("privacy.rememberLocations",true).apply();
            PlayerEvents.stop(player);
            ScanBudget.beginTick();
            var exhausted = new ScanBudget();
            exhausted.reserve(Settings.current().limits.scanBlocksPerTick());
            require(!new DoorAccess.Nearest(level,bed).advance(exhausted),"no unbudgeted door search");
            var seen = new HashSet<String>();
            // Consecutive small seeds share the same first boolean in LegacyRandomSource.
            var seeds = new java.util.Random(37);
            for (int attempt=0;attempt<160 && seen.size()<6;attempt++) {
                ScanBudget.beginTick();
                PlayerEvents.of(player).random = net.minecraft.util.RandomSource.create(seeds.nextLong());
                packets.clear();
                var sign = EventRuntime.of(player).request(SIGN,NATURAL);
                for (int i=0;i<30 && sign.queued();i++) PlayerEvents.tick();
                if (sign.started()) {
                    var pos = lastBlock(packets).getPos();
                    String data = lastData(packets);
                    for (var group : List.of(ConfigLists.OPEN_ENTRANCE,ConfigLists.ENTRANCE,ConfigLists.INDOORS)) {
                        for (String line : group) {
                            String first = Text.tr(line).strip().lines().findFirst().orElseThrow();
                            if (!data.contains(first)) continue;
                            seen.add(line);
                            require(group == ConfigLists.INDOORS ? level.getBlockState(pos.above(3)).is(Blocks.STONE) && pos.distSqr(bed)<=36
                                    : entrance.beside(pos),"real sign route " + line);
                        }
                    }
                    require(level.isEmptyBlock(pos) && DoorAccess.intact(level,door,open),"sign cannot edit house");
                }
                PlayerEvents.stop(player);
            }
            require(seen.size()==6,"all six home messages exercised " + seen);
            for (var line : seen) require(!SignMessages.eligible(line,2),"no home message in general pool");
            System.out.println("NIGHTCHECK OK six private home signs, nearest respawn bed door, separate floors, open and stale doors");
        } finally {
            PlayerEvents.stopAll();
            player.setRespawnPosition(oldSpawn,false);
            old.forEach((pos,state) -> level.setBlock(pos,state,Block.UPDATE_NONE));
            packets.clear();
            ScanBudget.beginTick();
        }
    }

    static void run(CommandSourceStack op, BlockPos at) throws Exception {
        var player = op.getPlayerOrException();
        player.snapTo(at, 0, 0);
        try (var config = new TestSettings()) {
            config.only().set("limits.scanBlocksPerTick", 256).set("limits.scanBlocksPerServerTick", 512).apply();
            cursor(player.level());
            visibility(player, at.above(6));
            protectedBlocks(op, at);
            occupiedSites(op, at);
            pendingDecoration(player);
            controls(op, at, config);
        } finally {
            PlayerEvents.stop(player);
            ScanBudget.beginTick();
        }
        System.out.println("NIGHTCHECK OK budgets negative chunks, shared and per-viewer caps, stale targets, protected blocks and no-op failures");
    }

    /** Force both viewers and two distinct modules to contend for exactly one slice per tick. */
    static void fairness(ServerPlayer first, ServerPlayer second) {
        class Probe extends TerrainJob {
            int slices;
            Probe(ServerPlayer owner) {}
            @Override void advance() { if (run.scans.reserve(256) == 256) slices++; }
        }
        var one = new SessionKey<>(Probe::new);
        var two = new SessionKey<>(Probe::new);
        var jobs = new java.util.ArrayList<Probe>();
        try (var config = new TestSettings()) {
            config.only().set("limits.scanBlocksPerTick", 256).set("limits.scanBlocksPerServerTick", 256).apply();
            var subject = EventRuntime.of(first);
            var neighbor = EventRuntime.of(second);
            var receipts = new java.util.ArrayList<EventOutcome>();
            var unsubscribe = subject.observe(notice -> {
                receipts.add(notice);
                try {
                    neighbor.request(STEPS, MANUAL, EventRun::start);
                    throw new AssertionError("cross-viewer listener dispatch");
                } catch (IllegalStateException expected) {
                    require(!neighbor.owns(notice) && !neighbor.has(STEPS), "cross-viewer attribution");
                }
            });
            subject.request(SIGN, MANUAL, run -> true);
            require(receipts.size() == 2 && subject.owns(receipts.getFirst()), "cross-viewer subscription");
            unsubscribe.run();
            for (var player : List.of(first, second)) {
                var runtime = EventRuntime.of(player);
                for (var key : List.of(one, two)) {
                    var probe = key.of(player);
                    jobs.add(probe);
                    var run = runtime.request(key == one ? SIGN : HEAD, MANUAL, EventRun::queue);
                    probe.begin(run, new BlockSearch(player.level(), player.blockPosition(), 1, 1, state -> true));
                }
            }
            for (int i = 0; i < 8; i++) {
                PlayerEvents.tick();
                require(ScanBudget.total() == 256, "exact shared terrain budget");
            }
            require(jobs.stream().allMatch(job -> job.slices == 2), "fair shares across players and jobs");
        } finally {
            PlayerEvents.stop(first);
            PlayerEvents.stop(second);
            ScanBudget.beginTick();
        }
    }

    private static void cursor(ServerLevel level) {
        ScanBudget.beginTick();
        for (int i = 0; i < 3; i++) {
            var budget = new ScanBudget();
            for (int n = 0; n < 300; n++) budget.take();
            require(budget.used() == (i < 2 ? 256 : 0), "per-player and global scan quotas");
        }
        var origin = new BlockPos(-16, 144, -16);
        // Explicit fixture loads only. Pause inside a section including its final element.
        var expected = new HashSet<BlockPos>();
        for (var pos : BlockPos.betweenClosed(origin.offset(-1,-1,-1), origin.offset(1,1,1))) {
            level.setBlock(pos, Blocks.DIAMOND_BLOCK.defaultBlockState(), Block.UPDATE_NONE);
            expected.add(pos.immutable());
        }
        var seen = new HashSet<BlockPos>();
        var cursor = new BlockSearch(level, origin, 6, 6, s -> s.is(Blocks.DIAMOND_BLOCK));
        var budget = new ScanBudget();
        int slices = 0;
        boolean done;
        do {
            ScanBudget.beginTick();
            done = cursor.advance(budget, (pos, state) -> {
                require(seen.add(pos.immutable()), "cursor duplicate " + pos);
                return seen.size() % 3 != 0;
            });
            require(budget.used() <= 256 && ++slices < 64, "cursor failed to progress");
        } while (!done);
        require(seen.equals(expected) && slices > 9, "negative chunk and section clipping " + seen.size());
        for (var pos : expected) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
        var missing = new BlockPos(4_800_000, 80, -4_800_000);
        var chunks = level.getChunkSource();
        int cx = missing.getX() >> 4, cz = missing.getZ() >> 4;
        require(chunks.getChunkNow(cx, cz) == null, "unloaded fixture");
        require(!CommonClass.loadedArea(level, missing.getX(), missing.getZ(), missing.getX()-16, missing.getZ()-16)
                && chunks.getChunkNow(cx, cz) == null, "visibility rejected without loading distant chunks");
        ScanBudget.beginTick();
        var remote = new BlockSearch(level, missing, 32, 32, s -> true);
        require(remote.advance(budget, (pos, state) -> { throw new AssertionError("loaded remote terrain"); })
                && chunks.getChunkNow(cx, cz) == null, "no synchronous chunk loads");
    }

    private static void visibility(ServerPlayer player, BlockPos center) {
        var world = player.level();
        var expected = new HashSet<BlockPos>();
        var seen = new HashSet<BlockPos>();
        var before = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        try (var config = new TestSettings()) {
            config.set("limits.scanRaysPerTick", 6).set("limits.scanRaysPerServerTick", 9).apply();
            for (var pos : BlockPos.betweenClosed(center.offset(-2, 0, -2), center.offset(2, 0, 2))) {
                before.put(pos.immutable(), world.getBlockState(pos));
                world.setBlock(pos, Blocks.DIAMOND_BLOCK.defaultBlockState(), Block.UPDATE_NONE);
                expected.add(pos.immutable());
            }
            var cursor = new BlockSearch(world, center, 2, 0, s -> s.is(Blocks.DIAMOND_BLOCK));
            var one = new ScanBudget();
            var two = new ScanBudget();
            BlockSearch.Visitor probe = (pos, state) -> {
                one.visible(player, pos);
                require(seen.add(pos.immutable()), "repeated visibility candidate");
                return true;
            };
            ScanBudget.beginTick();
            require(!cursor.advance(one, 1, probe) && seen.size() == 6 && one.rays() == 6 && !one.canTrace(1),
                    "pause before the seventh match");
            for (int i = 0; i < 3; i++) two.visible(player, center);
            require(two.rays() == 3 && !two.canTrace(1) && ScanBudget.totalRays() == 9, "server-wide ray limit");
            // The seventh block is still unread by the visitor and must be checked afresh.
            var changed = center.offset(-1, 0, -1);
            require(!seen.contains(changed), "visibility fixture order");
            expected.remove(changed);
            world.setBlock(changed, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            boolean done = false;
            for (int tick = 0; tick < 6 && !done; tick++) {
                ScanBudget.beginTick();
                require(one.canTrace(6) && two.rays() == 0, "new visibility slice");
                done = cursor.advance(one, 1, probe);
                require(one.rays() <= 6, "visibility slice cap");
            }
            require(done && seen.equals(expected), "resume without skipping or reusing a stale block");
            ScanBudget.beginTick();
            var fuel = new BlockSearch(world, center, 0, 0, s -> s.is(Blocks.DIAMOND_BLOCK));
            one.visible(player, center);
            require(!fuel.advance(one, 6, (p, s) -> { throw new AssertionError("partial fuel check"); }),
                    "reserve a complete candidate");
            ScanBudget.beginTick();
            require(fuel.advance(one, 6, (p, s) -> { one.visible(player, p); return true; })
                    && one.rays() == 1, "charge only actual rays");
        } finally {
            before.forEach((pos, state) -> world.setBlock(pos, state, Block.UPDATE_NONE));
            ScanBudget.beginTick();
        }
        System.out.println("NIGHTCHECK OK visibility budget, pause before match, stale recheck and exact resume");
    }

    private static void protectedBlocks(CommandSourceStack op, BlockPos at) throws Exception {
        var player = op.getPlayerOrException();
        var level = player.level();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var fixture = java.util.Map.of(
                at.east(3), Blocks.TORCH.defaultBlockState(),
                at.west(3), Blocks.OAK_PLANKS.defaultBlockState(),
                at.west(3).south(), Blocks.WALL_TORCH.defaultBlockState().setValue(
                        net.minecraft.world.level.block.WallTorchBlock.FACING, net.minecraft.core.Direction.SOUTH),
                at.south(3), Blocks.OAK_LEAVES.defaultBlockState(),
                at.south(4), Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true));
        var before = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        try (var config = new TestSettings()) {
            fixture.forEach((pos, state) -> {
                before.put(pos, level.getBlockState(pos));
                level.setBlock(pos, state, Block.UPDATE_NONE);
            });
            var retired = List.of(BREAK_TORCHES, REPLACE_TORCHES, LEAVES, FIRE);
            config.only("break_torches", "replace_torches", "leaves", "fire");
            for (var id : retired) {
                String key = "events." + id.key;
                config.set(key + ".enabled", true).set(key + ".manual", true).set(key + ".oneIn", 1)
                        .set(key + ".selfCommand", true).set(key + ".operatorCommand", true);
            }
            config.apply();
            var runtime = EventRuntime.of(player);
            var notices = new java.util.ArrayList<EventOutcome>();
            runtime.observe(notices::add);
            NaturalEvents.tick(player);
            NaturalEvents.wake(player);
            require(notices.isEmpty(), "retired effects excluded before automatic rolls");
            for (var id : retired) for (var cause : EventCause.values()) {
                var run = runtime.request(id, cause);
                require(run.phase() == REJECTED && EventPolicy.RETIRED.equals(run.message()) && !runtime.has(id),
                        "hard protection " + id + " " + cause);
            }
            for (var cmd : List.of("horror torches", "horror redstone", "horror leaves", "horror fire",
                    "breakTorches @s 0 8", "replaceTorches @s 0 8", "removeLeaves @s 8 0", "startRandomFire @s 8"))
                require(dispatcher.execute(cmd, op) == 0, "unsafe command " + cmd);
            Settings.install(ConfigFile.parse("""
                    {"grace_period":-1,"break_torches_enable":true,"replace_torches_enable":true,
                     "removing_leaves_enable":true,"burn_down_house_enable":true}
                    """).settings());
            for (var id : retired) require(!runtime.request(id, NATURAL).accepted(), "legacy veto " + id);
            for (int tick = 0; tick < 25; tick++) PlayerEvents.tick();
            require(notices.stream().allMatch(n -> n.phase() == REJECTED) && runtime.escalation.available(),
                    "no queued edits or grace");
            fixture.forEach((pos, state) -> require(level.getBlockState(pos) == state, "preserve " + pos));
            for (var pos : BlockPos.betweenClosed(at.offset(-8,-1,-8), at.offset(8,4,8)))
                require(!level.getBlockState(pos).is(Blocks.FIRE), "no fire");
            System.out.println("NIGHTCHECK OK standing and wall torches, leaves and fire protected");
        } finally {
            PlayerEvents.stop(player);
            before.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_NONE));
        }
    }

    private static void occupiedSites(CommandSourceStack op, BlockPos at) throws Exception {
        var player = op.getPlayerOrException();
        var level = player.level();
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var center = at.relative(player.getDirection(), 4);
        var before = new java.util.HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        try (var config = new TestSettings()) {
            config.only().apply();
            for (var pos : BlockPos.betweenClosed(center.offset(-3,0,-3), center.offset(3,0,3))) {
                before.putIfAbsent(pos.immutable(), level.getBlockState(pos));
                level.setBlock(pos, Blocks.TORCH.defaultBlockState(), Block.UPDATE_NONE);
            }
            for (var cmd : List.of("horror sign", "horror head Alex", "horror myhead"))
                require(dispatcher.execute(cmd, op) == 0, "no available floor for " + cmd);
            for (var pos : before.keySet()) require(level.getBlockState(pos).is(Blocks.TORCH), "torch intact " + pos);
            System.out.println("NIGHTCHECK OK blocked decoration sites preserve existing blocks");
        } finally {
            before.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_NONE));
            PlayerEvents.stop(player);
        }
    }

    private static void pendingDecoration(ServerPlayer player) {
        try (var config = new TestSettings()) {
            config.only().set("limits.scanBlocksPerTick", 256).set("limits.scanTimeoutTicks", 1).apply();
            var runtime = EventRuntime.of(player);
            var search = runtime.request(EventCatalog.ranged(SIGN, 0, 16, null), OPERATOR);
            require(search.queued(), "delayed sign scan");
            PlayerEvents.tick();
            PlayerEvents.tick();
            require(search.phase() == EXPIRED && !search.started(), "scan deadline before placement");
            var cancelled = runtime.request(EventCatalog.ranged(HEAD, 0, 16, "Alex"), OPERATOR);
            require(cancelled.queued(), "delayed head scan");
            PlayerEvents.stop(player);
            PlayerEvents.tick();
            require(cancelled.phase() == CANCELLED && !cancelled.started(), "logout discards pending decoration");
        } finally {
            PlayerEvents.stop(player);
        }
    }

    private static void controls(CommandSourceStack op, BlockPos at, TestSettings config) throws Exception {
        var dispatcher = op.getServer().getCommands().getDispatcher();
        var player = op.getPlayerOrException();
        config.set("events.sign.tuning.texts", List.of()).set("events.head.tuning.names", List.of())
                .set("limits.maxRadius", 10).apply();
        for (String command : List.of("horror sign", "placeSign @s 5 1", "horror head", "placeHead @s Alex 1 2",
                "breakTorches @s 10 1", "replaceTorches @s 1 11", "removeLeaves @s 11 0", "startRandomFire @s 999999",
                "playScarySound @s 2147483647")) {
            require(dispatcher.execute(command, op) == 0, "unsafe or empty request " + command);
        }
        PlayerEvents.tick();
        for (var pos : BlockPos.betweenClosed(at.offset(-6, 0, -6), at.offset(6, 1, 6)))
            require(player.level().isEmptyBlock(pos), "unexpected block at " + pos);
    }
}
