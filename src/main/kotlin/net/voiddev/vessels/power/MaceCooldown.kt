package net.voiddev.vessels.power

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.Items
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.VesselsConfig

/** Every player's mace goes on cooldown after a swing, and cannot be swung while it is on cooldown. */
object MaceCooldown {
    /** Returns FAIL to cancel the swing, PASS to let it through. */
    fun onAttack(player: Player): InteractionResult {
        if (player !is ServerPlayer) return InteractionResult.PASS
        if (!player.mainHandItem.`is`(Items.MACE)) return InteractionResult.PASS
        val cooldowns = player.cooldowns
        if (cooldowns.isOnCooldown(Items.MACE)) {
            val left = cooldowns.getCooldownPercent(Items.MACE, 0f) * VesselsConfig.MACE_COOLDOWN.get()
            player.displayClientMessage(
                Component.translatable("vessels.mace_cooldown", "%.1f".format(left)).withStyle(ChatFormatting.RED), true
            )
            return InteractionResult.FAIL
        }
        val less = (SkillEffects.value(player, "any.mace_cooldown") / 100.0).coerceIn(0.0, 0.95)
        cooldowns.addCooldown(Items.MACE, (VesselsConfig.ticks(VesselsConfig.MACE_COOLDOWN) * (1.0 - less)).toInt().coerceAtLeast(1))
        return InteractionResult.PASS
    }
}
