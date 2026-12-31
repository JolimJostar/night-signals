package com.mars.serversidehorror;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Store the last successful entry in this save, independently of /horror back and reconnects. */
final class BackroomsReturns extends SavedData {
    record Origin(ResourceKey<Level> dimension, Vec3 pos, float yaw, float pitch) {
        static final Codec<Origin> CODEC = RecordCodecBuilder.create(i -> i.group(
                Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(Origin::dimension),
                Vec3.CODEC.fieldOf("position").forGetter(Origin::pos),
                Codec.FLOAT.fieldOf("yaw").forGetter(Origin::yaw),
                Codec.FLOAT.fieldOf("pitch").forGetter(Origin::pitch)
        ).apply(i, Origin::new));

        Origin(ServerPlayer player) {
            this(player.level().dimension(), player.position(), player.getYRot(), player.getXRot());
        }
    }

    static final Codec<BackroomsReturns> CODEC = Codec.unboundedMap(Codec.STRING, Origin.CODEC)
            .xmap(BackroomsReturns::new, data -> data.origins);
    static final SavedDataType<BackroomsReturns> TYPE = ModSavedData.type(
            "backrooms_returns",
            () -> new BackroomsReturns(Map.of()), CODEC);

    private final Map<String, Origin> origins;

    private BackroomsReturns(Map<String, Origin> origins) {
        this.origins = new HashMap<>(origins);
    }

    static BackroomsReturns of(ServerPlayer player) {
        return player.level().getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    Origin get(ServerPlayer player) {
        return origins.get(player.getStringUUID());
    }

    void set(ServerPlayer player, Origin origin) {
        var id = player.getStringUUID();
        var previous = origin == null ? origins.remove(id) : origins.put(id, origin);
        if (!Objects.equals(previous, origin)) setDirty();
    }
}
