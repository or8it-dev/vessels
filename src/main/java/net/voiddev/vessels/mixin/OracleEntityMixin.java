package net.voiddev.vessels.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.voiddev.vessels.core.Oracle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Name tags, chat and death messages show the Oracle name for a player who is in Oracle mode. */
@Mixin(Player.class)
public abstract class OracleEntityMixin {
    @Inject(method = "getName", at = @At("HEAD"), cancellable = true)
    private void vessels$oracleName(CallbackInfoReturnable<Component> cir) {
        Player self = (Player) (Object) this;
        if (Oracle.isActive(self.getUUID())) {
            cir.setReturnValue(Oracle.name());
        } else if (Oracle.isHiddenKiller(self.getUUID())) {
            // An invisible killer: their name in the death message is scrambled.
            cir.setReturnValue(Component.literal(self.getGameProfile().getName()).withStyle(net.minecraft.ChatFormatting.OBFUSCATED));
        }
    }
}
