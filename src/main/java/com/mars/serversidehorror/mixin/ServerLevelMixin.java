package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.NaturalEvents;
import com.mars.serversidehorror.EventCatalog;
import com.mars.serversidehorror.Backrooms;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @Inject(method = "addFreshEntity", at = @At("HEAD"), cancellable = true)
    private void nightSignalsBlockLoot(Entity entity, CallbackInfoReturnable<Boolean> result) {
        if ((entity instanceof ItemEntity || entity instanceof ExperienceOrb)
                && Backrooms.breaking((ServerLevel)(Object)this)) result.setReturnValue(false);
    }

    @Inject(method = "gameEvent", at = @At("HEAD"))
    private void nightSignalsStep(Holder<GameEvent> event, Vec3 pos, GameEvent.Context context, CallbackInfo ci) {
        if (event == GameEvent.STEP && context.sourceEntity() instanceof ServerPlayer player)
            EventCatalog.stepped(player);
        if (event==GameEvent.BLOCK_OPEN || event==GameEvent.BLOCK_CLOSE || event==GameEvent.BLOCK_DESTROY) {
            var at=BlockPos.containing(pos);
            EventCatalog.doorChanged((ServerLevel)(Object)this,at);
            if (event==GameEvent.BLOCK_CLOSE && context.sourceEntity() instanceof ServerPlayer player)
                EventCatalog.closedDoor(player,at);
        }
    }

    @Inject(at = @At("HEAD"), method = "tick")
    private void tickServer(BooleanSupplier hasTimeLeft, CallbackInfo info) {
        ServerLevel self = (ServerLevel)(Object)this;
        if (self != self.getServer().overworld()) return;
        NaturalEvents.clock(self);
    }
}
