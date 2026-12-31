package com.mars.serversidehorror;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;

/** Work on a complete plan. No overflow drops, partially granted supplies or edits to existing stack data. */
final class AwayInventory {
    private final List<ItemStack> slots;
    private final int selected;
    private ItemStack offhand;

    AwayInventory(ServerPlayer player) {
        var inventory = player.getInventory();
        slots = new ArrayList<>(inventory.getNonEquipmentItems());
        selected = inventory.getSelectedSlot();
        offhand = player.getOffhandItem();
    }

    boolean shuffle(RandomSource random) {
        var hotbar = new ArrayList<Integer>();
        var bag = new ArrayList<Integer>();
        for (int i = 0; i < slots.size(); i++)
            if (!slots.get(i).isEmpty()) (Inventory.isHotbarSlot(i) ? hotbar : bag).add(i);
        if (!bag.isEmpty() && (hotbar.size() < 2 || random.nextInt(3) == 0)) {
            int target = hotbar.isEmpty() ? selected : hotbar.get(random.nextInt(hotbar.size()));
            Collections.swap(slots, target, bag.get(random.nextInt(bag.size())));
        } else if (hotbar.size() < 2) {
            if (hotbar.isEmpty()) return false;
            int from = hotbar.getFirst();
            Collections.swap(slots, from, (from + 1 + random.nextInt(8)) % 9);
        }
        for (int i = hotbar.size() - 1; i > 0; i--)
            Collections.swap(slots, hotbar.get(i), hotbar.get(random.nextInt(i)));
        return true;
    }

    private static boolean light(ItemStack stack) {
        return stack.getItem() instanceof BlockItem block && block.getBlock().defaultBlockState().getLightEmission() > 0;
    }

    private int find(Predicate<ItemStack> test) {
        if (test.test(slots.get(selected))) return selected;
        for (int i = 0; i < slots.size(); i++) if (test.test(slots.get(i))) return i;
        return -1;
    }

    private void swapHand(int index) { offhand = slots.set(index, offhand); }

    private boolean add(ItemStack extra) {
        for (int i = 0; i < slots.size(); i++) {
            var old = slots.get(i);
            if (!ItemStack.isSameItemSameComponents(old, extra)) continue;
            int amount = Math.min(extra.getCount(), old.getMaxStackSize() - old.getCount());
            if (amount <= 0) continue;
            slots.set(i, old.copyWithCount(old.getCount() + amount));
            extra.shrink(amount);
            if (extra.isEmpty()) return true;
        }
        int empty = find(ItemStack::isEmpty);
        if (empty < 0) return false;
        slots.set(empty, extra);
        return true;
    }

    boolean mining(RandomSource random, boolean bedrock) {
        Predicate<ItemStack> tool = s -> s.is(ItemTags.PICKAXES) || s.is(ItemTags.SWORDS);
        int hand = find(tool);
        if (hand >= 0) Collections.swap(slots, selected, hand);
        else if (tool.test(offhand)) {
            if (bedrock) return false;
            swapHand(selected);
        } else {
            var iron = new ItemStack(random.nextBoolean() ? Items.IRON_PICKAXE : Items.IRON_SWORD);
            int max = iron.getMaxDamage();
            iron.setDamageValue(random.nextInt((max + 3) / 4, max * 60 / 100 + 1));
            var previous = slots.set(selected, iron);
            if (!previous.isEmpty() && !add(previous.copy())) return false;
        }
        if (!light(offhand)) {
            int index = find(AwayInventory::light);
            if (index >= 0) {
                if (!bedrock) swapHand(index);
            } else {
                var torches = new ItemStack(Items.TORCH, random.nextInt(10, 26));
                if (bedrock) {
                    if (!add(torches)) return false;
                } else {
                    if (!offhand.isEmpty() && !add(offhand.copy())) return false;
                    offhand = torches;
                }
            }
        }
        return add(new ItemStack(Items.COBBLESTONE, random.nextInt(32, 55)))
                && add(new ItemStack(random.nextBoolean() ? Items.RAW_IRON : Items.RAW_COPPER, random.nextInt(2, 7)))
                && add(new ItemStack(Items.COAL, random.nextInt(4, 13)));
    }

    void apply(ServerPlayer player) {
        var inventory = player.getInventory();
        for (int i = 0; i < slots.size(); i++)
            if (inventory.getItem(i) != slots.get(i)) inventory.setItem(i, slots.get(i));
        if (offhand != player.getOffhandItem()) inventory.setItem(Inventory.SLOT_OFFHAND, offhand);
        inventory.setChanged();
        player.inventoryMenu.broadcastChanges();
    }
}
