package smoke;

import com.mars.serversidehorror.SavedDataHorror;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.world.entity.EntityTypes;
import org.geysermc.geyser.api.GeyserApi.Session;
import com.mars.serversidehorror.Jumpscares;
import com.mars.serversidehorror.Footsteps;
import com.mars.serversidehorror.PlayerEvents;
import com.mars.serversidehorror.WatcherCheck;
import com.mars.serversidehorror.TestSettings;
import static com.mars.serversidehorror.TestEvents.*;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import java.util.UUID;
import static com.mars.serversidehorror.CommonClass.*;

public final class Check {
    private static void verify(boolean passed, String detail) {
        if (!passed) throw new AssertionError(detail);
        System.out.println("NIGHTCHECK OK "+detail);
    }
    private static void run(CommandSourceStack source,String command) throws Exception {
        verify(source.getServer().getCommands().getDispatcher().execute("horror "+command,source)==1,command);
    }

    private static void checkFlashes(CommandSourceStack op, ServerPlayer player,
                                     java.util.List<ClientboundAddEntityPacket> displays,
                                     java.util.List<ClientboundRemoveEntitiesPacket> removals,
                                     java.util.List<ClientboundLevelParticlesPacket> dust,
                                     java.util.List<ClientboundSoundPacket> sounds) throws Exception {
        var dispatcher=op.getServer().getCommands().getDispatcher();
        var commands=dispatcher.getRoot().getChild("horror").getChild("jumpscare");
        verify(Jumpscares.count()==4 && commands.getChildren().size()==6 && commands.getChild("peripheral")==null
                && commands.getChild("distant").getChildren().size()==4, "four designs, pool and distant only");
        PlayerEvents.stop(player);
        displays.clear();
        dust.clear();
        sounds.clear();
        for (int id : new int[]{2,3,5,6,7,8}) {
            verify(commands.getChild(Integer.toString(id))==null && !show(player,id)
                    && dispatcher.execute("horror jumpscare pool 1 "+id,op)==0
                    && displays.isEmpty() && sounds.isEmpty(), "removed design unavailable "+id);
        }
        try {
            for (boolean bedrock : new boolean[]{false,true}) {
                Session.bedrock=bedrock ? player.getUUID() : null;
                for (int id : new int[]{1,4,12,17}) {
                    displays.clear();
                    removals.clear();
                    dust.clear();
                    player.setYRot(0);
                    player.setXRot(0);
                    run(op,"jumpscare distant "+id);
                    var eye=player.getEyePosition();
                    var ids=new java.util.HashSet<Integer>();
                    if (bedrock) {
                        verify(displays.isEmpty() && dust.size()>=100 && dust.size()<=512
                                && dust.stream().allMatch(d -> d.count()==1 && d.z()>eye.z
                                && eye.distanceToSqr(d.x(),d.y(),d.z())>=143.99
                                && eye.distanceToSqr(d.x(),d.y(),d.z())<=1600)
                                && dust.stream().map(d -> ((DustParticleOptions)d.particle()).getColor()).distinct().count()>=2,
                                "Geyser distant dust "+id+" points "+dust.size());
                    } else {
                        verify(dust.isEmpty() && !displays.isEmpty()
                                && displays.size()*2<=net.minecraft.network.protocol.BundlerInfo.BUNDLE_SIZE_LIMIT
                                && displays.stream().allMatch(d -> ids.add(d.getId()) && player.level().getEntity(d.getId())==null
                                && d.getZ()>eye.z && eye.distanceToSqr(d.getX(),d.getY(),d.getZ())>=143.99
                                && eye.distanceToSqr(d.getX(),d.getY(),d.getZ())<=1600),
                                "private distant display "+id+" pieces "+displays.size());
                    }
                    int count=dust.size();
                    player.setYRot(95);
                    for (int tick=1;tick<=3;tick++) PlayerEvents.tick();
                    verify(removals.isEmpty() && displays.size()==ids.size() && dust.size()==count,"fixed until deadline");
                    PlayerEvents.tick();
                    verify(bedrock ? removals.isEmpty() && dust.size()==count :
                            removals.size()==1 && removals.getFirst().entityIds().size()==ids.size()
                            && ids.containsAll(removals.getFirst().entityIds()),"exact cleanup without repeated dust");
                }
            }
            verify(sounds.isEmpty(),"no default cue");
            dust.clear();
            player.setYRot(0);
            player.setXRot(90);
            displays.clear();
            var saved=player.level().getServer().overworld().getDataStorage().computeIfAbsent(SavedDataHorror.TYPE);
            var before=saved.cycle(player.getUUID());
            verify(dispatcher.execute("horror jumpscare",op)==0 && displays.isEmpty() && dust.isEmpty()
                    && saved.cycle(player.getUUID()).equals(before),"blocked flash preserves rotation");
            PlayerEvents.tick();
            player.setXRot(0);
            Session.unavailable=true;
            removals.clear();
            run(op,"jumpscare 4");
            verify(displays.size()>192,"Java fallback if the Geyser API throws");
            var first=displays.getFirst().getId();
            displays.clear();
            PlayerEvents.tick(); // Spend a separate scan budget while the first mask is still live.
            verify(removals.isEmpty(), "first mask still live before replacement");
            Session.unavailable=false;
            run(op,"jumpscare 4");
            verify(removals.size()==1 && removals.getFirst().entityIds().contains(first)
                    && displays.isEmpty() && !dust.isEmpty(),"replacement clears old IDs and Geyser detection recovers");
            int dots=dust.size();
            run(op,"stop");
            PlayerEvents.tick();
            verify(removals.size()==1 && dust.size()==dots, "stop cannot repeat a Bedrock burst");
            Session.bedrock=null;
            run(op,"jumpscare 4");
            run(op,"stop");
            verify(removals.size()==2 && removals.getLast().entityIds().contains(displays.getFirst().getId()),
                    "stop removes the replacement immediately");
        } finally {
            Session.bedrock=null;
            Session.unavailable=false;
            PlayerEvents.stop(player);
            player.setYRot(0);
            player.setXRot(0);
        }
    }

    private static void checkFootsteps(CommandSourceStack op, ServerPlayer p, BlockPos at,
                                       java.util.List<ClientboundSoundPacket> sounds) throws Exception {
        var level = p.level();
        var server = level.getServer();
        var profile = new GameProfile(UUID.randomUUID(), "OtherListener");
        var other = new ServerPlayer(server,level,profile,ClientInformation.createDefault());
        var received = new java.util.ArrayList<Packet<?>>();
        new ServerGamePacketListenerImpl(server,new Connection(PacketFlow.SERVERBOUND),other,
                CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) { received.add(packet); }
            @Override public void send(Packet<?> packet,io.netty.channel.ChannelFutureListener listener) {
                if (packet instanceof ClientboundSystemChatPacket) received.add(packet);
                else super.send(packet,listener);
            }
        };
        other.snapTo(at,0,0);
        server.getPlayerList().getPlayers().add(other);
        var raised = at.north(7);
        var low = at.north(6).below(3);
        level.setBlockAndUpdate(raised,Blocks.OAK_PLANKS.defaultBlockState());
        level.setBlockAndUpdate(low.above(),Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(low.above(2),Blocks.AIR.defaultBlockState());
        try {
            com.mars.serversidehorror.EventCheck.investigate(op, other, at, received, sounds);
            com.mars.serversidehorror.MiningCheck.commands(op, other, at, received, sounds);
            com.mars.serversidehorror.ModuleCheck.access(op, other, received, sounds);
            TestSettings.operator(other, true);
            received.clear();
            sounds.clear();
            run(op,"steps");
            run(op.withEntity(other),"steps");
            PlayerEvents.tick();
            var wood = Blocks.OAK_PLANKS.defaultBlockState().getSoundType();
            verify(sounds.size()==1 && received.stream().filter(ClientboundSoundPacket.class::isInstance).count()==1
                    && sounds.stream().allMatch(pkt ->
                    pkt.getY()==raised.getY()+1 && pkt.getVolume()==1.35f*wood.getVolume()
                    && pkt.getSound().value().equals(wood.getStepSound())),
                    "two simultaneous walks on the same raised floor");
            verify(!fakeSteps(p), "automatic trigger cannot interrupt an active sequence");
            for (int i=1;i<=8;i++) PlayerEvents.tick();
            verify(sounds.size()==2 && sounds.getLast().getY()==low.getY()+1,
                    "walk searches down for a lower floor after eight ticks");
            run(op,"stop");
            verify(!Footsteps.busy(p) && Footsteps.busy(other), "personal stop leaves second walk running");
            PlayerEvents.stop(other);
            level.setBlockAndUpdate(raised,Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(low.above(),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(low.above(2),Blocks.STONE.defaultBlockState());
            var dispatcher = server.getCommands().getDispatcher();
            try (var walkConfig = new TestSettings()) {
                walkConfig.only("steps").apply();
                for (boolean manual : new boolean[]{true,false}) {
                    if (manual) run(op,"steps");
                    else verify(fakeSteps(p), "random walk starts");
                    int steps=0;
                    for (int tick=0;tick<300;tick++) {
                        sounds.clear();
                        PlayerEvents.tick();
                        if (sounds.isEmpty()) continue;
                        var pkt=sounds.getFirst();
                        if (sounds.size()!=1 || pkt.getSource()!=SoundSource.BLOCKS
                                || pkt.getVolume()!=1.35f || tick!=8*steps++)
                            throw new AssertionError("walk sound or timing");
                    }
                    verify((manual ? steps==7 : steps>=4 && steps<=9) && !Footsteps.busy(p),
                            (manual?"manual":"random")+" walk ends without a delayed sprint");
                    if (manual) run(op,"sprint");
                    else verify(dispatcher.execute("horror target @s sprint",op)==1, "targeted sprint starts");
                    verify(dispatcher.execute("horror steps",op)==0 && dispatcher.execute("horror mimic",op)==0,
                            "active sprint blocks walk and mimic");
                    int strides=0;
                    for (int tick=0;tick<24;tick++) {
                        sounds.clear();
                        PlayerEvents.tick();
                        if (sounds.isEmpty()) continue;
                        var pkt=sounds.getFirst();
                        if (sounds.size()!=1 || pkt.getSource()!=SoundSource.BLOCKS || pkt.getVolume()!=1.50f
                                || pkt.getPitch()<.94f || pkt.getPitch()>1.06f
                                || tick!=new int[]{0,4,7,11,14,18}[strides])
                            throw new AssertionError("sprint sound or timing");
                        double dx=pkt.getX()-p.getX(), dz=pkt.getZ()-p.getZ();
                        if (strides==0 ? dx!=0 || dz!=-8 : dx!=8-strides || dz!=0)
                            throw new AssertionError("sprint did not follow turn and movement "+dx+" "+dz);
                        if (strides++==0) p.snapTo(at.east(2),90,0);
                    }
                    verify(strides==6 && !Footsteps.busy(p), "six sprint steps with no walk");
                    p.snapTo(at,0,0);
                }
            }
            run(op,"sprint");
            PlayerEvents.tick();
            run(op,"stop");
            sounds.clear();
            for (int i=0;i<25;i++) PlayerEvents.tick();
            verify(sounds.isEmpty(), "stop cancels active sprint");
            verify(received.stream().filter(ClientboundSoundPacket.class::isInstance).count()==2,
                    "no walking or sprint sounds leaked to a nearby player");
            com.mars.serversidehorror.BedSignCheck.run(op,p,other,at);
            checkPersonalEvents(op,p,other,at,received,sounds);
        } finally {
            server.getPlayerList().getPlayers().remove(other);
            TestSettings.operator(other, false);
            PlayerEvents.stopAll();
        }
    }

    private static void checkTabVisitors(CommandSourceStack op, ServerPlayer first, ServerPlayer viewer,
                                         java.util.List<Packet<?>> packets) throws Exception {
        var second=op.withEntity(viewer);
        var dispatcher=op.getServer().getCommands().getDispatcher();
        packets.clear();
        run(op,"join .EchoVale 10");
        verify(packets.isEmpty(),"fake join is private");
        run(second,"join .EchoVale 2");
        var info=packets.stream().filter(ClientboundPlayerInfoUpdatePacket.class::isInstance)
                .map(ClientboundPlayerInfoUpdatePacket.class::cast).findFirst().orElseThrow();
        var entry=info.entries().getFirst();
        verify(info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED)
                && info.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)
                && entry.listed() && entry.profile().name().equals(".EchoVale")
                && !entry.profileId().equals(visitors(first).iterator().next().getUUID())
                && packets.stream().noneMatch(ClientboundAddEntityPacket.class::isInstance),
                "listed TAB profile with independent UUID, no world entity");
        verify(dispatcher.execute("horror join .echovale 2",second)==0 &&
                dispatcher.execute("horror join "+first.getScoreboardName(),second)==0 &&
                visitors(viewer).size()==1,"duplicate and real names rejected");
        packets.clear();
        for(int i=0;i<39;i++) PlayerEvents.tick();
        verify(visitors(viewer).size()==1,"TAB visitor lasts through tick 39");
        PlayerEvents.tick();
        verify(visitors(viewer).isEmpty() && visitors(first).size()==1 &&
                packets.stream().filter(ClientboundPlayerInfoRemovePacket.class::isInstance)
                        .map(ClientboundPlayerInfoRemovePacket.class::cast)
                        .anyMatch(pkt->pkt.profileIds().equals(java.util.List.of(entry.profileId()))) &&
                packets.stream().noneMatch(ClientboundDisguisedChatPacket.class::isInstance),
                "timed TAB leave at tick 40, no replay or cross-viewer removal");
        run(second,"join Birch");
        run(second,"join .EchoVale");
        run(second,"leave birch");
        verify(visitors(viewer).size()==1 &&
                dispatcher.execute("horror leave Birch",second)==0,"named leave only removes one visitor");
        packets.clear();
        realJoin(".echovale");
        verify(visitors(viewer).isEmpty() && visitors(first).isEmpty()
                && packets.size()==1 && packets.getFirst() instanceof ClientboundPlayerInfoRemovePacket,
                "real join silently clears matching fake entries for every viewer");
        run(second,"join");
        verify(visitors(viewer).size()==1,"automatic name for manual TAB visitor");
        run(second,"stop");
        run(op,"stop");
        com.mars.serversidehorror.ModuleCheck.visitorMessages(viewer, packets);
        com.mars.serversidehorror.ChatCheck.run(second, first, packets);
        packets.clear();
    }

    private static void checkPersonalEvents(CommandSourceStack op, ServerPlayer p, ServerPlayer other,
            BlockPos at, java.util.List<Packet<?>> received, java.util.List<ClientboundSoundPacket> sounds) throws Exception {
        var level = p.level();
        com.mars.serversidehorror.KnockingCheck.run(op,p,other,at,received,sounds);
        com.mars.serversidehorror.SplashCheck.run(op,p,other,at,received,sounds);
        com.mars.serversidehorror.GraceQueueCheck.run(op,p,other,at,received,sounds);
        checkTabVisitors(op,p,other,received);
        var second = op.withEntity(other);
        WatcherCheck.trunks(p,at,true);
        com.mars.serversidehorror.ChainCheck.run(op, other, at, received);
        received.clear();
        sounds.clear();
        run(op,"watcher");
        run(op,"visitor");
        run(op,"jumpscare 1");
        run(op,"mining");
        PlayerEvents.tick();
        verify(sounds.size()==1 && sounds.getLast().getVolume()==1f
                && sounds.getLast().getSound().value().equals(Blocks.STONE.defaultBlockState().getSoundType().getHitSound())
                && received.isEmpty(), "watcher, visitor, jumpscare and mining are private");
        run(second,"mining");
        run(second,"watcher");
        run(second,"visitor");
        verify(received.stream().filter(ClientboundAddEntityPacket.class::isInstance).count()==1
                && received.stream().filter(ClientboundPlayerInfoUpdatePacket.class::isInstance).count()==2
                && watchers(other)==1,"second player sees private watcher and visitor immediately");
        var a = at.east(2);
        var b = at.west(2);
        level.setBlockAndUpdate(a,Blocks.TORCH.defaultBlockState());
        level.setBlockAndUpdate(b,Blocks.TORCH.defaultBlockState());
        var edits = level.getServer().getCommands().getDispatcher();
        var horror = edits.getRoot().getChild("horror");
        verify(horror.getChild("redstone") == null && horror.getChild("torches") == null,
                "no torch edit commands");
        PlayerEvents.tick();
        verify(mining(p) && mining(other), "identical mining positions have independent cooldowns");
        // Commands swing immediately. Stop before the second player's tick-two break.
        verify(received.stream().filter(ClientboundSoundPacket.class::isInstance)
                .map(ClientboundSoundPacket.class::cast).noneMatch(pkt -> pkt.getSound().value()==SoundEvents.STONE_BREAK),
                "second viewer still mid-swing before stop");
        verify(level.getBlockState(a).is(Blocks.TORCH) && level.getBlockState(b).is(Blocks.TORCH),
                "both players keep their torches");
        level.setBlockAndUpdate(a,Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(b,Blocks.AIR.defaultBlockState());
        try (var config = new TestSettings()) {
            config.only("lightning", "jumpscare").apply();
            queue(p);
            queue(other);
            run(op,"stop");
            verify(pending(other) && watchers(other)==1 && visitors(other).size()==1
                    && mining(other) && received.stream().noneMatch(ClientboundPlayerInfoRemovePacket.class::isInstance),
                    "stopping one player preserves the other's pending scares, watchers and visitors");
            // Discard the first swing already heard by each player.
            sounds.clear();
            received.clear();
            for (int i=0;i<80;i++) PlayerEvents.tick();
            var added = received.stream().filter(ClientboundAddEntityPacket.class::isInstance)
                    .map(ClientboundAddEntityPacket.class::cast).toList();
            verify(added.size()==1 && added.getFirst().getType()==net.minecraft.world.entity.EntityTypes.LIGHTNING_BOLT
                    && received.stream().anyMatch(net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.PosRot.class::isInstance),
                    "the remaining bolt fires and only the second player's existing watcher moves: " + added);
            verify(sounds.isEmpty() && !mining(other) &&
                    received.stream().filter(ClientboundSoundPacket.class::isInstance)
                            .map(ClientboundSoundPacket.class::cast).filter(pkt->pkt.getSound().value()==SoundEvents.STONE_BREAK).count()==12,
                    "stopping mid-swing cancels only the owner's pending hits and breaks");
            verify(received.stream().filter(ClientboundDisguisedChatPacket.class::isInstance).count()==1,
                    "only the remaining visitor sends a delayed message");
            run(second,"stop");
        }
        com.mars.serversidehorror.AppearanceCheck.run(other,p,received);
        var commands=op.getServer().getCommands().getDispatcher();
        verify(commands.execute("horror starer HeRoBrInE",op)==0
                && commands.execute("horror starer MarsThePlanet_",op)==0
                && watchers(p)==0,"commands reject excluded watcher looks with cover available");
        // Both viewers start in the same place. Only the watcher owner's gaze should count.
        received.clear();
        var watcher=WatcherCheck.standing(other,received,40);
        WatcherCheck.trunks(p,at,false);
        verify(watcher.y==other.getY(),"level watcher for horizontal gaze boundary");
        float yaw=(float)Math.toDegrees(Math.atan2(p.getX()-watcher.x,watcher.z-p.getZ()));
        p.setYRot(yaw);
        other.setYRot(yaw+180);
        for (int i=0;i<18;i++) PlayerEvents.tick();
        verify(watchers(other)==1, "another player's gaze cannot dismiss your watcher");
        other.setYRot(yaw);
        for (int i=0;i<5;i++) PlayerEvents.tick();
        other.setYRot(yaw+15.1f);
        for (int i=0;i<16;i++) PlayerEvents.tick();
        verify(watchers(other)==1, "brief gaze and 15.1 degrees keep the watcher");
        other.setYRot(yaw-14.9f);
        for (int i=0;i<6;i++) PlayerEvents.tick();
        for (int i=0;i<9;i++) PlayerEvents.tick();
        verify(watchers(other)==1 &&
                received.stream().noneMatch(net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.PosRot.class::isInstance),
                "watcher waits ten ticks after six-tick focus");
        PlayerEvents.tick();
        verify(watchers(other)==1 &&
                received.stream().anyMatch(net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.PosRot.class::isInstance),
                "watcher runs at 14.9 degrees instead of vanishing");
        for(int i=0;i<30;i++) PlayerEvents.tick();
        verify(watchers(other)==1, "open field keeps a visible watcher");
        other.setYRot(yaw+180);
        for(int i=0;i<12;i++) PlayerEvents.tick();
        verify(watchers(other)==0, "open field retreat ends when the viewer turns away");
        p.snapTo(at,0,0);
        other.snapTo(at,0,0);
        sounds.clear();
        WatcherCheck.run(other,at,received);
        verify(sounds.isEmpty(),"nearby player hears no watcher doors");
        com.mars.serversidehorror.HauntingCheck.run(op,other,p,at,received,sounds);
        checkWatcherRequests(op,p,other,at,received);
        try (var config = new TestSettings()) {
            config.only("visitor").set("events.visitor.oneIn",1).apply();
            roll(p);
            verify(visitors(p).size()==1 && visitors(other).isEmpty(),
                    "automatic visitor roll belongs only to the triggering player");
            roll(other);
            verify(visitors(p).size()==1 && visitors(other).size()==1,
                    "both players receive independent automatic events");
        } finally {
            PlayerEvents.stopAll();
        }
    }

    private static java.util.List<String> watcherMessages(java.util.List<Packet<?>> packets) {
        return packets.stream().filter(ClientboundSystemChatPacket.class::isInstance)
                .map(ClientboundSystemChatPacket.class::cast).filter(msg -> !msg.overlay())
                .map(msg -> msg.content().getString()).toList();
    }

    private static void checkWatcherRequests(CommandSourceStack op,ServerPlayer p,ServerPlayer other,
                                             BlockPos at,java.util.List<Packet<?>> received) throws Exception {
        var dispatcher=op.getServer().getCommands().getDispatcher();
        var second=op.withEntity(other);
        var level=p.level();
        var pillar=at.south(47);
        var near=at.east(16);
        var left=at.offset(-2,0,24);
        var right=at.offset(2,0,24);
        var old=new java.util.HashMap<BlockPos,net.minecraft.world.level.block.state.BlockState>();
        for(var pos:java.util.List.of(pillar,pillar.above(),near,near.above(),left,left.above(),right,right.above())) old.put(pos,level.getBlockState(pos));
        try (var config = new TestSettings()) {
            PlayerEvents.stopAll();
            config.set("events.watcher.natural",false).apply();
            p.snapTo(at,55,0);
            other.snapTo(at,0,0);
            received.clear();
            run(op,"watcher");
            verify(received.isEmpty(),"no other player's watcher failure in chat");
            run(second,"watcher");
            var first=watcherMessages(received);
            verify(first.size()==1 && first.getFirst().contains("непрозрачного укрытия") && first.getFirst().contains("5 сек.")
                    && watchers(other)==0,"open field explains missing cover without spawning");
            for(int i=0;i<50;i++) PlayerEvents.tick();
            verify(dispatcher.execute("horror watcher",second)==0 && watcherMessages(received).getLast().contains("уже в очереди"),
                    "duplicate request keeps original timer");
            run(op,"stop");
            received.clear();
            for(var block:java.util.List.of(near,near.above())) level.setBlock(block,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<49;i++) PlayerEvents.tick();
            verify(received.isEmpty(),"no watcher check before tick 100");
            PlayerEvents.tick();
            verify(watcherMessages(received).size()==1 && watcherMessages(received).getFirst().contains("20 блоков"),
                    "tick 100 reports cover inside 20-block spawn minimum");
            received.clear();
            for(int i=0;i<300;i++) PlayerEvents.tick();
            verify(watcherMessages(received).size()==3 && watcherMessages(received).stream().allMatch(s->s.contains("20 блоков"))
                    && watchers(p)==0 && watchers(other)==0,
                    "unchanged cover rejected consistently across retries, independent stop");
            received.clear();
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            for(var block:java.util.List.of(pillar,pillar.above())) level.setBlock(block,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<99;i++) PlayerEvents.tick();
            verify(received.isEmpty(),"wait until next five-second check after adding cover");
            PlayerEvents.tick();
            var added=received.stream().filter(ClientboundAddEntityPacket.class::isInstance).findFirst().orElseThrow();
            verify(watcherMessages(received).size()==1 && watcherMessages(received).getFirst().startsWith("Наблюдатель появился. Режим: ")
                    && received.indexOf(added)<received.indexOf(received.stream().filter(ClientboundSystemChatPacket.class::isInstance).findFirst().orElseThrow())
                    && watchers(other)==1,"natural range beyond 40, success reported after spawn at tick 500");
            for(int i=0;i<201;i++) PlayerEvents.tick();
            verify(watcherMessages(received).size()==1 && received.stream().filter(ClientboundAddEntityPacket.class::isInstance).count()==1,
                    "no retry or duplicate notification after success");
            PlayerEvents.stop(other);
            received.clear();
            run(second,"watcher");
            verify(watcherMessages(received).size()==1 && watcherMessages(received).getFirst().startsWith("Наблюдатель появился. Режим: ") && watchers(other)==1,
                    "immediate command success with cover");
            PlayerEvents.stop(other);
            received.clear();
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            verify(dispatcher.execute("horror target @s watcher",second)==1 && watcherMessages(received).size()==1,
                    "issuer receives targeted watcher feedback");
            run(second,"stop all");
            received.clear();
            for(int i=0;i<105;i++) PlayerEvents.tick();
            verify(received.isEmpty(),"stop all clears queued operator requests");

            for(var block:java.util.List.of(left,left.above())) level.setBlock(block,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            run(second,"watcher pass");
            verify(watcherMessages(received).getLast().contains("два укрытия") && watchers(other)==0,
                    "forced pass must never step out from a single pillar");
            run(second,"watcher cancel");
            received.clear();
            for(int i=0;i<105;i++) PlayerEvents.tick();
            verify(received.isEmpty(),"cancel only the pending request");
            run(second,"watcher pass");
            verify(dispatcher.execute("horror watcher peek",second)==0,"duplicate cannot replace forced pass");
            received.clear();
            for(var block:java.util.List.of(right,right.above())) level.setBlock(block,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<99;i++) PlayerEvents.tick();
            verify(received.isEmpty(),"strict pass waits until the retry");
            PlayerEvents.tick();
            verify(watcherMessages(received).equals(java.util.List.of("Наблюдатель появился. Режим: проход (pass)."))
                    && received.stream().filter(ClientboundAddEntityPacket.class::isInstance).count()==1
                    && watchers(p)==0,"forced crossing survives retry and stays private");
            for(int i=0;i<80;i++) PlayerEvents.tick();
            verify(watchers(other)==0,"pass reaches the second hiding place");
            for(String command:java.util.List.of("horror watcher step","horror watcher peek","horror copy pass",
                    "horror starer Alex peek","horror target @s watcher step")) {
                PlayerEvents.stop(other);
                received.clear();
                String mode=command.substring(command.lastIndexOf(' ')+1);
                int result=dispatcher.execute(command,second);
                var feedback=watcherMessages(received);
                verify(result==1 && watchers(other)==1 && feedback.size()==1
                        && feedback.getFirst().contains("Наблюдатель появился. Режим: ") && feedback.getFirst().endsWith("("+mode+")."),
                        "exact reveal for "+command+" "+feedback);
            }
            PlayerEvents.stop(other);
            run(second,"watcher random");
            verify(watchers(other)==1,"explicit random reveal");
            System.out.println("NIGHTCHECK OK forced watcher modes, cancellation, strict pass retry and private placement");
        } finally {
            PlayerEvents.stopAll();
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            other.snapTo(at,0,0);
            p.snapTo(at,0,0);
            received.clear();
        }
    }

    private static void checkCycles() {
        var data = SavedDataHorror.CODEC.parse(JsonOps.INSTANCE,
                com.google.gson.JsonParser.parseString("{\"long_night\":true}")).getOrThrow();
        UUID first=UUID.randomUUID(), second=UUID.randomUUID();
        verify(data.getLongNight() && data.cycle(first).seen().isEmpty(), "pre-cycle world loads");
        var a=new Jumpscares.Rotation();
        var b=new Jumpscares.Rotation();
        for (int id:new int[]{4,4,2,1,12}) a.shown(id);
        for (int id:new int[]{17,1,12}) b.shown(id);
        data.saveCycle(first, a.snapshot());
        data.saveCycle(second, b.snapshot());
        var json=SavedDataHorror.CODEC.encodeStart(JsonOps.INSTANCE,data).getOrThrow();
        var restored=SavedDataHorror.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow();
        a=new Jumpscares.Rotation(restored.cycle(first));
        b=new Jumpscares.Rotation(restored.cycle(second));
        verify(a.next()==17 && b.next()==4, "independent players finish partial cycles after reload");
        verify(a.snapshot().seen().isEmpty() && b.snapshot().seen().isEmpty(), "last reveal clears seen designs");
        for(int i=0;i<100;i++) {
            if(new Jumpscares.Rotation(a.snapshot()).next()==17) throw new AssertionError("boundary repeat");
        }
        a.shown(1);
        a.set("17 12 4 1");
        a.shown(12);
        a.set("1 12");
        a.shown(1);
        a.set("12 1");
        verify(a.next()==12, "reordering a custom pool keeps its progress");
        a.set("default");
        a.shown(17);
        verify(a.next()==4, "returning to defaults preserves unfinished cycle");
        a.set("17");
        verify(a.next()==17 && a.next()==17, "single choice cycles");
    }

    public static void run(GameTestServer server) throws Exception {
        var profileName = System.getProperty("nightsignalsTest.profile", "");
        if (!profileName.isEmpty()) {
            com.mars.serversidehorror.LoadCheck.run(server, profileName);
            return;
        }
        var level=server.overworld();
        var manager=server.getStructureTemplateManager();
        var templates=manager.listTemplates().filter(k->k.getNamespace().equals("serversidehorror")).distinct().toList();
        var structures=server.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        var sets=server.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        var pools=server.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        verify(templates.equals(java.util.List.of(Identifier.parse("serversidehorror:rejoin_dungeon"))),
                "only the event dungeon template remains");
        verify(java.util.stream.Stream.of(structures.keySet(),sets.keySet(),pools.keySet())
                .flatMap(java.util.Collection::stream).noneMatch(k -> k.getNamespace().equals("serversidehorror")),
                "no Night Signals worldgen structures, sets or pools");
        verify(structures.keySet().contains(Identifier.parse("minecraft:village_plains"))
                && sets.keySet().contains(Identifier.parse("minecraft:villages"))
                && pools.keySet().contains(Identifier.parse("minecraft:village/plains/town_centers")),
                "vanilla village, structure set and pool remain registered");
        var fresh=level.getChunk(-7,5);
        verify(java.util.stream.Stream.concat(fresh.getAllStarts().keySet().stream(),fresh.getAllReferences().keySet().stream())
                .map(structures::getKey).noneMatch(k -> k.getNamespace().equals("serversidehorror")),
                "fresh Overworld chunk has no Night Signals starts or references");
        var root=server.getCommands().getDispatcher().getRoot().getChild("horror");
        var source=server.createCommandSourceStack();
        verify(root.getChild("trap")==null && root.getChild("explain").getChild("trap")==null
                && root.getChild("explain").getChild("world_traps")==null
                && server.getCommands().getDispatcher().getRoot().getChild("setupNewTrap")==null,
                "trap commands and event IDs removed");
        verify(root.getChild("explain").getChild("old_villages")==null
                && root.getChild("explain").getChild("structure_markers")==null, "no generation event IDs");
        for (var name : java.util.List.of("village_old_plains","rejoin_dungeon")) {
            try {
                server.getCommands().getDispatcher().execute("locate structure serversidehorror:"+name,source);
                throw new AssertionError("locatable removed structure "+name);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException expected) {
                verify(!structures.keySet().contains(Identifier.parse("serversidehorror:"+name)), "unregistered "+name);
            }
        }
        verify(java.util.List.of("sign","head","myhead","check").stream().allMatch(k -> root.getChild(k)==null)
                && java.util.List.of("sign","head","self_head","random_head").stream()
                    .allMatch(k -> root.getChild("explain").getChild(k)==null)
                && java.util.List.of("placeSign","placeHead").stream()
                    .allMatch(k -> server.getCommands().getDispatcher().getRoot().getChild(k)==null),
                "sign and head commands and event IDs removed");
        verify(root.getChildren().size()==34 && root.getChild("passing")!=null && root.getChild("archer")!=null && root.getChild("away").getChildren().size()==4 && root.getChild("attack")!=null && root.getChild("mimicdeath")!=null && root.getChild("knock").getChildren().size()==2 && root.getChild("bedsign")!=null && root.getChild("target")!=null && root.getChild("chain").getChildren().size()==5
            && root.getChild("chain").getChild("reconnect")==null && root.getChild("escalation")==null
            && root.getChild("explain").getChild("reconnect")==null && root.getChild("explain").getChild("preview")==null
            && !root.canUse(source.withPermission(net.minecraft.server.permissions.PermissionSet.NO_PERMISSIONS))
            && !root.canUse(source.withPermission(LevelBasedPermissionSet.MODERATOR))
            && root.canUse(source.withPermission(LevelBasedPermissionSet.GAMEMASTER))
            && root.canUse(source.withPermission(LevelBasedPermissionSet.ADMIN))
            && root.canUse(source.withPermission(LevelBasedPermissionSet.OWNER)), "34 commands and permissions, retired chain routes absent");
        com.mars.serversidehorror.BackroomsCheck.run(server);
        var data=new SavedDataHorror();
        data.setLongNight(true);
        var json=SavedDataHorror.CODEC.encodeStart(JsonOps.INSTANCE,data).getOrThrow();
        var loaded=SavedDataHorror.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow();
        verify(loaded.getLongNight(), "saved data round trip");

        var profile=new GameProfile(UUID.randomUUID(),"NightTester");
        var p=new ServerPlayer(server,level,profile,ClientInformation.createDefault());
        var connection=new Connection(PacketFlow.SERVERBOUND);
        var sounds = new java.util.ArrayList<ClientboundSoundPacket>();
        var dust = new java.util.ArrayList<ClientboundLevelParticlesPacket>();
        var displays = new java.util.ArrayList<ClientboundAddEntityPacket>();
        var removals = new java.util.ArrayList<ClientboundRemoveEntitiesPacket>();
        var updates=new java.util.ArrayList<net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket>();
        var listener=new ServerGamePacketListenerImpl(server,connection,p,CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundLevelParticlesPacket pkt && pkt.particle() instanceof DustParticleOptions)
                    dust.add(pkt);
                else if (packet instanceof ClientboundAddEntityPacket pkt && pkt.getType()==EntityTypes.TEXT_DISPLAY)
                    displays.add(pkt);
                else if (packet instanceof ClientboundRemoveEntitiesPacket pkt) removals.add(pkt);
                else if (packet instanceof ClientboundBundlePacket bundle) bundle.subPackets().forEach(this::send);
                else if (packet instanceof ClientboundSoundPacket pkt) sounds.add(pkt);
                else if (packet instanceof net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket pkt) updates.add(pkt);
                else super.send(packet);
            }
        };
        TestSettings.operator(p, true);
        server.getPlayerList().getPlayers().add(p);
        try {
            var at=new BlockPos(120,80,120);
            // The edge itself now counts as cover. Keep it beyond the entire spawn search.
            for (var b:BlockPos.betweenClosed(at.offset(-55,-3,-55),at.offset(55,-1,55)))
                level.setBlock(b,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            p.snapTo(at,0,0);
            var op=source.withEntity(p).withPermission(LevelBasedPermissionSet.GAMEMASTER);
            run(op,"help");
            com.mars.serversidehorror.ModuleCheck.run(op,at,sounds,displays);
            dust.clear();
            updates.clear();
            com.mars.serversidehorror.MimicDeathCheck.run(op,at.east(22));
            com.mars.serversidehorror.StagedAttackCheck.run(op,at.east(16));
            com.mars.serversidehorror.AwayCheck.run(op,at.above(28));
            com.mars.serversidehorror.LightningCheck.run(op,at);
            com.mars.serversidehorror.StareCheck.run(op,at);
            com.mars.serversidehorror.MiningCheck.run(p,at,sounds,updates);
            com.mars.serversidehorror.EventCheck.run(p,at,sounds,displays);
            checkFootsteps(op,p,at,sounds);
            checkCycles();
            var bag = new Jumpscares.Rotation();
            int previous = -1;
            for (int cycle=0; cycle<100; cycle++) {
                var seen = new java.util.HashSet<Integer>();
                for (int j=0; j<4; j++) {
                    int id = bag.next();
                    if (id == previous || !seen.add(id)) throw new AssertionError("repeated " + id);
                    previous = id;
                }
                if (!seen.equals(java.util.Set.of(1,4,12,17))) throw new AssertionError("wrong default pool " + seen);
            }
            verify(true, "100 shuffled rounds with masks 1, 4, 12, 17 and no adjacent repeats");
            verify(bag.set("12 4 17 4") && !bag.set("12 9") && !bag.set("12 2"), "pool validation");
            for (int j=0; j<100; j++) {
                int id=bag.next();
                if (id==previous || !java.util.Set.of(12,4,17).contains(id)) throw new AssertionError("pool");
                previous=id;
            }
            verify(bag.set("all"), "full gallery override");
            for(int i=0; i<4 && !bag.snapshot().seen().isEmpty();i++) bag.next();
            var all = new java.util.HashSet<Integer>();
            for (int i=0;i<4;i++) all.add(bag.next());
            verify(all.equals(java.util.Set.of(1,4,12,17)), "all selects exactly the four remaining designs");
            verify(bag.set("default"), "restore favorites");
            // The custom selections may have already used part of the default cycle.
            for(int i=0; i<4 && !bag.snapshot().seen().isEmpty();i++) bag.next();
            var preferred = new java.util.HashSet<Integer>();
            for (int i=0;i<4;i++) preferred.add(bag.next());
            verify(preferred.equals(java.util.Set.of(1,4,12,17)), "restored default pool");
            run(op,"jumpscare");
            checkFlashes(op, p, displays, removals, dust, sounds);
            run(op,"steps");
            run(op,"mining");
            verify(Footsteps.busy(p) && mining(p),"footsteps and mining queued");
            run(op,"jumpscare pool 12 4 17");
            run(op,"jumpscare pool all");
            run(op,"jumpscare pool default");
            WatcherCheck.trunks(p,at,true);
            run(op,"watcher");
            run(op,"starer Alex");
            run(op,"copy");
            WatcherCheck.trunks(p,at,false);
            run(op,"join Echo");
            run(op,"visitor");
            verify(watchers(p)==3 && visitors(p).size()==2,"watchers and visitors");
            level.getGameRules().set(GameRules.ADVANCE_TIME,true,server);
            var clock=level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
            level.clockManager().setPaused(clock,false);
            run(op,"night");
            var state=level.clockManager().getInstance(clock);
            verify(state.isPaused() && state.totalTicks()%24000L==18000, "frozen midnight");
            verify(Footsteps.busy(p) && mining(p), "both effects active before stop");
            run(op,"stop");
            verify(state.isPaused() && watchers(p)==0 && visitors(p).isEmpty()
                && !Footsteps.busy(p) && !mining(p), "personal stop keeps shared long night");
            run(op,"stop all");
            verify(!state.isPaused(),"global stop restores the Overworld clock");
            run(op,"lightning");
            var origin=p.position();
            var dispatcher=server.getCommands().getDispatcher();
            var feet=BlockPos.containing(origin);
            var platform=new BlockPos(feet.getX(),319,feet.getZ());
            var bystander=new ServerPlayer(server,level,new GameProfile(UUID.randomUUID(),"Bystander"),ClientInformation.createDefault());
            bystander.snapTo(platform,0,0);
            server.getPlayerList().getPlayers().add(bystander);
            try {
                verify(dispatcher.execute("horror bedrock",op)==0 && level.isEmptyBlock(platform),
                        "platform cannot displace another player");
            } finally {
                server.getPlayerList().getPlayers().remove(bystander);
            }
            level.setBlock(platform, Blocks.DIAMOND_BLOCK.defaultBlockState(), Block.UPDATE_NONE);
            verify(dispatcher.execute("horror bedrock",op)==0 && level.getBlockState(platform).is(Blocks.DIAMOND_BLOCK),
                    "platform preserves existing block");
            level.setBlock(platform, Blocks.AIR.defaultBlockState(), Block.UPDATE_NONE);
            p.setDeltaMovement(0,-2,0);
            run(op,"bedrock");
            verify(p.getY()==320 && level.getBlockState(p.blockPosition().below()).is(Blocks.BEDROCK)
                    && p.getDeltaMovement().lengthSqr()==0,"platform and motion reset");
            var floor=level.getBlockState(feet.below());
            level.setBlock(feet.below(),Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            verify(dispatcher.execute("horror back",op)==0 && p.getY()==320,"missing floor blocks return");
            level.setBlock(feet.below(),floor,Block.UPDATE_NONE);
            var originalFeet=level.getBlockState(feet);
            level.setBlock(feet,Blocks.WATER.defaultBlockState(),Block.UPDATE_NONE);
            verify(dispatcher.execute("horror back",op)==0 && p.getY()==320,"flooded return blocked");
            level.setBlock(feet,originalFeet,Block.UPDATE_NONE);
            try (var config=new TestSettings()) {
                config.set("enabled",false).apply();
                run(op,"back");
            }
            verify(dispatcher.execute("horror back",op)==0,"successful return consumes point exactly once");
            verify(p.position().distanceToSqr(origin)<0.001,"return from platform");
            var size=manager.get(Identifier.parse("serversidehorror:rejoin_dungeon")).orElseThrow().getSize();
            var start=new BlockPos(at.getX(),-59,at.getZ());
            for (var b : BlockPos.betweenClosed(start.offset(-1,-1,-1), start.offset(size)))
                level.setBlock(b,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
            run(op,"dungeon");
            verify(p.getY()==-58,"empty dungeon teleport");
            run(op,"back");
            verify(p.position().distanceToSqr(origin)<0.001,"return from dungeon");
            try (var config=new TestSettings()) {
                config.set("events.dungeon.tuning.floorY",-43).set("events.dungeon.tuning.maxCandidates",1).apply();
                var custom=new BlockPos(feet.getX(),-43,feet.getZ());
                for (var b : BlockPos.betweenClosed(custom.offset(-1,-1,-1),custom.offset(size)))
                    level.setBlock(b,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
                var end = custom.offset(size).offset(-1,-1,-1);
                for (var b : BlockPos.betweenClosed(custom,end))
                    level.setBlock(b,Blocks.DEEPSLATE.defaultBlockState(),Block.UPDATE_NONE);
                verify(dispatcher.execute("horror dungeon",op)==0 && p.position().distanceToSqr(origin)<0.001,
                        "never excavate a deepslate build");
                for (var b : BlockPos.betweenClosed(custom,end)) {
                    verify(level.getBlockState(b).is(Blocks.DEEPSLATE),"deepslate intact");
                    level.setBlock(b,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
                }
                for (var obstruction : java.util.List.of(Blocks.DEEPSLATE, Blocks.TORCH, Blocks.WATER, Blocks.CHEST)) {
                    level.setBlock(end,obstruction.defaultBlockState(),Block.UPDATE_NONE);
                    verify(dispatcher.execute("horror dungeon",op)==0 && p.position().distanceToSqr(origin)<0.001
                            && level.getBlockState(end).is(obstruction) && level.isEmptyBlock(custom),
                            "last corner blocks entire dungeon " + obstruction);
                }
                level.setBlock(end,Blocks.AIR.defaultBlockState(),Block.UPDATE_NONE);
                run(op,"dungeon");
                verify(p.getY()==-42,"custom dungeon height");
                run(op,"back");
            }
            run(op,"stop");
            run(op,"steps");
            run(source,"stop");
            verify(!Footsteps.busy(p),"console stop");
            verify(historyEnabled(),"public chat recording enabled by default");
            run(op,"visitor");
            run(source,"stop");
            com.mars.serversidehorror.IsolationCheck.run(p,at.offset(16,36,16));
            com.mars.serversidehorror.PlayerMemoryCheck.run(p,at.above(3));
            System.out.println("NIGHTCHECK PASS");
        } finally {
            server.getPlayerList().getPlayers().remove(p);
            TestSettings.operator(p, false);
        }
    }
}
