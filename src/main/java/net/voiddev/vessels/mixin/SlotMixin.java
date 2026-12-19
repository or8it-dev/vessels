package net.voiddev.vessels.mixin;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.voiddev.vessels.Events;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Bound items (Blood Gem, Blessed Wings) can't be put into chests/hoppers/etc., and the worn wings can't be picked up. */
@Mixin(Slot.class)
public abstract class SlotMixin {
    @Shadow @Final public Container container;

    @Shadow public abstract ItemStack getItem();

    @Inject(method = "mayPlace", at = @At("HEAD"), cancellable = true)
    private void vessels$noStoring(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (!(container instanceof Inventory) && Events.isBound(stack)) cir.setReturnValue(false);
    }

    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void vessels$noWingsPickup(Player player, CallbackInfoReturnable<Boolean> cir) {
        // Deity weapons come out of crafting results / chests only for a vessel of that deity.
        if ((Object) this instanceof net.minecraft.world.inventory.ResultSlot && !Events.canCraft(player, getItem())) {
            cir.setReturnValue(false);
            return;
        }
        if (!(container instanceof Inventory) && !Events.canTake(player, getItem())) {
            cir.setReturnValue(false);
            return;
        }
        if (container instanceof Inventory && net.voiddev.vessels.power.LightVessel.INSTANCE.isWings(getItem())) cir.setReturnValue(false);
    }
}
