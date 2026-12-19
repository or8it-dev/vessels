package net.voiddev.vessels.item

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType

/** Crafted from a Deity's Soul, 4 Vessels and 4 gold. Using it consumes it and rerolls your vessel. */
class DeityRerollItem(properties: Item.Properties) : Item(properties) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (level.isClientSide || player !is ServerPlayer) return InteractionResultHolder.success(stack)

        val current = VesselManager.typeOf(player)
        val next = VesselType.entries.filter { it != current }.random()
        VesselManager.assign(player, next)
        if (!player.abilities.instabuild) stack.shrink(1)
        return InteractionResultHolder.success(stack)
    }

    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip.add(Component.translatable("item.vessels.deity_reroll.tooltip").withStyle(ChatFormatting.GOLD))
    }
}
