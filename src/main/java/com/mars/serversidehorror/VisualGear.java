package com.mars.serversidehorror;

import com.mojang.datafixers.util.Pair;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.util.*;

import static net.minecraft.world.entity.EquipmentSlot.*;

/** A one-time visual sample. Never send storage, written pages or arbitrary custom data. */
final class VisualGear {
    private static final List<EquipmentSlot> SLOTS = List.of(HEAD,CHEST,LEGS,FEET,MAINHAND,OFFHAND);

    static List<Pair<EquipmentSlot,ItemStack>> visible(java.util.function.Function<EquipmentSlot,ItemStack> get) {
        List<Pair<EquipmentSlot,ItemStack>> result = new ArrayList<>();
        for (var slot : SLOTS) {
            var source = get.apply(slot);
            if (source.isEmpty()) continue;
            result.add(Pair.of(slot, item(source, true)));
        }
        return result;
    }

    static ItemStack display(ItemStack source) { return item(source, false); }

    private static ItemStack item(ItemStack source, boolean equipped) {
        var item = new ItemStack(source.getItem(), equipped ? 1 : source.getCount());
        item.copyFrom(DataComponents.ITEM_MODEL, source);
        item.copyFrom(DataComponents.CUSTOM_MODEL_DATA, source);
        item.copyFrom(DataComponents.DYED_COLOR, source);
        if (equipped) {
            item.copyFrom(DataComponents.TRIM, source);
            item.copyFrom(DataComponents.EQUIPPABLE, source);
            item.copyFrom(DataComponents.BANNER_PATTERNS, source);
            item.copyFrom(DataComponents.BASE_COLOR, source);
            item.copyFrom(DataComponents.PROFILE, source);
            item.copyFrom(DataComponents.DAMAGE, source);
            item.copyFrom(DataComponents.POTION_CONTENTS, source);
        }
        if (item.hasFoil() != source.hasFoil()) item.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, source.hasFoil());
        return item;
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
            Constants.LOG.warn("Saved equipment unavailable, using skin only",ex);
            return List.of();
        }
    }
}
