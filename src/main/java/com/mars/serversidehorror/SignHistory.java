package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Accepted personal edits, in order, for the bed sign event. */
final class SignHistory extends SavedData {
    static final SavedDataType<SignHistory> TYPE = ModSavedData.type("sign_history", SignHistory::new,
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, SignMessage.CODEC.codec().listOf())
                    .xmap(SignHistory::new, history -> history.byAuthor));
    private final Map<UUID, List<SignMessage>> byAuthor = new HashMap<>();

    private SignHistory() {}
    private SignHistory(Map<UUID, List<SignMessage>> saved) {
        saved.forEach((id, entries) -> byAuthor.put(id, new ArrayList<>(entries)));
    }

    static SignHistory of(ServerPlayer player) {
        return player.level().getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    List<SignMessage> messages(UUID id) { return byAuthor.getOrDefault(id, List.of()); }

    static void record(ServerPlayer author, SignMessage message) {
        var data = of(author);
        data.byAuthor.computeIfAbsent(author.getUUID(), ignored -> new ArrayList<>()).add(message);
        data.setDirty();
    }
}
