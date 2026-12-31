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
            var pool=ProfileStore.of(server);
            var options=EventId.WATCHER.options(WatcherOptions.class);
            var excludedProfile=new GameProfile(UUID.randomUUID(),"MarsThePlanet_");
            var excluded=new GameProfile(UUID.randomUUID(),".hErObRiNe");
            var blocked=List.of(excludedProfile,excluded);
            var saved=new ProfileStore(blocked);
            check(WatcherAppearance.randomSource(blocked,excludedProfile.id(), options, PlayerEvents.random(viewer)).isEmpty(),"skip if even the viewer is excluded");
            check(WatcherAppearance.randomSource(List.of(excludedProfile,excluded,viewer.getGameProfile()),viewer.getUUID(), options, PlayerEvents.random(viewer))
                    .orElseThrow().id().equals(viewer.getUUID()),"eligible viewer fallback");
            for (int i=0;i<16;i++)
                check(WatcherAppearance.choose(saved,viewer,null,options).orElseThrow().profile().name().equals(other.getScoreboardName()),
                        "saved excluded appearances cannot displace another player");
            packets.clear();
            for(var name:List.of("Herobrine",".HEROBRINE","marstheplanet_",".MarsThePlanet_")) {
                check(WatcherAppearance.choose(saved,viewer,name,options).isEmpty(),"named appearance rejected "+name);
                for(boolean hide:List.of(true,false))
                    check(!TestEvents.spawnFakePlayer(viewer,name,40,hide),"no excluded watcher or starer");
            }
            check(packets.isEmpty() && TestEvents.watchers(viewer)==0,"no excluded spawn or profile packets");
            check(!WatcherAppearance.excluded("HerobrineFan"),"similar names remain eligible");
            System.out.println("NIGHTCHECK OK Herobrine exclusions, saved profiles, named requests and viewer fallback");
            var held=viewer.getItemBySlot(OFFHAND);
            try {
                viewer.setItemSlot(OFFHAND,new ItemStack(Items.TORCH));
                packets.clear();
                check(TestEvents.spawnFakePlayer(other,null,40,true),"spawn for adjacent player");
                for (int tick=0;tick<82;tick++) PlayerEvents.tick();
                check(packets.isEmpty(),"co-located viewer receives no packets for another watcher");
            } finally {
                viewer.setItemSlot(OFFHAND,held);
                PlayerEvents.stop(other);
            }
            try (var config = new TestSettings()) {
                config.set("events.watcher.tuning.copyHands", false)
                        .set("events.starer.tuning.copyArmor", false)
                        .set("events.copy.tuning.copyGear", false).apply();
                for (var kind : List.of(EventId.WATCHER, EventId.STARER, EventId.COPY)) {
                    var settings = kind.options(WatcherOptions.class);
                    var parts = WatcherAppearance.choose(pool,viewer,other.getScoreboardName(),settings).orElseThrow().gear();
                    var selected = parts.stream().map(pair -> pair.getFirst()).collect(java.util.stream.Collectors.toSet());
                    check(selected.equals(kind == EventId.WATCHER ? Set.of(HEAD,CHEST,LEGS,FEET)
                            : kind == EventId.STARER ? Set.of(MAINHAND,OFFHAND) : Set.of()), "independent gear " + kind);
                }
                config.set("events.watcher.tuning.randomOnline", false).set("events.watcher.tuning.randomOffline", false)
                        .set("events.watcher.tuning.selfFallback", false).apply();
                check(WatcherAppearance.choose(pool,viewer,null,EventId.WATCHER.options(WatcherOptions.class)).isEmpty(),
                        "random appearance sources disabled");
            }
            var sample=WatcherAppearance.choose(pool,viewer,null,options).orElseThrow();
            check(sample.profile().name().equals(other.getScoreboardName()) &&
                    !sample.profile().id().equals(other.getUUID()),"prefer the other player with fresh UUID");
            check(Math.floorMod(sample.profile().id().hashCode(),18)==Math.floorMod(other.getUUID().hashCode(),18),
                    "default Java skin");
            packets.clear();
            check(TestEvents.spawnFakePlayer(viewer,null,40,true),"random watcher");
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
            check(TestEvents.watchers(viewer)==0 && packets.stream()
                    .anyMatch(ClientboundRemoveEntitiesPacket.class::isInstance),"cleanup");
            var isolated=new ProfileStore(List.of());
            isolated.remember(profile);
            check(id.equals(Profiles.playerFileId(file)) && Profiles.playerFileId(file.resolveSibling("0-0-0-0-0.dat")) == null
                    && Profiles.playerFileId(file.resolveSibling(id + ".dat.dat")) == null, "only player data filenames");
            check(isolated.known(".pastvisitor").orElseThrow().id().equals(id), "case-insensitive lookup");
            isolated.remember(new GameProfile(id, "Changed"));
            check(isolated.known(profile.name()).isEmpty() && isolated.known("CHANGED").isPresent(), "forget old name");
            isolated.remember(new GameProfile(id, profile.name()));
            check(isolated.known(profile.name()).orElseThrow().properties().isEmpty(), "clear old texture");
            isolated.remember(profile);
            check(isolated.known(profile.name()).orElseThrow().properties().get("textures").contains(property),
                    "refresh texture without rename");
            var encoded=ProfileStore.CODEC.encodeStart(JsonOps.INSTANCE,isolated).getOrThrow();
            var restored=ProfileStore.CODEC.parse(JsonOps.INSTANCE,encoded).getOrThrow();
            check(WatcherAppearance.choose(restored,viewer,profile.name(),options).orElseThrow().gear().isEmpty(),"missing player file");
            var out=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,server.registryAccess());
            past.saveWithoutId(out);
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(out.buildResult(),file);
            var offline=WatcherAppearance.choose(restored,viewer,profile.name(),options).orElseThrow();
            check(offline.profile().properties().get("textures").contains(property) && !offline.profile().id().equals(id),
                    "saved texture and signature");
            check(offline.gear().size()==6 && offline.gear().stream().allMatch(pair ->
                    pair.getSecond().is(slots.get(pair.getFirst()))),"offline equipment including selected slot");
            check(VisualGear.savedGear(server,UUID.randomUUID()).isEmpty(),"missing data");
            System.out.println("NIGHTCHECK watcher appearance PASS");
        } finally {
            old.forEach(other::setItemSlot);
            Files.deleteIfExists(file);
            PlayerEvents.stop(viewer);
            packets.clear();
        }
    }
}
