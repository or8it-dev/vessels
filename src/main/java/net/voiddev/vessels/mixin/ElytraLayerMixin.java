package net.voiddev.vessels.mixin;

import net.minecraft.client.renderer.entity.layers.ElytraLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.voiddev.vessels.power.LightVessel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the Light vessel's Blessed Wings with their own texture instead of the vanilla elytra. */
@Mixin(ElytraLayer.class)
public abstract class ElytraLayerMixin {
    @Unique
    private static final ResourceLocation VESSELS$WINGS =
        ResourceLocation.fromNamespaceAndPath("vessels", "textures/entity/blessed_wings.png");

    @Unique
    private static final ThreadLocal<LivingEntity> VESSELS$ENTITY = new ThreadLocal<>();

    private static final String RENDER =
        "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V";

    @Inject(method = RENDER, at = @At("HEAD"))
    private void vessels$begin(com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource buffer,
                               int light, LivingEntity entity, float a, float b, float c, float d, float e, float f, CallbackInfo ci) {
        VESSELS$ENTITY.set(entity);
    }

    @Inject(method = RENDER, at = @At("RETURN"))
    private void vessels$end(com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.MultiBufferSource buffer,
                             int light, LivingEntity entity, float a, float b, float c, float d, float e, float f, CallbackInfo ci) {
        VESSELS$ENTITY.remove();
    }

    @ModifyArg(
        method = RENDER,
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/RenderType;armorCutoutNoCull(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/client/renderer/RenderType;"
        ),
        index = 0
    )
    private ResourceLocation vessels$texture(ResourceLocation original) {
        LivingEntity entity = VESSELS$ENTITY.get();
        if (entity != null && (LightVessel.INSTANCE.isWings(entity.getItemBySlot(EquipmentSlot.CHEST)) || net.voiddev.vessels.client.WingsClient.virtual(entity))) return VESSELS$WINGS;
        return original;
    }

    /** The layer only draws when the chest item "is" Items.ELYTRA; let our wings count too. */
    @Redirect(
        method = RENDER,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;is(Lnet/minecraft/world/item/Item;)Z")
    )
    private boolean vessels$isElytra(ItemStack stack, Item item) {
        if (stack.is(item) || LightVessel.INSTANCE.isWings(stack)) return true;
        LivingEntity entity = VESSELS$ENTITY.get();
        return entity != null && net.voiddev.vessels.client.WingsClient.virtual(entity);
    }
}
