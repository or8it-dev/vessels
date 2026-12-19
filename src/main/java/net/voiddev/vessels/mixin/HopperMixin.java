package net.voiddev.vessels.mixin;

import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.voiddev.vessels.item.DeityWeaponItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hoppers can't suck up deity weapons lying on the ground. */
@Mixin(HopperBlockEntity.class)
public abstract class HopperMixin {
    @Inject(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/entity/item/ItemEntity;)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private static void vessels$noWeaponSuck(Container container, ItemEntity itemEntity, CallbackInfoReturnable<Boolean> cir) {
        if (itemEntity.getItem().getItem() instanceof DeityWeaponItem) cir.setReturnValue(false);
    }
}
