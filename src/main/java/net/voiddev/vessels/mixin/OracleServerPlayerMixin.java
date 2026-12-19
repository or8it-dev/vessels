package net.voiddev.vessels.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.voiddev.vessels.core.Oracle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The tab list shows the Oracle name too. */
@Mixin(ServerPlayer.class)
public abstract class OracleServerPlayerMixin {
    @Inject(method = "getTabListDisplayName", at = @At("HEAD"), cancellable = true)
    private void vessels$oracleTab(CallbackInfoReturnable<Component> cir) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (Oracle.isActive(self.getUUID())) {
            cir.setReturnValue(Oracle.name());
        }
    }

    /** Kill someone while invisible and your name in the death message is obfuscated. */
    @Inject(method = "die", at = @At("HEAD"))
    private void vessels$hideKillerStart(net.minecraft.world.damagesource.DamageSource source, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (source.getEntity() instanceof net.minecraft.world.entity.player.Player killer
                && killer.hasEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY)) {
            Oracle.hideKiller(killer.getUUID());
        }
    }

    @Inject(method = "die", at = @At("RETURN"))
    private void vessels$hideKillerEnd(net.minecraft.world.damagesource.DamageSource source, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        Oracle.hideKiller(null);
    }
}
