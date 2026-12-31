package com.mars.serversidehorror;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import static com.mars.serversidehorror.SettingsCheck.require;
import static com.mars.serversidehorror.EventId.*;
import static com.mars.serversidehorror.EventCause.*;

final class MazeCheck {
    private static final class View extends ServerGamePacketListenerImpl {
        int lights, cracks, clears, parts, removed, sounds, masks, white, black, frames;
        final Set<Integer> displays = new HashSet<>();
        final Map<Integer,net.minecraft.world.phys.Vec3> positions = new HashMap<>();
        double closest = Double.POSITIVE_INFINITY;
        View(ServerPlayer player) {
            super(player.level().getServer(),new Connection(PacketFlow.SERVERBOUND),player,
                    CommonListenerCookie.createInitial(player.getGameProfile(),false));
        }
        @Override public boolean hasClientLoaded() { return true; }
        @Override public void send(Packet<?> packet) {
            if (packet instanceof ClientboundBundlePacket bundle) {
                for (var nested : bundle.subPackets()) {
                    if (nested instanceof ClientboundAddEntityPacket p && p.getType()==EntityTypes.BLOCK_DISPLAY) {
                        require(displays.add(p.getId()),"duplicate display");
                        parts++;
                    }
                    if (nested instanceof ClientboundSetEntityDataPacket p && displays.contains(p.id())) {
                        for (var item : p.packedItems()) if (item.value() instanceof BlockState state) {
                            if (state.is(Blocks.CONCRETE.white())) white++;
                            if (state.is(Blocks.CONCRETE.black())) black++;
                        }
                    }
                    if (nested instanceof ClientboundTeleportEntityPacket p) {
                        require(displays.contains(p.id()),"movement after despawn");
                        frames++;
                        positions.put(p.id(),p.change().position());
                    }
                    if (nested instanceof ClientboundAddEntityPacket p && p.getType()==EntityTypes.TEXT_DISPLAY) {
                        masks++;
                        closest=Math.min(closest, player.getEyePosition().distanceTo(
                                new net.minecraft.world.phys.Vec3(p.getX(),p.getY(),p.getZ())));
                    }
                }
            }
            if (packet instanceof ClientboundBlockUpdatePacket) lights++;
            if (packet instanceof ClientboundBlockDestructionPacket p) {
                if (p.getProgress()<0) clears++; else cracks++;
            }
            if (packet instanceof ClientboundRemoveEntitiesPacket p) {
                for (int id : p.entityIds()) displays.remove(id);
                removed++;
            }
            if (packet instanceof ClientboundSoundPacket) sounds++;
        }
    }

    // Inspect actual display coordinates at the two extremes of a step.
    private static void glide(ServerPlayer player) {
        glide(new Forgotten(player.level()), new double[][]{
            {-.100,2.193,.022}, {.107,2.290,.015}, {.096,2.118,.012}
        });
        glide(new Forgotten(player.level(),Forgotten.Face.IVORY), new double[][]{{-.078,2.193,.022}});
        System.out.println("NIGHTCHECK OK Forgotten Cluster and Ivory, 2.5 blocks, rigid glide and stillness at barriers");
    }

    private static void glide(Forgotten model, double[][] eyes) {
        var ahead=new Vec3(0,0,1);
        var base=new HashMap<Integer,Vec3>();
        var centers=new HashMap<Integer,Double>();
        int[] strips=new int[eyes.length];
        double top=0;
        for (var packet : model.frame(Vec3.ZERO,ahead,ahead,0,false,true).subPackets()) {
            if (packet instanceof ClientboundAddEntityPacket spawn)
                base.put(spawn.getId(),new Vec3(spawn.getX(),spawn.getY(),spawn.getZ()));
            if (packet instanceof ClientboundSetEntityDataPacket meta)
                for (var item : meta.packedItems()) if (item.value() instanceof org.joml.Vector3fc size) {
                    centers.put(meta.id(),base.get(meta.id()).x+size.x()/2);
                    var origin=base.get(meta.id());
                    top=Math.max(top,origin.y+size.y());
                    if (origin.z>.27) {
                        require(Math.abs(origin.z-.275)<1e-6,"eye detached from face");
                        for (int i=0;i<eyes.length;i++) {
                            double[] eye=eyes[i];
                            if (Math.abs(size.y()-eye[2])<1e-6) {
                                require(Math.abs(centers.get(meta.id())-eye[0])+size.x()/2<=4.5*eye[2]+1e-6
                                        && Math.abs(origin.y+size.y()/2-eye[1])<=3.5*eye[2]+1e-6,
                                        "eye outside its ring");
                                strips[i]++;
                            }
                        }
                    }
                }
        }
        for (int n : strips) require(n==19,"incomplete eye "+n);
        require(base.size()==6+19*eyes.length && centers.size()==base.size(),"unexpected silhouette");
        require(Math.abs(top-2.5)<1e-6,"Forgotten height "+top);
        for (int direction : new int[]{-1,0,1}) {
            int legs=0, arms=0;
            var frame=model.frame(Vec3.ZERO,ahead,ahead,direction<0 ? -Math.PI/2 : Math.PI/2,direction==0,false);
            for (var packet : frame.subPackets()) if (packet instanceof ClientboundTeleportEntityPacket move) {
                var start=base.get(move.id());
                var pos=move.change().position();
                require(start.x==pos.x && start.y==pos.y && move.change().xRot()==0,"sideways or vertical drift during glide");
                double offset=0;
                double x=centers.get(move.id());
                if (start.y==0) { legs++; offset=Math.signum(x); }
                else if (Math.abs(x)>.3 && start.y<1.91) { arms++; offset=-Math.signum(x); }
                require(Math.abs(pos.z-start.z-direction*offset*.15)<1e-6,"incorrect limb travel");
            }
            require(legs==2 && arms==2,"missing rigid limbs");
        }
    }

    // Do not turn the camera to track the entity. A stationary player must see it approach.
    private static void arrival(ServerPlayer player) {
        float yaw=player.getYRot(), pitch=player.getXRot();
        int worst=Integer.MAX_VALUE;
        try {
            for(int angle=0;angle<360;angle+=15) {
                player.setYRot(angle);
                player.setXRot(0);
                var shadow=new ShadowPursuit(player);
                int visible=0;
                try {
                    for(int i=0;i<600 && !shadow.tick();i++) {
                        var chest=shadow.feet.add(0,1.5,0);
                        var delta=chest.subtract(player.getEyePosition());
                        if(delta.length()>2 && delta.normalize().dot(player.getLookAngle())>.88
                                && player.level().clip(new ClipContext(player.getEyePosition(),chest,
                                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType()==HitResult.Type.MISS) visible++;
                    }
                    require(shadow.feet.distanceTo(player.position())<1,"failed contact "+angle);
                } finally { shadow.remove(); }
                require(visible>=20,"unseen spawn approach at "+angle+", visible ticks "+visible);
                worst=Math.min(visible,worst);
            }
            System.out.println("NIGHTCHECK OK spawn pursuit 24 fixed views, minimum visible ticks "+worst);
        } finally {
            player.setYRot(yaw);
            player.setXRot(pitch);
        }
    }

    static void run(ServerPlayer a,ServerPlayer b) {
        var world=a.level();
        var before=a.position();
        var oldA=a.connection;
        var oldB=b.connection;
        var view=new View(a);
        var bystander=new View(b);
        var saved=new HashMap<BlockPos,BlockState>();
        var health=a.getHealth();
        try (var config=new TestSettings()) {
            config.set("graceDays",99).set("pacing.backroomsOnly",true).apply();
            for (var area : BackroomsLevel.values()) for (var hazard : List.of(ARCHER,STAGED_ATTACK,MIMIC_DEATH))
                for (var cause : List.of(NATURAL,MANUAL)) require(EventPolicy.blocked(Settings.current(),hazard,
                        cause,area.key.identifier().toString(),Long.MAX_VALUE)!=null,"hazard in "+area);
            var gen=(BackroomsGenerator)world.getChunkSource().getGenerator();
            var routes=new LobbyRoutes(gen.source,2468,LobbyFragments.EMPTY);
            int torches=0,signs=0;
            for(int x=-4;x<4;x++) for(int z=-4;z<4;z++) {
                var marks=routes.marks(x,z);
                require(marks.equals(routes.marks(x,z)),"unstable navigation");
                for (var mark : marks) {
                    if (mark.torch()) torches++; else signs++;
                    require(mark.distance()>0 && mark.facing().getAxis()!=mark.toward().getAxis(),
                            "unreadable route marker");
                }
            }
            require(signs>15 && torches>0,"missing signs or torches "+signs+" "+torches);
            var runtime=EventRuntime.of(a);
            for (var id : List.of(STAGED_ATTACK,ARCHER,MIMIC_DEATH,BEDROCK,DUNGEON))
                for(var cause : List.of(NATURAL,MANUAL)) require(!runtime.request(id,cause).accepted(),"hazard "+id);
            require(EventPolicy.blocked(Settings.current(),STEPS,NATURAL,"minecraft:overworld",Long.MAX_VALUE)!=null,
                    "maze pacing leaked");
            require(runtime.policy(MINING,NATURAL)==null,"young maze disabled");
            runtime.tick();
            require(runtime.maze.grace==1199 && runtime.blocked(STEPS,NATURAL)!=null
                    && runtime.blocked(BACKROOMS,NATURAL)==null,"initial grace or exit veto");
            runtime.maze.grace=0;
            require(runtime.request(MINING,NATURAL).started() && runtime.maze.grace==1200,"hidden miner");
            PlayerEvents.stop(a);
            config.isolate(MIMIC).apply();
            var schedule = EventCatalog.clock(a);
            schedule.due=1;
            schedule.grace=2;
            runtime=EventRuntime.of(a);
            runtime.tick();
            require(!runtime.has(MIMIC),"ordinary scare during grace");
            runtime.tick();
            require(runtime.has(MIMIC) && schedule.grace==1200 && schedule.previous==MIMIC
                    && schedule.due>=1200 && schedule.due<=10800,"scheduled mimic");
            PlayerEvents.stop(a);
            config.isolate(OVERSTAY).apply();
            runtime=EventRuntime.of(a);
            var room=Overstay.KEY.of(a);
            for(int i=0;i<599;i++) runtime.tick();
            require(!runtime.has(OVERSTAY),"early blackout");
            runtime.tick();
            require(runtime.has(OVERSTAY) && view.lights>0 && bystander.lights==0,"private flicker");
            a.snapTo(50.5,2,24.5,0,0);
            for(int i=0;i<199;i++) runtime.tick();
            require(room.age==600 && runtime.has(OVERSTAY),"left early");
            runtime.tick();
            require(room.age==0 && !runtime.has(OVERSTAY),"ten second reset");
            a.snapTo(before.x,before.y,before.z,0,0);
            config.set("events.jumpscare.enabled",true).apply();
            var outcomes=new ArrayList<EventOutcome>();
            runtime.observe(outcomes::add);
            runtime.maze.due=10000;
            for(int i=0;i<1199;i++) runtime.tick();
            require(!room.blackout(),"early blackout");
            runtime.tick();
            require(room.blackout() && !EventCatalog.blackout(b),"blackout scope");
            PlayerEvents.tick();
            var forced=runtime.request(EventCatalog.scare(1),MANUAL);
            require(!forced.started() || view.masks>0 && view.closest>=11.9,"distant manual flash during blackout");
            outcomes.clear();
            require(view.lights>100 && bystander.lights==0,"blackout isolation");
            runtime.maze.grace=1200;
            for(int i=1200;i<2399;i++) {
                PlayerEvents.tick();
                runtime.tick();
            }
            require(room.escalated() && room.shadow==null && outcomes.stream().anyMatch(n ->
                    n.id()==JUMPSCARE && n.phase()==EventOutcome.Phase.STARTED),"accelerated masks");
            require(view.masks>0 && view.closest>=11.9 && bystander.masks==0,"flash range "+view.closest);
            glide(a);
            arrival(a);
            for (var camera : List.of(view,bystander)) {
                require(camera.displays.isEmpty(),"leaked spawn pursuit");
                camera.parts=camera.removed=camera.white=camera.black=camera.sounds=camera.frames=0;
                camera.positions.clear();
            }
            var center=a.blockPosition();
            for(var p : BlockPos.betweenClosed(center.offset(-1,0,-1),center.offset(1,2,1))) {
                if (p.getX()==center.getX() && p.getZ()==center.getZ()) continue;
                saved.put(p.immutable(),world.getBlockState(p));
                world.setBlock(p,Blocks.BEDROCK.defaultBlockState(),Block.UPDATE_NONE);
            }
            runtime.tick();
            require(room.age==2400 && room.shadow!=null && view.parts==6+3*19
                    && view.displays.equals(bystander.displays) && view.sounds>0
                    && view.white==3*7 && bystander.white==view.white && view.black==6 && view.black==bystander.black,
                    "shared arrival "+view.parts+"/"+bystander.parts);
            for(int i=0;i<1500 && room.shadow!=null;i++) runtime.tick();
            require(!room.blackout() && room.shadow==null && !runtime.has(OVERSTAY) && view.cracks>0 && bystander.cracks>0
                    && bystander.clears>0 && bystander.removed>0,"breach and cleanup "+view.cracks);
            require(view.displays.isEmpty() && bystander.displays.isEmpty()
                    && view.frames>view.parts && view.frames==bystander.frames
                    && view.positions.size()==view.parts && view.positions.equals(bystander.positions),
                    "Forgotten pose or cleanup differs by viewer");
            System.out.println("NIGHTCHECK OK Forgotten shared pose, three Cluster eyes, black silhouette and full removal");
            require(a.getHealth()==health && a.level()==world && a.position().equals(before)
                    && saved.keySet().stream().allMatch(p->world.getBlockState(p).is(Blocks.BEDROCK)),
                    "pursuit caused harm");
            for(int i=0;i<1200;i++) runtime.tick();
            require(room.age==0,"missing post-contact rest");
            require(ShadowPursuit.speed(0)==2.5 && ShadowPursuit.speed(300)==4 && ShadowPursuit.speed(600)==5.5
                    && ShadowPursuit.speed(900)==7 && ShadowPursuit.speed(1200)==8,"pursuit ramp");
            var random=RandomSource.create(2468);
            for(int i=0;i<80;i++) {
                var gear=WatcherAppearance.adventurer(random);
                require(gear.profile().properties().isEmpty(),"passing borrowed skin");
                var names=gear.gear().stream().map(pair -> pair.getSecond().getItem().toString()).toList();
                var tool=names.get(names.size()-2);
                var tier=tool.substring(0,tool.indexOf('_'));
                require(names.subList(0,names.size()-1).stream().allMatch(s->s.startsWith(tier+"_"))
                        && names.getLast().endsWith(tool.endsWith("sword") ? "shield" : "torch"),"passing kit "+names);
            }
            System.out.println("NIGHTCHECK OK maze routes "+signs+" signs "+torches+" torches, private blackout, masks, two viewers, harmless bedrock breach and passing gear");
        } finally {
            PlayerEvents.stop(a);
            saved.forEach((p,s)->world.setBlock(p,s,Block.UPDATE_NONE));
            a.connection=oldA;
            b.connection=oldB;
            a.snapTo(before.x,before.y,before.z,0,0);
        }
    }
}
