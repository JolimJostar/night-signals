package com.mars.serversidehorror.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mars.serversidehorror.EventCatalog;
import java.util.function.UnaryOperator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SignBlockEntity.class)
public abstract class SignTextMixin {
    // Only an accepted player edit reaches updateText. Keep the previous side local to the call.
    @WrapOperation(method = "updateSignText", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/level/block/entity/SignBlockEntity;updateText(Ljava/util/function/UnaryOperator;Lnet/minecraft/world/level/block/entity/SignTextSlot;)Z"))
    private boolean nightSignalsEdit(SignBlockEntity sign, UnaryOperator<SignText> edit, SignTextSlot side,
                                     Operation<Boolean> original, @Local(argsOnly = true) Player player) {
        var before = sign.getText(side);
        boolean updated = original.call(sign, edit, side);
        if (updated && player instanceof ServerPlayer author)
            EventCatalog.signEdited(author, before, sign.getText(side), sign.getLevel() == author.level());
        return updated;
    }
}
