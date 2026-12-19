package net.voiddev.vessels.item

import net.fabricmc.fabric.api.entity.event.v1.FabricElytraItem
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Equipable
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level

/**
 * Light's wings: a real item of our own (not a retextured elytra). Fabric's [FabricElytraItem] makes the game
 * treat it as an elytra for gliding; it never breaks, and is worn in the chest slot.
 */
class BlessedWingsItem(props: Properties) : Item(props), Equipable, FabricElytraItem {
    override fun getEquipmentSlot(): EquipmentSlot = EquipmentSlot.CHEST

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> =
        swapWithEquipmentSlot(this, level, player, hand)

    /** Always able to glide, no durability cost. */
    override fun useCustomElytra(entity: LivingEntity, chestStack: ItemStack, tickElytra: Boolean): Boolean = true
}
