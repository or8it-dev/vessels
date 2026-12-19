package net.voiddev.vessels.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.voiddev.vessels.Events;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fabric API has no "effect added" event; Space halves good potions and Light doubles Darkness. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "onEffectAdded", at = @At("TAIL"))
    private void vessels$effectAdded(MobEffectInstance effect, @Nullable Entity source, CallbackInfo ci) {
        Events.onEffectAdded((LivingEntity) (Object) this, effect, source);
    }
}
