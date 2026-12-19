package net.voiddev.vessels.mixin;

import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.HitResult;
import net.voiddev.vessels.Events;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Flame vessels are weakened by splash water bottles. */
@Mixin(ThrownPotion.class)
public abstract class ThrownPotionMixin {
    @Inject(method = "onHit", at = @At("HEAD"))
    private void vessels$potionHit(HitResult result, CallbackInfo ci) {
        Events.onPotionHit((ThrownPotion) (Object) this);
    }
}
