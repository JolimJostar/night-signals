package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import java.util.ArrayList;
import java.util.List;

public final class SavedDataHorror extends SavedData {
    public static final Codec<SavedDataHorror> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.listOf().optionalFieldOf("player_messages", List.of()).forGetter(SavedDataHorror::getPlayerMessages),
            Codec.BOOL.optionalFieldOf("long_night", false).forGetter(SavedDataHorror::getLongNight)
    ).apply(instance, SavedDataHorror::new));
    public static final SavedDataType<SavedDataHorror> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(Constants.MOD_ID, Constants.SAVED_DATA_HORROR),
            SavedDataHorror::new, CODEC, null);

    private final List<String> messages;
    private boolean longNight;

    public SavedDataHorror() { this(List.of(), false); }
    private SavedDataHorror(List<String> messages, boolean longNight) {
        this.messages = new ArrayList<>(messages);
        this.longNight = longNight;
    }
    public void addMessage(String message) {
        if (messages.contains(message)) return;
        messages.add(message);
        setDirty();
    }
    public void setPlayerMessages(List<String> value) {
        messages.clear();
        messages.addAll(value);
        setDirty();
    }
    public List<String> getPlayerMessages() { return messages; }
    public boolean getLongNight() { return longNight; }
    public void setLongNight(boolean value) {
        if (longNight != value) {
            longNight = value;
            setDirty();
        }
    }
}
