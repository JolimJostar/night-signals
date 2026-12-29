package com.mars.serversidehorror.mixin;

import net.minecraft.server.level.ServerPlayer;
import com.mars.serversidehorror.PlayerEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

import static com.mars.serversidehorror.CommonClass.*;
import static com.mars.serversidehorror.CommonClass.playScarySound;
import static com.mars.serversidehorror.ServersideHorrorConfig.*;

@Mixin(ServerPlayer.class)
public class ServerPlayerMixin {
    @Unique
    private double lastX, lastY, lastZ, lastLastX, lastLastY, lastLastZ;

    @Inject(method = "tick", at = @At("TAIL"))
    private void tick(CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer)(Object)this;

        if (!self.isAlive() || self.hasDisconnected()) return;
        var events = PlayerEvents.of(self);
        if(isGracePeriodUp(self.level())) {
            events.rollVisitors();
            if(herobrine_starer_enable && chanceOneIn(herobrine_starer_chance))
                spawnFakePlayer(self, "MarsThePlanet_", 40, true);

            if(starer_enable && chanceOneIn(starer_chance) && !starer_list.isEmpty()){
                String fakeName = starer_list.get(safeRandomRange(starer_list.size()));
                spawnFakePlayer(self, fakeName, 40, false);
            }

            if(random_starer_enable && chanceOneIn(random_starer_chance)){
                List<String> seenPlayers = getSeenPlayers(self.level().getServer());
                if (!seenPlayers.isEmpty()) {
                    String starersName = seenPlayers.get(safeRandomRange(seenPlayers.size()));
                    spawnFakePlayer(self, starersName, 40, false);
                }
            }

            if(jumpscare_enable && chanceOneIn(jumpscare_chance))
                events.jumpscare = true;

            if(break_torches_enable && chanceOneIn(break_torches_chance))
                breakTorches(self, 10, 30);

            if(replace_torches_enable && chanceOneIn(replace_torches_chance))
                replaceTorches(self, 30, 60);

            if(random_lightning_enable && chanceOneIn(random_lightning_chance))
                events.lightning = true;

            if(fake_mining_enable && chanceOneIn(fake_mining_chance))
                fakeMining(self);

            if(fake_steps_enable && chanceOneIn(fake_steps_chance))
                fakeSteps(self);

            if(setting_up_new_traps_enable && chanceOneIn(setting_up_new_traps_chance))
                placeSmallTrap(self);

            if(removing_leaves_enable && chanceOneIn(removing_leaves_chance))
                removeLeaves(self, 100, 30);

            if(random_signs_enable && chanceOneIn(random_signs_chance))
                placeSign(self, 30, 10);

            if(heads_from_list_enable && chanceOneIn(heads_from_list_chance) && !heads_from_list_list.isEmpty())
                placeHead(self, heads_from_list_list.get(safeRandomRange(heads_from_list_list.size())), 30, 10);

            if(scary_sound_enable && chanceOneIn(scary_sound_chance))
                playScarySound(self, 16);

            if(random_heads_enable && chanceOneIn(random_heads_chance)) {
                List<String> playerNames = getSeenPlayers(self.level().getServer());
                if (!playerNames.isEmpty())
                    placeHead(self, playerNames.get(safeRandomRange(playerNames.size())), 30, 10);
            }
        }

        if(events.lightning && hitPlayerLightning(self))
            events.lightning = false;

        // checking if the players is not moving so they could be jump scared
        double x = self.getX();
        double y = self.getY();
        double z = self.getZ();

        if (x - lastX == 0.0 && y - lastY == 0.0 && z - lastZ == 0.0 && lastLastX - lastX == 0.0 && lastLastY - lastY == 0.0 && lastLastZ - lastZ == 0.0) {
            if (events.jumpscare){
                particleJumpScare(self);
                events.jumpscare = false;
            }
        }

        lastLastX = lastX;
        lastLastY = lastY;
        lastLastZ = lastZ;
        lastX = x;
        lastY = y;
        lastZ = z;
    }

    @Inject(method = "stopSleepInBed", at = @At("TAIL"))
    private void stopSleepInBed(boolean wakeImmediately, boolean updateLevelForSleepingPlayers, CallbackInfo ci) {
        if(wakeImmediately || !burn_down_house_enable || !chanceOneIn(burn_down_house_chance_per_wake_up)) return;
        ServerPlayer self = (ServerPlayer)(Object)this;
        startFire(self, 8);
        spawnFakePlayer(self, "MarsThePlanet_", 20, true);
    }
}
