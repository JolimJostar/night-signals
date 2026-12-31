package com.mars.serversidehorror.mixin;

import com.mars.serversidehorror.SignHistory;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SignBlockEntity.class)
public abstract class SignTextMixin {
    @Unique private SignText nightSignalsPrevious;

    // Only the accepted branch reaches updateText. Programmatic setText never enters this method.
    @Inject(method = "updateSignText", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/entity/SignBlockEntity;updateText(Ljava/util/function/UnaryOperator;Lnet/minecraft/world/level/block/entity/SignTextSlot;)Z"))
    private void nightSignalsBefore(Player player, SignTextSlot side, List<FilteredText> lines, CallbackInfo ci) {
        nightSignalsPrevious = ((SignBlockEntity)(Object)this).getText(side);
    }

    @Inject(method = "updateSignText", at = @At("RETURN"))
    private void nightSignalsAfter(Player player, SignTextSlot side, List<FilteredText> lines, CallbackInfo ci) {
        var before = nightSignalsPrevious;
        nightSignalsPrevious = null;
        if (before != null && player instanceof ServerPlayer author) {
            var sign = (SignBlockEntity)(Object)this;
            var after = sign.getText(side);
            SignHistory.edited(author, before, after);
            if (sign.getLevel() == author.level())
                com.mars.serversidehorror.BackroomsArchive.edited(author, before, after);
        }
    }
}
