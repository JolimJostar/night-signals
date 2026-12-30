package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Accepted edits only. Keep vanilla filtering but never copy styles, actions or command components. */
public final class SignHistory extends SavedData {
    record Message(List<String> lines, List<String> filtered) {
        private static final Codec<List<String>> SIDE = Codec.STRING.listOf(SignText.LINES, SignText.LINES);
        static final Codec<Message> CODEC = RecordCodecBuilder.create(i -> i.group(
                SIDE.fieldOf("lines").forGetter(Message::lines),
                SIDE.fieldOf("filtered").forGetter(Message::filtered)
        ).apply(i, Message::new));

        private static List<Component> literal(List<String> lines) {
            return lines.stream().<Component>map(Component::literal).toList();
        }

        SignText text() { return new SignText(literal(lines), literal(filtered), DyeColor.BLACK, false); }
    }

    static final SavedDataType<SignHistory> TYPE = ModSavedData.type("sign_history", SignHistory::new,
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, Message.CODEC.listOf())
                    .xmap(SignHistory::new, history -> history.byAuthor));
    private final Map<UUID, List<Message>> byAuthor = new HashMap<>();

    private SignHistory() {}
    private SignHistory(Map<UUID, List<Message>> saved) {
        saved.forEach((id, entries) -> byAuthor.put(id, new ArrayList<>(entries)));
    }

    static SignHistory of(ServerPlayer player) {
        return player.level().getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    List<Message> messages(UUID id) { return byAuthor.getOrDefault(id, List.of()); }

    public static void edited(ServerPlayer author, SignText before, SignText after) {
        var settings = Settings.current();
        if (!settings.enabled || !settings.privacy.recordSigns() || before == after) return;
        var lines = after.getMessages(false).stream().map(Component::getString).toList();
        if (lines.stream().allMatch(String::isBlank)
                || lines.equals(before.getMessages(false).stream().map(Component::getString).toList())) return;
        var filtered = after.getMessages(true).stream().map(Component::getString).toList();
        var data = of(author);
        data.byAuthor.computeIfAbsent(author.getUUID(), ignored -> new ArrayList<>()).add(new Message(lines, filtered));
        data.setDirty();
    }
}
