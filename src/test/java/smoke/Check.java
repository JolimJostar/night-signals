package smoke;

import com.mars.serversidehorror.SavedDataHorror;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.Connection;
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
        var listener=new ServerGamePacketListenerImpl(server,connection,p,CommonListenerCookie.createInitial(profile,false));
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
            var bag = new com.mars.serversidehorror.Jumpscares.Rotation();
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
            var preferred = new java.util.HashSet<Integer>();
            for (int i=0;i<5;i++) preferred.add(bag.next());
            verify(preferred.equals(java.util.Set.of(1,3,4,6,7)), "restored default pool");
            run(op,"jumpscare");
            for(int j=1;j<=8;j++) {
                run(op,"jumpscare "+j);
                for(int k=0;k<7;k++) com.mars.serversidehorror.Jumpscares.tick();
            }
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


