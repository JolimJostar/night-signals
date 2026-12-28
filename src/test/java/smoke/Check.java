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
                                    java.util.List<ClientboundLevelParticlesPacket> dust) throws Exception {
        int[] javaCounts = {38,1243,464,1396,2505,261,1604,2377};
        for (int id=1; id<=8; id++) {
            int original=0, optimized=0, peak=0;
            boolean[] timing=new boolean[8];
            for (boolean bedrock : new boolean[]{false,true}) {
                Session.bedrock=bedrock ? player.getUUID() : UUID.randomUUID();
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
                if (!bedrock && packets!=javaCounts[id-1]) throw new AssertionError("Java packet count "+packets);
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
        a.set("2 5");
        a.shown(2);
        a.set("5 2");
        verify(a.next()==5, "reordering a custom pool keeps its progress");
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
        verify(root.getChildren().size()==24 && !root.canUse(source.withPermission(LevelBasedPermissionSet.ALL))
            && !root.canUse(source.withPermission(LevelBasedPermissionSet.MODERATOR))
            && root.canUse(source.withPermission(LevelBasedPermissionSet.GAMEMASTER)), "24 commands and permissions");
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
        var dust = new java.util.ArrayList<ClientboundLevelParticlesPacket>();
        var listener=new ServerGamePacketListenerImpl(server,connection,p,CommonListenerCookie.createInitial(profile,false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundLevelParticlesPacket pkt && pkt.particle() instanceof DustParticleOptions)
                    dust.add(pkt);
                else super.send(packet);
            }
        };
        server.getPlayerList().getPlayers().add(p);
        try {
            var at=new BlockPos(120,80,120);
            for (var b:BlockPos.betweenClosed(at.offset(-20,-3,-20),at.offset(20,-1,20)))
                level.setBlock(b,Blocks.STONE.defaultBlockState(),Block.UPDATE_NONE);
            p.snapTo(at,0,0);
            var op=source.withEntity(p).withPermission(LevelBasedPermissionSet.GAMEMASTER);
            run(op,"help");
            run(op,"steps");
            run(op,"mining");
            verify(BLOCKS_TO_BE_STEPPED_ON_FAKE.size()==7 && BLOCKS_TO_BE_MINED_FAKE.size()==7,"queued sounds "+BLOCKS_TO_BE_STEPPED_ON_FAKE.size()+"/"+BLOCKS_TO_BE_MINED_FAKE.size());
            run(op,"sound");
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
            verify(bag.set("2 4 7 4") && !bag.set("2 9"), "pool validation");
            for (int j=0; j<100; j++) {
                int id=bag.next();
                if (id==previous || !java.util.Set.of(2,4,7).contains(id)) throw new AssertionError("pool");
                previous=id;
            }
            verify(bag.set("all"), "full gallery override");
            var all = new java.util.HashSet<Integer>();
            for (int i=0;i<8;i++) all.add(bag.next());
            verify(all.size()==8, "all designs available");
            verify(bag.set("default"), "restore favorites");
            // The custom selections may have already used part of the default cycle.
            for(int i=0; i<5 && !bag.snapshot().seen().isEmpty();i++) bag.next();
            var preferred = new java.util.HashSet<Integer>();
            for (int i=0;i<5;i++) preferred.add(bag.next());
            verify(preferred.equals(java.util.Set.of(1,3,4,6,7)), "restored default pool");
            run(op,"jumpscare");
            checkBursts(op, p, dust);
            run(op,"jumpscare pool 2 4 7");
            run(op,"jumpscare pool all");
            run(op,"jumpscare pool default");
            run(op,"watcher");
            run(op,"starer Alex");
            run(op,"copy");
            run(op,"join Echo");
            run(op,"visitor");
            verify(FAKE_PLAYERS.size()==3 && FAKE_JOINERS.size()==2 && !FAKE_JOINERS_TALKERS.isEmpty(),"watchers and visitors");
            level.getGameRules().set(GameRules.ADVANCE_TIME,true,server);
            var clock=level.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
            level.clockManager().setPaused(clock,false);
            run(op,"night");
            var state=level.clockManager().getInstance(clock);
            verify(state.isPaused() && state.totalTicks()%24000L==18000, "frozen midnight");
            run(op,"stop");
            verify(!state.isPaused() && FAKE_PLAYERS.isEmpty() && FAKE_JOINERS.isEmpty() &&
                FAKE_JOINERS_TALKERS.isEmpty() && BLOCKS_TO_BE_STEPPED_ON_FAKE.isEmpty()
                && BLOCKS_TO_BE_MINED_FAKE.isEmpty(), "stop restores time and clears queues");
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
            verify(BLOCKS_TO_BE_STEPPED_ON_FAKE.isEmpty(),"console stop");
            verify(!historyEnabled(),"chat history disabled by default");
            run(op,"visitor");
            FAKE_JOINERS_TALKERS.values().forEach(entry -> entry[1]=1);
            System.out.println("NIGHTCHECK PASS");
        } finally {
            server.getPlayerList().getPlayers().remove(p);
        }
    }
}


