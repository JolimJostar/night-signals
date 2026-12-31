package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Monster;
import java.util.UUID;

public final class SavedDataHorror extends SavedData {
    public record ScareCycle(List<Integer> seen, int previous) {
        public ScareCycle { seen = List.copyOf(seen); }
        public static final ScareCycle EMPTY = new ScareCycle(List.of(), 0);
        private static final Codec<ScareCycle> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.listOf().fieldOf("seen").forGetter(ScareCycle::seen),
                Codec.INT.fieldOf("previous").forGetter(ScareCycle::previous)
        ).apply(instance, ScareCycle::new));
    }

    public static final Codec<SavedDataHorror> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.BOOL.optionalFieldOf("long_night", false).forGetter(SavedDataHorror::getLongNight),
            Codec.unboundedMap(Codec.STRING, ScareCycle.CODEC).optionalFieldOf("jumpscare_cycles", Map.of())
                    .forGetter(data -> data.cycles),
            Codec.LONG.optionalFieldOf("night_start", -1L).forGetter(SavedDataHorror::nightStart),
            Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("door_ready_at", Map.of())
                    .forGetter(data -> data.doors),
            Codec.unboundedMap(Codec.STRING, GlobalPos.CODEC).optionalFieldOf("mimic_returns", Map.of())
                    .forGetter(data -> data.mimicReturns),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("hordes", Map.of())
                    .forGetter(data -> data.hordes)
    ).apply(instance, SavedDataHorror::new));
    public static final SavedDataType<SavedDataHorror> TYPE = ModSavedData.type(
            Constants.SAVED_DATA_HORROR,
            SavedDataHorror::new, CODEC);

    private final Map<String, ScareCycle> cycles;
    private final Map<String, Long> doors;
    private final Map<String, GlobalPos> mimicReturns;
    void markMimicReturn(UUID id, GlobalPos origin) {
        mimicReturns.put(id.toString(), origin);
        setDirty();
    }
    GlobalPos takeMimicReturn(UUID id) {
        var pos = mimicReturns.remove(id.toString());
        if (pos != null) setDirty();
        return pos;
    }

    // One opaque tag per player's life. A released wave can outlive its session and its chunks.
    // Weak keys let natural despawns and chunk unloads go without keeping entities or worlds alive.
    private static final String HORDE = "night_signals.horde.";
    private final Map<String, String> hordes;
    private final Map<String, Set<Monster>> survivors = new HashMap<>();

    private Set<Monster> members(String tag) {
        return survivors.computeIfAbsent(tag, ignored -> java.util.Collections.newSetFromMap(new WeakHashMap<>()));
    }

    boolean enlist(UUID player, Monster mob) {
        var tag = hordes.computeIfAbsent(player.toString(), ignored -> {
            setDirty();
            return HORDE + UUID.randomUUID();
        });
        if (!mob.addTag(tag)) return false;
        members(tag).add(mob);
        return true;
    }

    public boolean resumeHorde(Monster mob) {
        for (var tag : mob.entityTags()) {
            if (!tag.startsWith(HORDE)) continue;
            var group = survivors.get(tag);
            if (group == null) return false;
            group.add(mob);
            return true;
        }
        return true; // No owner tag, so no authority to discard this entity.
    }

    List<Monster> survivors(UUID player) {
        var tag = hordes.get(player.toString());
        if (tag == null) return List.of();
        return members(tag).stream().filter(m -> m.isAlive() && m.entityTags().contains(tag)).toList();
    }

    void clearHorde(UUID player) {
        var tag = hordes.remove(player.toString());
        if (tag == null) return;
        setDirty();
        var group = survivors.remove(tag);
        for (var mob : List.copyOf(group))
            if (mob.isAlive() && mob.entityTags().contains(tag)) Horde.retire(mob, player);
    }

    static void disconnected(ServerPlayer player) {
        var data = player.level().getServer().overworld().getDataStorage().get(TYPE);
        if (data != null && (!player.isAlive() || data.mimicReturns.containsKey(player.getUUID().toString())))
            data.clearHorde(player.getUUID());
    }

    public static void onDeath(ServerPlayer player) {
        var data = player.level().getServer().overworld().getDataStorage().get(TYPE);
        if (data != null) data.clearHorde(player.getUUID());
    }

    private boolean longNight;
    private long nightStart;
    long nightStart() { return nightStart; }
    void setNightStart(long value) { nightStart = value; setDirty(); }

    public SavedDataHorror() { this(false, Map.of(), -1L, Map.of(), Map.of(), Map.of()); }
    private SavedDataHorror(boolean longNight, Map<String, ScareCycle> cycles, long nightStart, Map<String,Long> doors,
                            Map<String, GlobalPos> mimicReturns, Map<String, String> hordes) {
        this.hordes = new HashMap<>(hordes);
        this.hordes.values().forEach(this::members);
        this.mimicReturns = new HashMap<>(mimicReturns);
        this.longNight = longNight;
        this.nightStart = nightStart;
        this.cycles = new HashMap<>(cycles);
        this.doors = new HashMap<>(doors);
    }
    long doorReadyAt(UUID player) { return doors.getOrDefault(player.toString(),0L); }
    void setDoorReadyAt(UUID player,long time) {
        if (time<=0) doors.remove(player.toString());
        else doors.put(player.toString(),time);
        setDirty();
    }
    public ScareCycle cycle(UUID player) {
        return cycles.getOrDefault(player.toString(), ScareCycle.EMPTY);
    }
    public void saveCycle(UUID player, ScareCycle cycle) {
        if (!cycle.equals(cycles.put(player.toString(), cycle))) setDirty();
    }
    public boolean getLongNight() { return longNight; }
    public void setLongNight(boolean value) {
        if (longNight != value) {
            longNight = value;
            setDirty();
        }
    }
}
