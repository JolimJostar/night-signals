package com.mars.serversidehorror;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

import static net.minecraft.world.entity.EquipmentSlot.*;

/** A one-time visual sample. Never send storage, written pages or arbitrary custom data. */
final class WatcherAppearance extends SavedData {
    private static final List<EquipmentSlot> SLOTS = List.of(HEAD,CHEST,LEGS,FEET,MAINHAND,OFFHAND);
    static final Codec<WatcherAppearance> CODEC = ExtraCodecs.AUTHLIB_GAME_PROFILE.listOf()
            .xmap(WatcherAppearance::new, data -> List.copyOf(data.profiles.values()));
    static final SavedDataType<WatcherAppearance> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(Constants.MOD_ID,"watcher_skins"),
            () -> new WatcherAppearance(List.of()), CODEC, null);
    private final Map<UUID,GameProfile> profiles = new HashMap<>();

    WatcherAppearance(List<GameProfile> stored) {
        for (var profile : stored) profiles.put(profile.id(),profile);
    }

    static WatcherAppearance of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    // Keep the texture signature and last known name even after the vanilla name cache expires.
    void remember(GameProfile source) {
        var properties = ImmutableMultimap.<String,com.mojang.authlib.properties.Property>builder()
                .putAll("textures",source.properties().get("textures")).build();
        var saved = new GameProfile(source.id(),source.name(),new PropertyMap(properties));
        if (!saved.equals(profiles.put(saved.id(),saved))) setDirty();
    }

    List<String> knownNames() {
        return profiles.values().stream().map(GameProfile::name).toList();
    }

    Optional<GameProfile> known(String name) {
        return profiles.values().stream().filter(p -> p.name().equalsIgnoreCase(name)).findFirst();
    }

    record Sample(GameProfile profile, List<Pair<EquipmentSlot,ItemStack>> gear) {}

    // The old Herobrine watcher used MarsThePlanet_. Match Floodgate's
    // dot-prefixed names too, without changing anyone's actual profile.
    static boolean excluded(String name) {
        if (name==null) return false;
        if (name.startsWith(".")) name=name.substring(1);
        return "Herobrine".equalsIgnoreCase(name) || "MarsThePlanet_".equalsIgnoreCase(name);
    }

    static Optional<GameProfile> randomSource(Collection<GameProfile> profiles, UUID viewer) {
        var eligible=new ArrayList<GameProfile>();
        GameProfile self=null;
        for (var profile:profiles) {
            if (excluded(profile.name())) continue;
            if (profile.id().equals(viewer)) self=profile;
            else eligible.add(profile);
        }
        if (eligible.isEmpty()) return Optional.ofNullable(self);
        return Optional.of(eligible.get(CommonClass.random.nextInt(eligible.size())));
    }

    Optional<Sample> choose(ServerPlayer viewer, String requested) {
        if (excluded(requested)) return Optional.empty();
        MinecraftServer server = viewer.level().getServer();
        Map<UUID,GameProfile> pool = new LinkedHashMap<>(profiles);
        // Include existing worlds before everyone has had a chance to reconnect.
        for (var name : CommonClass.seenProfiles(server))
            pool.putIfAbsent(name.id(),new GameProfile(name.id(),name.name()));
        Map<UUID,ServerPlayer> online = new HashMap<>();
        for (var player : server.getPlayerList().getPlayers()) {
            online.put(player.getUUID(),player);
            pool.put(player.getUUID(),player.getGameProfile());
        }
        online.put(viewer.getUUID(),viewer);
        pool.put(viewer.getUUID(),viewer.getGameProfile());
        GameProfile source;
        if (requested != null) {
            source = online.values().stream().filter(p -> p.getScoreboardName().equalsIgnoreCase(requested))
                    .map(ServerPlayer::getGameProfile).findFirst().orElseGet(() -> pool.values().stream()
                            .filter(p -> p.name().equalsIgnoreCase(requested)).findFirst().orElse(null));
            if (source == null) return Optional.of(new Sample(CommonClass.fakeProfile(server,requested),List.of()));
        } else {
            var selected=randomSource(pool.values(),viewer.getUUID());
            if (selected.isEmpty()) return Optional.empty();
            source=selected.get();
        }
        var player = online.get(source.id());
        var gear = player == null ? savedGear(server,source.id()) : visible(player::getItemBySlot);
        var properties = source.properties();
        if (player==null && !profiles.containsKey(source.id()))
            properties = CommonClass.fakeProfile(server,source.name()).properties();
        return Optional.of(new Sample(new GameProfile(visualId(source.id()),source.name(),properties),gear));
    }

    // Vanilla Java 26.3 picks one of 18 default skins via floorMod(uuid.hashCode(),18).
    // Preserve that choice while never reusing the source UUID.
    static UUID visualId(UUID source) {
        UUID id;
        do { id = UUID.randomUUID(); }
        while (id.equals(source) || Math.floorMod(id.hashCode(),18)!=Math.floorMod(source.hashCode(),18));
        return id;
    }

    private static List<Pair<EquipmentSlot,ItemStack>> visible(java.util.function.Function<EquipmentSlot,ItemStack> get) {
        List<Pair<EquipmentSlot,ItemStack>> result = new ArrayList<>();
        for (var slot : SLOTS) {
            var source = get.apply(slot);
            if (source.isEmpty()) continue;
            var item = new ItemStack(source.getItem());
            item.copyFrom(DataComponents.ITEM_MODEL,source);
            item.copyFrom(DataComponents.CUSTOM_MODEL_DATA,source);
            item.copyFrom(DataComponents.DYED_COLOR,source);
            item.copyFrom(DataComponents.TRIM,source);
            item.copyFrom(DataComponents.EQUIPPABLE,source);
            item.copyFrom(DataComponents.BANNER_PATTERNS,source);
            item.copyFrom(DataComponents.BASE_COLOR,source);
            item.copyFrom(DataComponents.PROFILE,source);
            item.copyFrom(DataComponents.DAMAGE,source);
            item.copyFrom(DataComponents.POTION_CONTENTS,source);
            if (item.hasFoil()!=source.hasFoil()) item.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE,source.hasFoil());
            result.add(Pair.of(slot,item));
        }
        return result;
    }

    // Only the chosen offline player, once at spawn. Do not instantiate or log in a real player.
    static List<Pair<EquipmentSlot,ItemStack>> savedGear(MinecraftServer server, UUID id) {
        var file = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id+".dat");
        if (!Files.isRegularFile(file)) return List.of();
        try {
            var tag = NbtIo.readCompressed(file,NbtAccounter.create(16L*1024*1024));
            var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var gear = tag.read("equipment",EntityEquipment.CODEC,ops).orElseGet(EntityEquipment::new);
            int selected = tag.getIntOr("SelectedItemSlot",0);
            for (var entry : tag.getListOrEmpty("Inventory")) {
                if (!(entry instanceof CompoundTag stack) || stack.getIntOr("Slot",-1)!=selected) continue;
                ItemStackWithSlot.CODEC.parse(ops,entry).result().ifPresent(s -> gear.set(MAINHAND,s.stack()));
                break;
            }
            return visible(gear::get);
        } catch (IOException | RuntimeException ex) {
            Constants.LOG.warn("Watcher equipment unavailable, using skin only",ex);
            return List.of();
        }
    }
}
