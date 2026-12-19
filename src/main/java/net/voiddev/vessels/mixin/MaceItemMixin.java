package net.voiddev.vessels.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.MaceItem;
import net.voiddev.vessels.Events;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla never allows a mace smash while gliding with an elytra; a Light skill lifts that. */
@Mixin(MaceItem.class)
public abstract class MaceItemMixin {
    @Inject(method = "canSmashAttack", at = @At("HEAD"), cancellable = true)
    private static void vessels$glideSmash(LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (Events.canGlideSmash(entity)) cir.setReturnValue(true);
    }
}
