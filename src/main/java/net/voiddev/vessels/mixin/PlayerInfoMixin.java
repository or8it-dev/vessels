package net.voiddev.vessels.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.PlayerSkin;
import net.voiddev.vessels.client.OracleClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player in Oracle mode uses the skin file sent by the server. */
@Mixin(PlayerInfo.class)
public abstract class PlayerInfoMixin {
    @Shadow public abstract GameProfile getProfile();

    @Inject(method = "getSkin", at = @At("HEAD"), cancellable = true)
    private void vessels$oracleSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin skin = OracleClient.skinFor(getProfile().getId());
        if (skin != null) {
            cir.setReturnValue(skin);
        }
    }
}
