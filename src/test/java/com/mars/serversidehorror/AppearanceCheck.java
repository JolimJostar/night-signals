package com.mars.serversidehorror;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.serialization.JsonOps;
import java.nio.file.Files;
import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.level.storage.*;

import static net.minecraft.world.entity.EquipmentSlot.*;

public final class AppearanceCheck {
    private static void check(boolean ok,String label) {
        if (!ok) throw new AssertionError(label);
    }

    public static void run(ServerPlayer viewer,ServerPlayer other,List<Packet<?>> packets) throws Exception {
        var server=viewer.level().getServer();
        var slots=Map.of(HEAD,Items.GOLDEN_HELMET,CHEST,Items.DIAMOND_CHESTPLATE,LEGS,Items.IRON_LEGGINGS,
                FEET,Items.GOLDEN_BOOTS,MAINHAND,Items.DIAMOND_PICKAXE,OFFHAND,Items.TORCH);
        var id=UUID.randomUUID();
        var file=server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id+".dat");
        var old=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
        var property=new Property("textures","example","signature");
        var profile=new GameProfile(id,".PastVisitor",new PropertyMap(ImmutableMultimap.of("textures",property)));
        var past=new ServerPlayer(server,viewer.level(),profile,ClientInformation.createDefault());
        past.getInventory().setSelectedSlot(6);
        try {
            slots.forEach((slot,item)->{
                old.put(slot,other.getItemBySlot(slot));
                var stack=new ItemStack(item);
                stack.set(DataComponents.CUSTOM_NAME,Component.literal("Private label"));
                stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE,true);
                other.setItemSlot(slot,stack);
                past.setItemSlot(slot,stack.copy());
            });
            var pool=WatcherAppearance.of(server);
            var legacy=new GameProfile(UUID.randomUUID(),"MarsThePlanet_");
            var excluded=new GameProfile(UUID.randomUUID(),".hErObRiNe");
            var blocked=List.of(legacy,excluded);
            var saved=new WatcherAppearance(blocked);
            check(WatcherAppearance.randomSource(blocked,legacy.id()).isEmpty(),"skip if even the viewer is excluded");
            check(WatcherAppearance.randomSource(List.of(legacy,excluded,viewer.getGameProfile()),viewer.getUUID())
                    .orElseThrow().id().equals(viewer.getUUID()),"eligible viewer fallback");
            for (int i=0;i<16;i++)
                check(saved.choose(viewer,null).orElseThrow().profile().name().equals(other.getScoreboardName()),
                        "saved excluded appearances cannot displace another player");
            packets.clear();
            for(var name:List.of("Herobrine",".HEROBRINE","marstheplanet_",".MarsThePlanet_")) {
                check(saved.choose(viewer,name).isEmpty(),"named appearance rejected "+name);
                for(boolean hide:List.of(true,false))
                    check(!CommonClass.spawnFakePlayer(viewer,name,14,hide),"no excluded watcher or starer");
            }
            check(packets.isEmpty() && PlayerEvents.of(viewer).watcherCount()==0,"no excluded spawn or profile packets");
            check(!WatcherAppearance.excluded("HerobrineFan"),"similar names remain eligible");
            System.out.println("NIGHTCHECK OK Herobrine exclusions, saved profiles, named requests and viewer fallback");
            var held=viewer.getItemBySlot(OFFHAND);
            try {
                viewer.setItemSlot(OFFHAND,new ItemStack(Items.TORCH));
                packets.clear();
                check(CommonClass.spawnFakePlayer(other,null,14,true),"spawn for adjacent player");
                for (int tick=0;tick<82;tick++) PlayerEvents.tick();
                check(packets.isEmpty(),"co-located viewer receives no packets for another watcher");
            } finally {
                viewer.setItemSlot(OFFHAND,held);
                PlayerEvents.stop(other);
            }
            var sample=pool.choose(viewer,null).orElseThrow();
            check(sample.profile().name().equals(other.getScoreboardName()) &&
                    !sample.profile().id().equals(other.getUUID()),"prefer the other player with fresh UUID");
            check(Math.floorMod(sample.profile().id().hashCode(),18)==Math.floorMod(other.getUUID().hashCode(),18),
                    "default Java skin");
            packets.clear();
            check(CommonClass.spawnFakePlayer(viewer,null,14,true),"random watcher");
            check(packets.isEmpty(),"skin and gear hidden during observation");
            for (int tick=0;tick<80 && packets.isEmpty();tick++) PlayerEvents.tick();
            var spawn=packets.stream().filter(ClientboundAddEntityPacket.class::isInstance)
                    .map(ClientboundAddEntityPacket.class::cast).findFirst().orElseThrow();
            var equipped=packets.stream().filter(ClientboundSetEquipmentPacket.class::isInstance)
                    .map(ClientboundSetEquipmentPacket.class::cast).findFirst().orElseThrow();
            check(equipped.getEntity()==spawn.getId() && equipped.getSlots().size()==6,"equipment on private entity");
            other.setItemSlot(MAINHAND,ItemStack.EMPTY);
            for (var pair:equipped.getSlots()) {
                var item=pair.getSecond();
                check(item.is(slots.get(pair.getFirst())) && item.hasFoil() && !item.has(DataComponents.CUSTOM_NAME),
                        "static visual-only gear "+pair.getFirst());
            }
            PlayerEvents.stop(viewer);
            check(PlayerEvents.of(viewer).watcherCount()==0 && packets.stream()
                    .anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance),"cleanup");
            var isolated=new WatcherAppearance(List.of());
            isolated.remember(profile);
            var encoded=WatcherAppearance.CODEC.encodeStart(JsonOps.INSTANCE,isolated).getOrThrow();
            var restored=WatcherAppearance.CODEC.parse(JsonOps.INSTANCE,encoded).getOrThrow();
            check(restored.choose(viewer,profile.name()).orElseThrow().gear().isEmpty(),"missing player file");
            var out=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,server.registryAccess());
            past.saveWithoutId(out);
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(out.buildResult(),file);
            var offline=restored.choose(viewer,profile.name()).orElseThrow();
            check(offline.profile().properties().get("textures").contains(property) && !offline.profile().id().equals(id),
                    "saved texture and signature");
            check(offline.gear().size()==6 && offline.gear().stream().allMatch(pair ->
                    pair.getSecond().is(slots.get(pair.getFirst()))),"offline equipment including selected slot");
            check(WatcherAppearance.savedGear(server,UUID.randomUUID()).isEmpty(),"missing data");
            System.out.println("NIGHTCHECK watcher appearance PASS");
        } finally {
            old.forEach(other::setItemSlot);
            Files.deleteIfExists(file);
            PlayerEvents.stop(viewer);
            packets.clear();
        }
    }
}
