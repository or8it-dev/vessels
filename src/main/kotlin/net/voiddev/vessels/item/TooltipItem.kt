package net.voiddev.vessels.item

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag

/** A plain item whose only behaviour is a one-line tooltip (lang key `<translationKey>.tooltip`). */
class TooltipItem(properties: Item.Properties, private val color: ChatFormatting = ChatFormatting.GRAY) : Item(properties) {
    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip.add(Component.translatable(descriptionId + ".tooltip").withStyle(color))
    }
}
