package net.voiddev.vessels.mixin;

import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.phys.HitResult;
import net.voiddev.vessels.Events;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Space blink effect when an ender pearl lands. */
@Mixin(ThrownEnderpearl.class)
public abstract class ThrownEnderpearlMixin {
    @Inject(method = "onHit", at = @At("HEAD"))
    private void vessels$pearlHit(HitResult result, CallbackInfo ci) {
        Events.onPearlHit((ThrownEnderpearl) (Object) this);
    }
}
