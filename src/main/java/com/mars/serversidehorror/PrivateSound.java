package com.mars.serversidehorror;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/** Private cues never go through a world broadcast. */
final class PrivateSound {
    static void sound(ServerPlayer player, BlockPos pos, SoundEvent sound, SoundSource channel,
                      float volume, float pitch) {
        sound(player, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, sound, channel, volume, pitch);
    }

    static void sound(ServerPlayer player, double x, double y, double z, SoundEvent sound,
                      SoundSource channel, float volume, float pitch) {
        if (!Settings.current().capabilities.privateSounds() || volume <= 0) return;
        player.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
                channel, x, y, z, volume, pitch, PlayerEvents.random(player).nextLong()));
    }
}
