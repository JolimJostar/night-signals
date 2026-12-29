package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Keep the original namespaced files. Each mod codec owns its payload and migration defaults. */
final class ModSavedData {
    static <T extends SavedData> SavedDataType<T> type(String path, Supplier<T> create, Codec<T> codec) {
        // 26.3 calls type.update unconditionally on disk reads, even at the same DataVersion.
        // Use the vanilla saved-data type for arbitrary NBT. This does not register a /data storage key.
        return new SavedDataType<>(Identifier.fromNamespaceAndPath(Constants.MOD_ID, path), create, codec,
                DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    }
}
