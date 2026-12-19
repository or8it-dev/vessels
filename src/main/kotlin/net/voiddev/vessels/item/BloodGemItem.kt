package net.voiddev.vessels.item

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.UseAnim
import net.minecraft.world.level.Level
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.power.BloodVessel

/**
 * The Blood Gem. Hold use to charge Brimstone (it costs your own health), release to bank the charge,
 * then fire it with a left click. A real item replaces the plugin's retextured nether star.
 */
class BloodGemItem(properties: Item.Properties) : Item(properties) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        // The vessel attachment is not synced to clients, so only the server can check it. The client must start
        // "using" the item too, otherwise it never sends the release packet and the charge never banks.
        if (!level.isClientSide && !VesselManager.isVessel(player, VesselType.BLOOD)) return InteractionResultHolder.fail(stack)
        if (!level.isClientSide) BloodVessel.holdStart[player.uuid] = level.gameTime
        player.startUsingItem(hand)
        return InteractionResultHolder.consume(stack)
    }

    override fun getUseAnimation(stack: ItemStack): UseAnim = UseAnim.BOW

    fun getUseDuration(stack: ItemStack): Int = 72000

    override fun releaseUsing(stack: ItemStack, level: Level, entity: LivingEntity, timeLeft: Int) {
        if (level.isClientSide || entity !is ServerPlayer) return
        // Trust the wall clock (game time) over the item's own counter, and never take the larger of the two.
        val fromItem = getUseDuration(stack) - timeLeft
        val start = BloodVessel.holdStart.remove(entity.uuid)
        val held = if (start != null) minOf(fromItem, (level.gameTime - start).toInt()) else fromItem
        BloodVessel.release(entity, stack, held.coerceAtLeast(0))
    }

    override fun isFoil(stack: ItemStack): Boolean = BloodVessel.storedCharge(stack) > 0

    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip.add(Component.translatable("item.vessels.blood_gem.tooltip").withStyle(ChatFormatting.DARK_RED))
        val charge = BloodVessel.storedCharge(stack)
        if (charge > 0) tooltip.add(Component.translatable("vessels.hud.brimstone", charge / 2.0).withStyle(ChatFormatting.RED))
    }
}
