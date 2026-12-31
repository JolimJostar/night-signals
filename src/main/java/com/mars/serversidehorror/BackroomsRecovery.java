package com.mars.serversidehorror;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/** Per-player recovery survives a session stop. It never borrows a player's scoreboard tags. */
public final class BackroomsRecovery {
    public interface Owner {
        BackroomsRecovery nightSignalsRecovery();
    }

    static final String RETURN = "serversidehorror.backrooms_return";
    static final String RESPAWN = "serversidehorror.backrooms_respawn";
    private boolean returning;
    private boolean respawn;

    public static BackroomsRecovery of(ServerPlayer player) {
        return ((Owner) player).nightSignalsRecovery();
    }

    public static boolean temporary(MinecraftServer server, LevelData.RespawnData spawn) {
        return Backrooms.inside(server.getLevel(spawn.dimension()));
    }

    public boolean awaitingRespawn() { return respawn; }

    public void load(ValueInput in) {
        returning = in.getBooleanOr(RETURN, false);
        respawn = returning && in.getBooleanOr(RESPAWN, false);
    }

    // Only change the serialized copy. A vanilla server must be able to load the player even if
    // the visit disappears between an autosave and the next login.
    public void saveOutside(ServerPlayer player, ValueOutput out) {
        if (!Backrooms.inside(player.level())) return;
        var server = player.level().getServer();
        var origin = BackroomsReturns.of(player).get(player);
        boolean home = !respawn && origin != null && origin.dimension() == Level.OVERWORLD
                && TravelSafety.canSave(server.overworld(), origin.pos(), player.getAbilities().flying);
        var spawn = server.getRespawnData();
        var world = home ? server.overworld() : server.findRespawnDimension();
        var position = home ? origin.pos() : Vec3.atBottomCenterOf(spawn.pos());
        out.putString("Dimension", world.dimension().identifier().toString());
        out.putBoolean(RETURN, true);
        if (!home) out.putBoolean(RESPAWN, true);
        out.store("Pos", Vec3.CODEC, position);
        out.store("Motion", Vec3.CODEC, Vec3.ZERO);
        out.putFloat("fall_distance", 0);
        out.discard("RootVehicle");
    }

    public void joined(ServerPlayer player) {
        if (!returning) return;
        returning = false;
        var data = BackroomsReturns.of(player);
        var saved = data.get(player);
        if (respawn || saved == null || saved.dimension() != Level.OVERWORLD
                || !TravelSafety.clear(player.level(), player.position(), player.getAbilities().flying))
            Backrooms.respawn(player);
        respawn = false;
        data.set(player, null);
    }

    public boolean interceptDeath(ServerPlayer player) {
        if (!Backrooms.inside(player.level())) return false;
        respawn = true;
        player.setHealth(player.getMaxHealth());
        player.clearFire();
        player.setAirSupply(player.getMaxAirSupply());
        player.setTicksFrozen(0);
        TravelSafety.stopMotion(player);
        return true;
    }

    // Run outside damage processing and before level ticks, even when new trips are disabled.
    public void recover(ServerPlayer player) {
        var level = player.level();
        if (!Backrooms.inside(level)) {
            respawn = false;
            return;
        }
        int bottom = level.getMinY();
        if (!respawn && player.getY() >= bottom && player.getY() < bottom + BackroomsGenerator.BEDROCK_LAYERS) return;
        if (player.isSleeping()) player.stopSleepInBed(true, true);
        player.stopRiding();
        player.ejectPassengers();
        if (respawn) {
            player.removeAllEffects();
            player.setHealth(player.getMaxHealth());
            player.getFoodData().setFoodLevel(20);
            player.clearFire();
        } else {
            var origin = BackroomsReturns.of(player).get(player);
            if (origin != null && origin.dimension() == Level.OVERWORLD && Backrooms.leave(player) == null) return;
        }
        if (Backrooms.respawn(player) == null || Backrooms.escape(player) == null) respawn = false;
    }
}
