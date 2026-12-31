package com.mars.serversidehorror;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** A one-time visual sample. Never send storage, written pages or arbitrary custom data. */
final class WatcherAppearance {
    record Sample(GameProfile profile, List<Pair<EquipmentSlot,ItemStack>> gear) {}

    // An untextured, unrelated UUID lets the client pick one of its built-in skins.
    static Sample adventurer(net.minecraft.util.RandomSource random) {
        var tier = List.of("copper","iron","golden","diamond","netherite").get(random.nextInt(5));
        var gear = new ArrayList<Pair<EquipmentSlot,ItemStack>>();
        boolean pick = random.nextBoolean();
        if (random.nextBoolean()) equip(gear,EquipmentSlot.HEAD,tier+"_helmet");
        equip(gear,EquipmentSlot.CHEST,tier+"_chestplate");
        equip(gear,EquipmentSlot.LEGS,tier+"_leggings");
        equip(gear,EquipmentSlot.FEET,tier+"_boots");
        equip(gear,EquipmentSlot.MAINHAND,tier+(pick ? "_pickaxe" : "_sword"));
        equip(gear,EquipmentSlot.OFFHAND,pick ? "torch" : "shield");
        return new Sample(new GameProfile(UUID.randomUUID(),"Wanderer"),List.copyOf(gear));
    }

    private static void equip(List<Pair<EquipmentSlot,ItemStack>> gear, EquipmentSlot slot, String item) {
        var id = net.minecraft.resources.Identifier.withDefaultNamespace(item);
        gear.add(Pair.of(slot,new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id))));
    }

    // The old Herobrine watcher used MarsThePlanet_. Match Floodgate's
    // dot-prefixed names too, without changing anyone's actual profile.
    static boolean excluded(String name) {
        if (name==null) return false;
        if (name.startsWith(".")) name=name.substring(1);
        return "Herobrine".equalsIgnoreCase(name) || "MarsThePlanet_".equalsIgnoreCase(name);
    }

    static Optional<GameProfile> randomSource(Collection<GameProfile> profiles, UUID viewer, WatcherOptions options, net.minecraft.util.RandomSource random) {
        var eligible=new ArrayList<GameProfile>();
        GameProfile self=null;
        for (var profile:profiles) {
            if (excluded(profile.name()) || options.excludes(profile.name())) continue;
            if (profile.id().equals(viewer)) self=profile;
            else eligible.add(profile);
        }
        if (eligible.isEmpty()) return Optional.ofNullable(self);
        return Optional.of(eligible.get(random.nextInt(eligible.size())));
    }

    static Optional<Sample> choose(ProfileStore store, ServerPlayer viewer, String requested, WatcherOptions options) {
        if (excluded(requested) || options.excludes(requested)) return Optional.empty();
        boolean offline = requested != null || options.randomOffline();
        Map<UUID, GameProfile> profiles = offline && Settings.current().privacy.useRememberedSkins()
                ? store.profiles() : Map.of();
        MinecraftServer server = viewer.level().getServer();
        Map<UUID,GameProfile> pool = new LinkedHashMap<>(profiles);
        // Include existing worlds before everyone has had a chance to reconnect.
        if (offline) for (var name : Profiles.seenProfiles(server))
            pool.putIfAbsent(name.id(),new GameProfile(name.id(),name.name()));
        Map<UUID,ServerPlayer> online = new HashMap<>();
        for (var player : server.getPlayerList().getPlayers()) {
            online.put(player.getUUID(),player);
            if (requested != null || options.randomOnline()) pool.put(player.getUUID(), player.getGameProfile());
            else pool.remove(player.getUUID());
        }
        online.put(viewer.getUUID(),viewer);
        if (requested != null || options.selfFallback()) pool.put(viewer.getUUID(), viewer.getGameProfile());
        else pool.remove(viewer.getUUID());
        GameProfile source;
        if (requested != null) {
            source = online.values().stream().filter(p -> p.getScoreboardName().equalsIgnoreCase(requested))
                    .map(ServerPlayer::getGameProfile).findFirst().orElseGet(() -> pool.values().stream()
                            .filter(p -> p.name().equalsIgnoreCase(requested)).findFirst().orElse(null));
            if (source == null) return Optional.of(new Sample(Profiles.fakeProfile(server,requested),List.of()));
        } else {
            var selected=randomSource(pool.values(), viewer.getUUID(), options, PlayerEvents.random(viewer));
            if (selected.isEmpty()) return Optional.empty();
            source=selected.get();
        }
        var player = online.get(source.id());
        List<Pair<EquipmentSlot, ItemStack>> gear = List.of();
        if (options.copyGear() && (options.copyArmor() || options.copyHands())) {
            if (player != null) gear = VisualGear.visible(player::getItemBySlot);
            else if (Settings.current().privacy.readPlayerFiles()) gear = VisualGear.savedGear(server, source.id());
            if (!options.copyArmor() || !options.copyHands()) {
                gear = gear.stream().filter(pair -> switch (pair.getFirst()) {
                    case MAINHAND, OFFHAND -> options.copyHands();
                    default -> options.copyArmor();
                }).toList();
            }
        }
        var properties = source.properties();
        if (player==null && !profiles.containsKey(source.id()))
            properties = Profiles.fakeProfile(server,source.name()).properties();
        return Optional.of(new Sample(new GameProfile(Profiles.visualId(source.id()),source.name(),properties),gear));
    }
}
