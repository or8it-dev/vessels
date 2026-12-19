package net.voiddev.vessels.power

import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerPlayer
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.TagKey
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.VesselsConfig
import net.voiddev.vessels.core.Mods
import net.voiddev.vessels.core.Vessel
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.world.EarthWalls

object EarthVessel : Vessel(VesselType.EARTH) {
    override val pros = listOf(
        "Create an impenetrable wall for 30 seconds that pushes people away (Ability)",
        "Auto smelting for ores",
        "Plus 2 hearts",
    )
    override val cons = listOf(
        "Slightly slower",
        "Can't swim fast",
        "Can't use wind charges",
    )
    override val cooldownTicks get() = VesselsConfig.ticks(VesselsConfig.EARTH_COOLDOWN)

    override fun onApply(player: ServerPlayer) {
        Mods.set(player, Attributes.MAX_HEALTH, "earth_health", 4.0, Operation.ADD_VALUE)
        Mods.set(player, Attributes.MOVEMENT_SPEED, "earth_speed", -0.10, Operation.ADD_MULTIPLIED_TOTAL)
    }

    override fun onAbility(player: ServerPlayer): Boolean = EarthWalls.cast(player)

    override fun tick(player: ServerPlayer, tickCount: Int) {
        // Can't swim fast: swimming needs sprinting, so take sprinting away.
        if (player.isSwimming) player.isSprinting = false
        if ((tickCount + player.id) % 20 == 0) ambient(player, ParticleTypes.HAPPY_VILLAGER, count = 1, spread = 0.5)
    }

    // ---- events (wired up in Events.kt) ------------------------------------------------------------------------

    private val ORES: TagKey<net.minecraft.world.level.block.Block> =
        TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("c", "ores"))

    /** Auto smelting: ores drop ingots instead of raw materials. Called from the Block.getDrops mixin. */
    fun smelt(drops: List<ItemStack>, state: BlockState, breaker: Entity?): List<ItemStack> {
        val player = breaker as? ServerPlayer ?: return drops
        if (!VesselManager.isVessel(player, VesselType.EARTH)) return drops
        val isOre = state.`is`(Blocks.ANCIENT_DEBRIS) || state.`is`(ORES)
        if (!isOre) return drops
        return drops.map { stack ->
            val result = when {
                stack.`is`(Items.RAW_IRON) -> Items.IRON_INGOT
                stack.`is`(Items.RAW_GOLD) -> Items.GOLD_INGOT
                stack.`is`(Items.RAW_COPPER) -> Items.COPPER_INGOT
                stack.`is`(Items.ANCIENT_DEBRIS) -> Items.NETHERITE_SCRAP
                else -> null
            }
            if (result == null) stack else {
                val bonus = if (player.random.nextDouble() * 100.0 < SkillEffects.value(player, "earth.ore_bonus")) 1 else 0
                ItemStack(result, stack.count + bonus)
            }
        }
    }

    /** True when this player may not use a Wind Charge (Earth cannot). */
    fun deniesWindCharge(player: net.minecraft.world.entity.player.Player, stack: ItemStack): Boolean =
        stack.`is`(Items.WIND_CHARGE) && player is ServerPlayer && VesselManager.isVessel(player, VesselType.EARTH)
}
