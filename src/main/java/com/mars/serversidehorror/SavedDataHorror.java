package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
            Codec.STRING.listOf().optionalFieldOf("player_messages", List.of()).forGetter(SavedDataHorror::getPlayerMessages),
            Codec.BOOL.optionalFieldOf("long_night", false).forGetter(SavedDataHorror::getLongNight),
            Codec.unboundedMap(Codec.STRING, ScareCycle.CODEC).optionalFieldOf("jumpscare_cycles", Map.of())
                    .forGetter(data -> data.cycles),
            Codec.LONG.optionalFieldOf("night_start", -1L).forGetter(SavedDataHorror::nightStart),
            Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("door_ready_at", Map.of())
                    .forGetter(data -> data.doors),
            Codec.unboundedMap(Codec.STRING, GlobalPos.CODEC).optionalFieldOf("mimic_returns", Map.of())
                    .forGetter(data -> data.mimicReturns)
    ).apply(instance, SavedDataHorror::new));
    public static final SavedDataType<SavedDataHorror> TYPE = ModSavedData.type(
            Constants.SAVED_DATA_HORROR,
            SavedDataHorror::new, CODEC);

    private final List<String> messages;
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

    private boolean longNight;
    private long nightStart;
    long nightStart() { return nightStart; }
    void setNightStart(long value) { nightStart = value; setDirty(); }

    public SavedDataHorror() { this(List.of(), false, Map.of(), -1L, Map.of(), Map.of()); }
    private SavedDataHorror(List<String> messages, boolean longNight, Map<String, ScareCycle> cycles, long nightStart, Map<String,Long> doors,
                            Map<String, GlobalPos> mimicReturns) {
        this.mimicReturns = new HashMap<>(mimicReturns);
        this.messages = new ArrayList<>(messages);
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
    public void addMessage(String message) {
        if (messages.contains(message)) return;
        int overflow = messages.size() - Settings.current().privacy.historyLimit() + 1;
        if (overflow > 0) messages.subList(0, overflow).clear();
        messages.add(message);
        setDirty();
    }
    public void setPlayerMessages(List<String> value) {
        var copy = List.copyOf(value);
        messages.clear();
        messages.addAll(copy);
        setDirty();
    }
    public List<String> getPlayerMessages() { return java.util.Collections.unmodifiableList(messages); }
    public boolean getLongNight() { return longNight; }
    public void setLongNight(boolean value) {
        if (longNight != value) {
            longNight = value;
            setDirty();
        }
    }
}
