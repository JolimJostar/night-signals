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
import org.geysermc.geyser.api.GeyserApi.Session;
import com.mars.serversidehorror.Jumpscares;
import com.mars.serversidehorror.Footsteps;
import com.mars.serversidehorror.PlayerEvents;
import com.mars.serversidehorror.WatcherCheck;
import com.mars.serversidehorror.ServersideHorrorConfig;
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

    private static void checkBursts(CommandSourceStack op, ServerPlayer player,
                                    java.util.List<ClientboundLevelParticlesPacket> dust,
                                    java.util.List<ClientboundSoundPacket> sounds) throws Exception {
        var javaCounts = java.util.Map.of(1,38, 3,464, 4,1396, 6,261, 7,1604);
        var dispatcher=op.getServer().getCommands().getDispatcher();
        var commands=dispatcher.getRoot().getChild("horror").getChild("jumpscare");
        verify(Jumpscares.count()==5 && commands.getChildren().size()==6, "five designs and pool command");
        dust.clear();
        sounds.clear();
        for (int id : new int[]{2,5,8}) {
            verify(commands.getChild(Integer.toString(id))==null && Jumpscares.show(player,id)==0
                    && dispatcher.execute("horror jumpscare pool 1 "+id,op)==0
                    && dust.isEmpty() && sounds.isEmpty(), "removed design unavailable "+id);
        }
        for (int id : new int[]{1,3,4,6,7}) {
            int original=0, optimized=0, peak=0;
            boolean[] timing=new boolean[8];
            for (boolean bedrock : new boolean[]{false,true}) {
                Session.bedrock=bedrock ? player.getUUID() : UUID.randomUUID();
                sounds.clear();
                int packets=0;
                for (int tick=0;tick<8;tick++) {
                    dust.clear();
                    if (tick==0) run(op,"jumpscare "+id);
                    else Jumpscares.tick();
                    if (!bedrock) timing[tick]=!dust.isEmpty();
                    else if (timing[tick]==dust.isEmpty()) throw new AssertionError("Reveal timing changed");
                    packets+=dust.size();
                    if (bedrock) peak=Math.max(peak,dust.size());
                    var positions=new java.util.HashSet<net.minecraft.world.phys.Vec3>();
                    for (var pkt : dust) {
                        if (pkt.overrideLimiter()==bedrock || pkt.alwaysShow()) throw new AssertionError("particle flags");
                        if (bedrock) {
                            if (pkt.count()!=1 || pkt.xDist()!=0 || pkt.yDist()!=0 || pkt.zDist()!=0)
                                throw new AssertionError("Bedrock dust must be a single point");
                            if (!positions.add(new net.minecraft.world.phys.Vec3((float)pkt.x(),(float)pkt.y(),(float)pkt.z())))
                                throw new AssertionError("duplicate Bedrock point");
                            optimized++;
                        } else original+=pkt.count();
                    }
                }
                if (sounds.size()!=2 || sounds.getFirst().getVolume()!=1f || sounds.getLast().getVolume()!=0.5f
                        || sounds.stream().anyMatch(pkt -> pkt.getSeed()!=sounds.getFirst().getSeed()
                            || pkt.getSource()!=SoundSource.AMBIENT || pkt.getPitch()!=1f
                            || !pkt.getSound().equals(SoundEvents.AMBIENT_CAVE)
                            || pkt.getX()!=sounds.getFirst().getX() || pkt.getY()!=sounds.getFirst().getY()
                            || pkt.getZ()!=sounds.getFirst().getZ()))
                    throw new AssertionError("jumpscare sound layers for design "+id);
                if (!bedrock && packets!=javaCounts.get(id)) throw new AssertionError("Java packet count "+packets);
            }
            verify(peak<=192 && optimized>0 && optimized<original && (id!=1 || optimized>38),
                    "design "+id+" Java particles "+original+" Bedrock events "+optimized+" peak "+peak);
        }
        dust.clear();
        Session.unavailable=true;
        run(op,"jumpscare 1");
        verify(dust.size()==38 && dust.stream().allMatch(ClientboundLevelParticlesPacket::overrideLimiter),
                "Java fallback if the Geyser API throws");
        Session.unavailable=false;
        dust.clear();
        run(op,"jumpscare 7");
        verify(!dust.isEmpty() && dust.stream().allMatch(p -> p.count()==1), "Bedrock detection recovers");
        Session.bedrock=null;
        Jumpscares.stop();
        dust.clear();
        Jumpscares.tick();
        verify(dust.isEmpty(),"stop cancels Bedrock burst");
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
            sounds.clear();
            run(op,"steps");
            run(op.withEntity(other),"steps");
            Footsteps.tick();
            var wood = Blocks.OAK_PLANKS.defaultBlockState().getSoundType();
            verify(sounds.size()==1 && received.stream().filter(ClientboundSoundPacket.class::isInstance).count()==1
                    && sounds.stream().allMatch(pkt ->
                    pkt.getY()==raised.getY()+1 && pkt.getVolume()==1.35f*wood.getVolume()
                    && pkt.getSound().value().equals(wood.getStepSound())),
                    "two simultaneous walks on the same raised floor");
            verify(!fakeSteps(p), "automatic trigger cannot interrupt an active sequence");
            for (int i=1;i<=8;i++) Footsteps.tick();
            verify(sounds.size()==2 && sounds.getLast().getY()==low.getY()+1,
                    "walk searches down for a lower floor after eight ticks");
            run(op,"stop");
            verify(!Footsteps.busy(p) && Footsteps.busy(other), "personal stop leaves second walk running");
            PlayerEvents.stop(other);
            level.setBlockAndUpdate(raised,Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(low.above(),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(low.above(2),Blocks.STONE.defaultBlockState());
            for (boolean manual : new boolean[]{true,false}) {
                if (manual) run(op,"steps");
                else verify(fakeSteps(p), "random walk starts");
                int lastWalk=-1, firstRun=-1, strides=0;
                for (int tick=0;tick<400 && Footsteps.busy(p);tick++) {
                    sounds.clear();
                    Footsteps.tick();
                    if (sounds.isEmpty()) continue;
                    if (sounds.size()!=1) throw new AssertionError("multiple steps in one tick");
                    var pkt=sounds.getFirst();
                    if (pkt.getSource()!=SoundSource.BLOCKS)
                        throw new AssertionError("Both phases must use Blocks for Presence Footsteps compatibility");
                    // Distinguish phases by the gap, independently of sound channel.
                    if (firstRun<0 && (lastWalk<0 || tick-lastWalk<100)) {
                        if (tick!=lastWalk+8 && tick!=0) throw new AssertionError("walk cadence");
                        if (pkt.getVolume()!=1.35f) throw new AssertionError("walk volume");
                        lastWalk=tick;
                    } else {
                        if (firstRun<0) firstRun=tick;
                        if (pkt.getVolume()!=1.50f ||
                                pkt.getPitch()<.94f || pkt.getPitch()>1.06f ||
                                tick-firstRun!=new int[]{0,4,7,11,14,18}[strides])
                            throw new AssertionError("sprint sound or timing");
                        double dx=pkt.getX()-p.getX(), dz=pkt.getZ()-p.getZ();
                        if (strides==0 ? dx!=0 || dz!=-8 : dx!=8-strides || dz!=0)
                            throw new AssertionError("sprint did not follow turn and movement "+dx+" "+dz);
                        if (strides++==0) p.snapTo(at.east(2),90,0);
                    }
                }
                verify(lastWalk>=0 && (!manual || lastWalk==48) && firstRun-lastWalk>=100 &&
                        firstRun-lastWalk<=200 && strides==6 && !Footsteps.busy(p),
                        (manual?"manual":"random")+" walk, "+(firstRun-lastWalk)+" ticks of silence, six sprint steps");
                p.snapTo(at,0,0);
            }
            run(op,"steps");
            for (int i=0;i<70;i++) Footsteps.tick();
            verify(Footsteps.busy(p),"waiting for sprint");
            run(op,"stop");
            sounds.clear();
            for (int i=0;i<220;i++) Footsteps.tick();
            verify(sounds.isEmpty() && !Footsteps.busy(p),"stop cancels delayed sprint");
            verify(received.stream().filter(ClientboundSoundPacket.class::isInstance).count()==2,
                    "no walking or sprint sounds leaked to a nearby player");
            checkPersonalEvents(op,p,other,at,received,sounds);
        } finally {
            server.getPlayerList().getPlayers().remove(other);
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
                && !entry.profileId().equals(PlayerEvents.of(first).visitors().iterator().next().getUUID())
                && packets.stream().noneMatch(ClientboundAddEntityPacket.class::isInstance),
                "listed TAB profile with independent UUID, no world entity");
        verify(dispatcher.execute("horror join .echovale 2",second)==0 &&
                dispatcher.execute("horror join "+first.getScoreboardName(),second)==0 &&
                PlayerEvents.of(viewer).visitors().size()==1,"duplicate and real names rejected");
        packets.clear();
        for(int i=0;i<39;i++) PlayerEvents.tick();
        verify(PlayerEvents.of(viewer).visitors().size()==1,"TAB visitor lasts through tick 39");
        PlayerEvents.tick();
        verify(PlayerEvents.of(viewer).visitors().isEmpty() && PlayerEvents.of(first).visitors().size()==1 &&
                packets.stream().filter(ClientboundPlayerInfoRemovePacket.class::isInstance)
                        .map(ClientboundPlayerInfoRemovePacket.class::cast)
                        .anyMatch(pkt->pkt.profileIds().equals(java.util.List.of(entry.profileId()))) &&
                packets.stream().noneMatch(ClientboundDisguisedChatPacket.class::isInstance),
                "timed TAB leave at tick 40, no replay or cross-viewer removal");
        run(second,"join Birch");
        run(second,"join .EchoVale");
        run(second,"leave birch");
        verify(PlayerEvents.of(viewer).visitors().size()==1 &&
                dispatcher.execute("horror leave Birch",second)==0,"named leave only removes one visitor");
        packets.clear();
        PlayerEvents.realJoin(".echovale");
        verify(PlayerEvents.of(viewer).visitors().isEmpty() && PlayerEvents.of(first).visitors().isEmpty()
                && packets.size()==1 && packets.getFirst() instanceof ClientboundPlayerInfoRemovePacket,
                "real join silently clears matching fake entries for every viewer");
        run(second,"join");
        verify(PlayerEvents.of(viewer).visitors().size()==1,"automatic name for manual TAB visitor");
        run(second,"stop");
        run(op,"stop");
        packets.clear();
    }

    private static void checkPersonalEvents(CommandSourceStack op, ServerPlayer p, ServerPlayer other,
            BlockPos at, java.util.List<Packet<?>> received, java.util.List<ClientboundSoundPacket> sounds) throws Exception {
        var level = p.level();
        com.mars.serversidehorror.SplashCheck.run(op,p,other,at,received,sounds);
        checkTabVisitors(op,p,other,received);
        var second = op.withEntity(other);
        WatcherCheck.trunks(p,at,true);
        received.clear();
        sounds.clear();
        run(op,"watcher");
        run(op,"visitor");
        run(op,"jumpscare 1");
        run(op,"mining");
        PlayerEvents.tick();
        verify(sounds.size()==3 && sounds.getFirst().getVolume()==1f && sounds.getLast().getVolume()==0.25f
                && sounds.getLast().getSound().value().equals(Blocks.STONE.defaultBlockState().getSoundType().getHitSound())
                && received.isEmpty(), "watcher, visitor, jumpscare and mining are private");
        var first = PlayerEvents.of(p);
        var next = PlayerEvents.of(other);
        run(second,"mining");
        run(second,"watcher");
        run(second,"visitor");
        verify(received.stream().filter(ClientboundAddEntityPacket.class::isInstance).count()==1
                && received.stream().filter(ClientboundPlayerInfoUpdatePacket.class::isInstance).count()==2
                && next.watcherCount()==1,"second player sees private watcher and visitor immediately");
        var a = at.east(2);
        var b = at.west(2);
        level.setBlockAndUpdate(a,Blocks.TORCH.defaultBlockState());
        level.setBlockAndUpdate(b,Blocks.TORCH.defaultBlockState());
        first.replacing.add(a);
        next.replacing.add(b);
        PlayerEvents.tick();
        verify(first.mining.active() && next.mining.active(),
                "identical mining positions have independent cooldowns");
        verify(level.getBlockState(a).is(Blocks.REDSTONE_TORCH) && level.getBlockState(b).is(Blocks.REDSTONE_TORCH),
                "two independent torch conversions in one tick");
        level.setBlockAndUpdate(a,Blocks.TORCH.defaultBlockState());
        level.setBlockAndUpdate(b,Blocks.TORCH.defaultBlockState());
        first.breaking.add(a);
        next.breaking.add(b);
        PlayerEvents.tick();
        verify(level.isEmptyBlock(a) && level.isEmptyBlock(b), "two independent torch breaks in one tick");
        first.events.requestScare();
        next.events.requestScare();
        first.lightning = next.lightning = true;
        run(op,"stop");
        verify(next.events.awaitingScare() && next.lightning && next.watcherCount()==1 && next.visitors().size()==1
                && next.mining.active() && received.stream().noneMatch(ClientboundPlayerInfoRemovePacket.class::isInstance),
                "stopping one player preserves the other's pending scares, watchers and visitors");
        // Discard the torch sound and the first swing already heard by each player.
        sounds.clear();
        received.clear();
        for (int i=0;i<80;i++) PlayerEvents.tick();
        verify(received.stream().noneMatch(ClientboundAddEntityPacket.class::isInstance)
                && received.stream().anyMatch(net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.PosRot.class::isInstance),
                "only second player's watcher keeps moving after first stops");
        verify(sounds.isEmpty() && !next.mining.active() &&
                received.stream().filter(ClientboundSoundPacket.class::isInstance)
                        .map(ClientboundSoundPacket.class::cast).filter(pkt->pkt.getSound().value()==SoundEvents.STONE_BREAK).count()==12,
                "stopping mid-swing cancels only the owner's pending hits and breaks");
        verify(received.stream().filter(ClientboundDisguisedChatPacket.class::isInstance).count()==1,
                "only the remaining visitor sends a delayed message");
        run(second,"stop");
        com.mars.serversidehorror.AppearanceCheck.run(other,p,received);
        var commands=op.getServer().getCommands().getDispatcher();
        verify(commands.execute("horror starer HeRoBrInE",op)==0
                && commands.execute("spawnFakePlayer @s MarsThePlanet_ 40 true",op)==0
                && PlayerEvents.of(p).watcherCount()==0,"commands reject excluded watcher looks with cover available");
        // Both viewers start in the same place. Only the watcher owner's gaze should count.
        received.clear();
        var watcher=WatcherCheck.standing(other,received,40);
        WatcherCheck.trunks(p,at,false);
        verify(watcher.y==other.getY(),"level watcher for horizontal gaze boundary");
        float yaw=(float)Math.toDegrees(Math.atan2(p.getX()-watcher.x,watcher.z-p.getZ()));
        p.setYRot(yaw);
        other.setYRot(yaw+180);
        for (int i=0;i<18;i++) PlayerEvents.tick();
        verify(PlayerEvents.of(other).watcherCount()==1, "another player's gaze cannot dismiss your watcher");
        other.setYRot(yaw);
        for (int i=0;i<5;i++) PlayerEvents.tick();
        other.setYRot(yaw+15.1f);
        for (int i=0;i<16;i++) PlayerEvents.tick();
        verify(PlayerEvents.of(other).watcherCount()==1, "brief gaze and 15.1 degrees keep the watcher");
        other.setYRot(yaw-14.9f);
        for (int i=0;i<6;i++) PlayerEvents.tick();
        for (int i=0;i<9;i++) PlayerEvents.tick();
        verify(PlayerEvents.of(other).watcherCount()==1 &&
                received.stream().noneMatch(net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.PosRot.class::isInstance),
                "watcher waits ten ticks after six-tick focus");
        PlayerEvents.tick();
        verify(PlayerEvents.of(other).watcherCount()==1 &&
                received.stream().anyMatch(net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.PosRot.class::isInstance),
                "watcher runs at 14.9 degrees instead of vanishing");
        for(int i=0;i<30;i++) PlayerEvents.tick();
        verify(PlayerEvents.of(other).watcherCount()==1, "open field keeps a visible watcher");
        other.setYRot(yaw+180);
        for(int i=0;i<12;i++) PlayerEvents.tick();
        verify(PlayerEvents.of(other).watcherCount()==0, "open field retreat ends when the viewer turns away");
        p.snapTo(at,0,0);
        other.snapTo(at,0,0);
        sounds.clear();
        WatcherCheck.run(other,at,received);
        verify(sounds.isEmpty(),"nearby player hears no watcher doors");
        com.mars.serversidehorror.HauntingCheck.run(op,other,p,at,received,sounds);
        checkWatcherRequests(op,p,other,at,received);
        boolean before = ServersideHorrorConfig.random_fake_joiner_enable;
        int chance = ServersideHorrorConfig.random_fake_joiner_chance;
        try {
            ServersideHorrorConfig.random_fake_joiner_enable = true;
            ServersideHorrorConfig.random_fake_joiner_chance = 1;
            PlayerEvents.of(p).rollVisitors();
            verify(PlayerEvents.of(p).visitors().size()==1 && PlayerEvents.of(other).visitors().isEmpty(),
                    "automatic visitor roll belongs only to the triggering player");
            PlayerEvents.of(other).rollVisitors();
            verify(PlayerEvents.of(p).visitors().size()==1 && PlayerEvents.of(other).visitors().size()==1,
                    "both players receive independent automatic events");
        } finally {
            ServersideHorrorConfig.random_fake_joiner_enable = before;
            ServersideHorrorConfig.random_fake_joiner_chance = chance;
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
        boolean enabled=ServersideHorrorConfig.herobrine_starer_enable;
        try {
            PlayerEvents.stopAll();
            ServersideHorrorConfig.herobrine_starer_enable=false;
            p.snapTo(at,55,0);
            other.snapTo(at,0,0);
            received.clear();
            run(op,"watcher");
            verify(received.isEmpty(),"no other player's watcher failure in chat");
            run(second,"watcher");
            var first=watcherMessages(received);
            verify(first.size()==1 && first.getFirst().contains("opaque cover") && first.getFirst().contains("5 seconds")
                    && PlayerEvents.of(other).watcherCount()==0,"open field explains missing cover without spawning");
            for(int i=0;i<50;i++) PlayerEvents.tick();
            verify(dispatcher.execute("horror watcher",second)==0 && watcherMessages(received).getLast().contains("already pending"),
                    "duplicate request keeps original timer");
            run(op,"stop");
            received.clear();
            for(var block:java.util.List.of(near,near.above())) level.setBlock(block,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<49;i++) PlayerEvents.tick();
            verify(received.isEmpty(),"no watcher check before tick 100");
            PlayerEvents.tick();
            verify(watcherMessages(received).size()==1 && watcherMessages(received).getFirst().contains("20 blocks"),
                    "tick 100 reports cover inside 20-block spawn minimum");
            received.clear();
            for(int i=0;i<300;i++) PlayerEvents.tick();
            verify(watcherMessages(received).size()==3 && watcherMessages(received).stream().allMatch(s->s.contains("20 blocks"))
                    && PlayerEvents.of(p).watcherCount()==0 && PlayerEvents.of(other).watcherCount()==0,
                    "unchanged cover rejected consistently across retries, independent stop");
            received.clear();
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            for(var block:java.util.List.of(pillar,pillar.above())) level.setBlock(block,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            for(int i=0;i<99;i++) PlayerEvents.tick();
            verify(received.isEmpty(),"wait until next five-second check after adding cover");
            PlayerEvents.tick();
            var added=received.stream().filter(ClientboundAddEntityPacket.class::isInstance).findFirst().orElseThrow();
            verify(watcherMessages(received).size()==1 && watcherMessages(received).getFirst().startsWith("Watcher spawned. Using ")
                    && received.indexOf(added)<received.indexOf(received.stream().filter(ClientboundSystemChatPacket.class::isInstance).findFirst().orElseThrow())
                    && PlayerEvents.of(other).watcherCount()==1,"natural range beyond 40, success reported after spawn at tick 500");
            for(int i=0;i<201;i++) PlayerEvents.tick();
            verify(watcherMessages(received).size()==1 && received.stream().filter(ClientboundAddEntityPacket.class::isInstance).count()==1,
                    "no retry or duplicate notification after success");
            PlayerEvents.stop(other);
            received.clear();
            run(second,"watcher");
            verify(watcherMessages(received).size()==1 && watcherMessages(received).getFirst().startsWith("Watcher spawned. Using ") && PlayerEvents.of(other).watcherCount()==1,
                    "immediate command success with cover");
            PlayerEvents.stop(other);
            received.clear();
            verify(dispatcher.execute("spawnFakePlayer @s Alex 19 true",second)==0,"impossible radius rejected");
            old.forEach((pos,state)->level.setBlock(pos,state,Block.UPDATE_NONE));
            verify(dispatcher.execute("spawnFakePlayer",second)==2 && watcherMessages(received).size()==2,
                    "operator receives one failure per target");
            run(second,"stop all");
            received.clear();
            for(int i=0;i<105;i++) PlayerEvents.tick();
            verify(received.isEmpty(),"stop all clears queued operator requests");

            for(var block:java.util.List.of(left,left.above())) level.setBlock(block,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            run(second,"watcher pass");
            verify(watcherMessages(received).getLast().contains("two hiding places") && PlayerEvents.of(other).watcherCount()==0,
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
            verify(watcherMessages(received).equals(java.util.List.of("Watcher spawned. Using pass."))
                    && received.stream().filter(ClientboundAddEntityPacket.class::isInstance).count()==1
                    && PlayerEvents.of(p).watcherCount()==0,"forced crossing survives retry and stays private");
            for(int i=0;i<80;i++) PlayerEvents.tick();
            verify(PlayerEvents.of(other).watcherCount()==0,"pass reaches the second hiding place");
            for(String command:java.util.List.of("horror watcher step","horror watcher peek","horror copy pass",
                    "horror starer Alex peek","spawnFakePlayer @s Alex 50 true step")) {
                PlayerEvents.stop(other);
                received.clear();
                String mode=command.substring(command.lastIndexOf(' ')+1);
                int result=dispatcher.execute(command,second);
                var feedback=watcherMessages(received);
                verify(result==1 && PlayerEvents.of(other).watcherCount()==1 && feedback.size()==1
                        && feedback.getFirst().endsWith("Watcher spawned. Using "+mode+"."),
                        "exact reveal for "+command+" "+feedback);
            }
            PlayerEvents.stop(other);
            run(second,"watcher random");
            verify(PlayerEvents.of(other).watcherCount()==1,"explicit random reveal");
            System.out.println("NIGHTCHECK OK forced watcher modes, cancellation, strict pass retry and private placement");
        } finally {
            ServersideHorrorConfig.herobrine_starer_enable=enabled;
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
        for (int id:new int[]{4,4,2,1,6,3}) a.shown(id);
        for (int id:new int[]{7,1,3,6}) b.shown(id);
        data.saveCycle(first, a.snapshot());
        data.saveCycle(second, b.snapshot());
        var json=SavedDataHorror.CODEC.encodeStart(JsonOps.INSTANCE,data).getOrThrow();
        var restored=SavedDataHorror.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow();
        a=new Jumpscares.Rotation(restored.cycle(first));
        b=new Jumpscares.Rotation(restored.cycle(second));
        verify(a.next()==7 && b.next()==4, "independent players finish partial cycles after reload");
        verify(a.snapshot().seen().isEmpty() && b.snapshot().seen().isEmpty(), "last reveal clears seen designs");
        for(int i=0;i<100;i++) {
            if(new Jumpscares.Rotation(a.snapshot()).next()==7) throw new AssertionError("boundary repeat");
        }
        a.shown(1);
        a.set("7 6 4 3 1");
        a.shown(3);
        a.set("1 3");
        a.shown(1);
        a.set("3 1");
        verify(a.next()==3, "reordering a custom pool keeps its progress");
        var legacy=new Jumpscares.Rotation(new SavedDataHorror.ScareCycle(java.util.List.of(1,2,3,4,5,6),8));
        verify(legacy.snapshot().previous()==0 && legacy.next()==7, "old saves retain progress on surviving designs");
        a.set("default");
        a.shown(7);
        a.shown(4);
        verify(a.next()==6, "returning to defaults preserves unfinished cycle");
        a.set("7");
        verify(a.next()==7 && a.next()==7, "single choice cycles");
    }

    public static void run(GameTestServer server) throws Exception {
        var level=server.overworld();
        var manager=server.getStructureTemplateManager();
        var templates=manager.listTemplates().filter(k->k.getNamespace().equals("serversidehorror")).distinct().toList();
        var structs=server.registryAccess().lookupOrThrow(Registries.STRUCTURE).keySet().stream().filter(k->k.getNamespace().equals("serversidehorror")).toList();
        verify(templates.size()==46 && structs.size()==23,templates.size()+" templates and "+structs.size()+" structures");
        for (var id:templates) if (manager.get(id).orElseThrow().getSize().getY()<1) throw new AssertionError(id);
        var root=server.getCommands().getDispatcher().getRoot().getChild("horror");
        var source=server.createCommandSourceStack();
        verify(root.getChildren().size()==31 && !root.canUse(source.withPermission(LevelBasedPermissionSet.ALL))
            && !root.canUse(source.withPermission(LevelBasedPermissionSet.MODERATOR))
            && root.canUse(source.withPermission(LevelBasedPermissionSet.GAMEMASTER)), "31 commands and permissions");
        com.mars.serversidehorror.BackroomsCheck.run(server);
        var data=new SavedDataHorror();
        data.addMessage("hello");
        data.addMessage("hello");
        data.setLongNight(true);
        var json=SavedDataHorror.CODEC.encodeStart(JsonOps.INSTANCE,data).getOrThrow();
        var loaded=SavedDataHorror.CODEC.parse(JsonOps.INSTANCE,json).getOrThrow();
        verify(loaded.getLongNight() && loaded.getPlayerMessages().size()==1, "saved data round trip");

        var profile=new GameProfile(UUID.randomUUID(),"NightTester");
        var p=new ServerPlayer(server,level,profile,ClientInformation.createDefault());
        var connection=new Connection(PacketFlow.SERVERBOUND);
        var sounds = new java.util.ArrayList<ClientboundSoundPacket>();
        var dust = new java.util.ArrayList<ClientboundLevelParticlesPacket>();
        var updates=new java.util.ArrayList<net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket>();
        var listener=new ServerGamePacketListenerImpl(server,connection,p,CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundLevelParticlesPacket pkt && pkt.particle() instanceof DustParticleOptions)
                    dust.add(pkt);
                else if (packet instanceof ClientboundBundlePacket bundle) bundle.subPackets().forEach(this::send);
                else if (packet instanceof ClientboundSoundPacket pkt) sounds.add(pkt);
                else if (packet instanceof net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket pkt) updates.add(pkt);
                else super.send(packet);
            }
        };
        server.getPlayerList().getPlayers().add(p);
        try {
            var at=new BlockPos(120,80,120);
            // The edge itself now counts as cover. Keep it beyond the entire spawn search.
            for (var b:BlockPos.betweenClosed(at.offset(-55,-3,-55),at.offset(55,-1,55)))
                level.setBlock(b,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            p.snapTo(at,0,0);
            var op=source.withEntity(p).withPermission(LevelBasedPermissionSet.GAMEMASTER);
            run(op,"help");
            com.mars.serversidehorror.LightningCheck.run(op,at);
            com.mars.serversidehorror.MiningCheck.run(p,at,sounds,updates);
            com.mars.serversidehorror.EventCheck.run(p,at,sounds,dust);
            checkFootsteps(op,p,at,sounds);
            run(op,"steps");
            run(op,"mining");
            verify(Footsteps.busy(p) && PlayerEvents.of(p).mining.active(),"footsteps and mining queued");
            checkCycles();
            var bag = new Jumpscares.Rotation();
            int previous = -1;
            for (int cycle=0; cycle<100; cycle++) {
                var seen = new java.util.HashSet<Integer>();
                for (int j=0; j<5; j++) {
                    int id = bag.next();
                    if (id == previous || !seen.add(id)) throw new AssertionError("repeated " + id);
                    previous = id;
                }
                if (!seen.equals(java.util.Set.of(1,3,4,6,7))) throw new AssertionError("wrong default pool " + seen);
            }
            verify(true, "100 shuffled rounds with masks 1, 3, 4, 6, 7 and no adjacent repeats");
            verify(bag.set("3 4 7 4") && !bag.set("3 9") && !bag.set("3 2"), "pool validation");
            for (int j=0; j<100; j++) {
                int id=bag.next();
                if (id==previous || !java.util.Set.of(3,4,7).contains(id)) throw new AssertionError("pool");
                previous=id;
            }
            verify(bag.set("all"), "full gallery override");
            for(int i=0; i<5 && !bag.snapshot().seen().isEmpty();i++) bag.next();
            var all = new java.util.HashSet<Integer>();
            for (int i=0;i<5;i++) all.add(bag.next());
            verify(all.equals(java.util.Set.of(1,3,4,6,7)), "all selects exactly the five remaining designs");
            verify(bag.set("default"), "restore favorites");
            // The custom selections may have already used part of the default cycle.
            for(int i=0; i<5 && !bag.snapshot().seen().isEmpty();i++) bag.next();
            var preferred = new java.util.HashSet<Integer>();
            for (int i=0;i<5;i++) preferred.add(bag.next());
            verify(preferred.equals(java.util.Set.of(1,3,4,6,7)), "restored default pool");
            run(op,"jumpscare");
            checkBursts(op, p, dust, sounds);
            run(op,"jumpscare pool 3 4 7");
            run(op,"jumpscare pool all");
            run(op,"jumpscare pool default");
            WatcherCheck.trunks(p,at,true);
            run(op,"watcher");
            run(op,"starer Alex");
            run(op,"copy");
            WatcherCheck.trunks(p,at,false);
            run(op,"join Echo");
            run(op,"visitor");
            verify(PlayerEvents.of(p).watcherCount()==3 && PlayerEvents.of(p).visitors().size()==2,"watchers and visitors");
            level.getGameRules().set(GameRules.ADVANCE_TIME,true,server);
            var clock=level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
            level.clockManager().setPaused(clock,false);
            run(op,"night");
            var state=level.clockManager().getInstance(clock);
            verify(state.isPaused() && state.totalTicks()%24000L==18000, "frozen midnight");
            run(op,"stop");
            verify(state.isPaused() && PlayerEvents.of(p).watcherCount()==0 && PlayerEvents.of(p).visitors().isEmpty()
                && !Footsteps.busy(p) && !PlayerEvents.of(p).mining.active(), "personal stop keeps shared long night");
            run(op,"stop all");
            verify(!state.isPaused(),"global stop restores the Overworld clock");
            run(op,"sign");
            run(op,"myhead");
            run(op,"head Alex");
            level.setBlockAndUpdate(at.east(2),Blocks.TORCH.defaultBlockState());
            run(op,"redstone");
            run(op,"torches");
            level.setBlockAndUpdate(at.east(4),Blocks.OAK_LEAVES.defaultBlockState());
            run(op,"leaves");
            for(int n=1;n<=4;n++) run(op,"trap "+n);
            level.setBlockAndUpdate(at.west(3),Blocks.OAK_PLANKS.defaultBlockState());
            run(op,"fire");
            run(op,"lightning");
            var origin=p.position();
            run(op,"bedrock");
            verify(p.getY()==320 && level.getBlockState(p.blockPosition().below()).is(Blocks.BEDROCK),"platform");
            run(op,"back");
            verify(p.position().distanceToSqr(origin)<0.001,"return from platform");
            var size=manager.get(Identifier.parse("serversidehorror:rejoin_dungeon")).orElseThrow().getSize();
            var start=new BlockPos(at.getX(),-59,at.getZ());
            for(var b:BlockPos.betweenClosed(start,start.offset(size))) level.setBlock(b,Blocks.DEEPSLATE.defaultBlockState(),Block.UPDATE_NONE);
            run(op,"dungeon");
            verify(p.getY()==-58,"dungeon teleport");
            run(op,"back");
            verify(p.position().distanceToSqr(origin)<0.001,"return from dungeon");
            run(op,"stop");
            run(op,"steps");
            run(source,"stop");
            verify(!Footsteps.busy(p),"console stop");
            verify(!historyEnabled(),"chat history disabled by default");
            run(op,"visitor");
            run(source,"stop");
            System.out.println("NIGHTCHECK PASS");
        } finally {
            server.getPlayerList().getPlayers().remove(p);
        }
    }
}


