package net.voiddev.vessels.power

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.Level
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.entity.Entity
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.VesselsConfig
import net.voiddev.vessels.registry.ModItems
import net.voiddev.vessels.core.EffectRetimer
import net.voiddev.vessels.core.Mods
import net.voiddev.vessels.core.Scheduler
import net.voiddev.vessels.core.Vessel
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.registry.ModParticles
import java.util.UUID

object LightVessel : Vessel(VesselType.LIGHT) {
    override val pros = listOf(
        "Divine Light (Ability)",
        "An extra heart while in sunlight",
        "Permanent elytra wings",
    )
    override val cons = listOf(
        "Hunger 1 in light level 2 or less",
        "Darkness lasts twice as long",
    )
    override val cooldownTicks get() = VesselsConfig.ticks(VesselsConfig.LIGHT_COOLDOWN)

    private const val BEAM_TICKS = 100
    private const val BEAM_HEIGHT = 100.0

    // ---- Vessel ------------------------------------------------------------------------------------------------

    override fun onApply(player: ServerPlayer) {
        ensureWings(player)
        updateSunHeart(player)
    }

    override fun onRemove(player: ServerPlayer) {
        removeWings(player)
    }

    override fun onAbility(player: ServerPlayer): Boolean {
        val level = player.serverLevel()
        val hit = player.pick(40.0, 1f, false)
        val center: Vec3 = if (hit.type == HitResult.Type.BLOCK) {
            val pos = (hit as BlockHitResult).blockPos
            Vec3(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5)
        } else {
            val target = player.eyePosition.add(player.lookAngle.scale(20.0))
            val top = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, BlockPos.containing(target))
            Vec3(top.x + 0.5, top.y.toDouble(), top.z + 0.5)
        }
        val radius = (VesselsConfig.BEAM_RADIUS.get() + SkillEffects.value(player, "light.beam_radius")).coerceAtMost(24.0)
        level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 1.2f, 1.3f)
        ModNetwork.toNear(level, center, FxPayload(FxKind.DIVINE_LIGHT, pos = center, a = radius.toFloat(), ticks = BEAM_TICKS), 160.0)

        // The beam lands during the first half second, then burns every half second until it fades.
        val casterId = player.uuid
        var t = 10
        while (t < BEAM_TICKS) {
            Scheduler.runLater(t) { burn(level, casterId, center, radius) }
            t += 10
        }
        return true
    }

    private fun burn(level: ServerLevel, casterId: UUID, center: Vec3, radius: Double) {
        val caster = level.server.playerList.getPlayer(casterId)
        val box = AABB(center.x - radius, center.y - 1.0, center.z - radius, center.x + radius, center.y + BEAM_HEIGHT, center.z + radius)
        val source = if (caster != null) level.damageSources().playerAttack(caster) else level.damageSources().magic()
        for (e in level.getEntitiesOfClass(LivingEntity::class.java, box)) {
            if (e === caster || e is ArmorStand || !e.isAlive) continue
            val dx = e.x - center.x
            val dz = e.z - center.z
            if (dx * dx + dz * dz > radius * radius) continue // round, not square
            e.addEffect(MobEffectInstance(MobEffects.BLINDNESS, 40, 0))
            e.hurt(source, (VesselsConfig.BEAM_DAMAGE.get() + SkillEffects.valueOf(caster, "light.beam_damage")).toFloat())
        }
    }

    override fun tick(player: ServerPlayer, tickCount: Int) {
        if ((tickCount + player.id) % 2 == 0 && player.isFallFlying) {
            player.serverLevel().sendParticles(ModParticles.RADIANCE, player.x, player.y + 0.4, player.z, 2, 0.3, 0.2, 0.3, 0.02)
        } else if ((tickCount + player.id) % 10 == 0) {
            ambient(player, ModParticles.RADIANCE, count = 1, spread = 0.5, speed = 0.005)
        }
    }

    override fun tickSecond(player: ServerPlayer) {
        ensureWings(player)
        updateSunHeart(player)
        val level = player.serverLevel()
        val pos = player.blockPosition()
        val light = maxOf(level.getBrightness(LightLayer.BLOCK, pos), level.getBrightness(LightLayer.SKY, pos))
        if (light <= 2 && !SkillEffects.has(player, "light.dark_immunity")) player.addEffect(MobEffectInstance(MobEffects.HUNGER, 40, 0, true, false, false))
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private fun updateSunHeart(player: ServerPlayer) {
        Mods.set(player, Attributes.MAX_HEALTH, "light_sun", if (inSunlight(player)) 2.0 + SkillEffects.value(player, "light.sun_hearts") else 0.0, Operation.ADD_VALUE)
        if (player.health > player.maxHealth) player.health = player.maxHealth
    }

    private fun inSunlight(player: ServerPlayer): Boolean {
        val level = player.serverLevel()
        if (level.dimension() != Level.OVERWORLD) return false
        if (!level.isDay || level.isRaining) return false
        return level.canSeeSky(BlockPos.containing(player.eyePosition))
    }

    fun isWings(stack: ItemStack): Boolean = stack.`is`(ModItems.WINGS.get())

    /**
     * With the "wings + chest slot" skill the wings are innate: no item sits in the chest slot, so the player can
     * wear a chestplate or a real elytra as well, and still glide (Events.kt registers the custom elytra check).
     */
    fun hasVirtualWings(player: Player): Boolean = SkillEffects.has(player, "light.wings_stack")

    /** Binding curse: the worn wings can't be taken off. */
    private fun createWings(player: ServerPlayer): ItemStack {
        val wings = ItemStack(ModItems.WINGS.get())
        val binding = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.BINDING_CURSE)
        wings.enchant(binding, 1)
        return wings
    }

    /** The wings are always worn (unless the skill makes them innate): re-equip them if anything took them off. */
    fun ensureWings(player: ServerPlayer) {
        if (hasVirtualWings(player)) {
            removeWings(player)
            return
        }
        val current = player.getItemBySlot(EquipmentSlot.CHEST)
        if (!isWings(current)) {
            // Never delete whatever they were wearing.
            if (!current.isEmpty && !player.inventory.add(current.copy())) player.drop(current.copy(), false)
            player.setItemSlot(EquipmentSlot.CHEST, createWings(player))
        }
        // Wings anywhere else (a stray copy) are removed so there is only ever the worn pair.
        val worn = player.getItemBySlot(EquipmentSlot.CHEST)
        val inv = player.inventory
        for (i in 0 until inv.containerSize) {
            val st = inv.getItem(i)
            if (isWings(st) && st !== worn) inv.setItem(i, ItemStack.EMPTY)
        }
    }

    private fun removeWings(player: ServerPlayer) {
        val inv = player.inventory
        for (i in 0 until inv.containerSize) if (isWings(inv.getItem(i))) inv.setItem(i, ItemStack.EMPTY)
    }

    // ---- events (wired up in Events.kt) ------------------------------------------------------------------------

    /** Darkness lasts twice as long. Called from the LivingEntity.onEffectAdded mixin. */
    fun onEffectAdded(entity: LivingEntity, inst: MobEffectInstance, source: Entity?) {
        val player = entity as? ServerPlayer ?: return
        if (EffectRetimer.busy || inst.effect != MobEffects.DARKNESS || inst.isInfiniteDuration) return
        if (!VesselManager.isVessel(player, VesselType.LIGHT)) return
        EffectRetimer.retime(player, inst) { it * 2 }
    }

    /** Called before a player dies so the wings are not dropped as loot. */
    fun removeWingsBeforeDeath(player: ServerPlayer) = removeWings(player)
}
