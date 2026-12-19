package net.voiddev.vessels.power

import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.damagesource.DamageSource
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.VesselsConfig
import net.voiddev.vessels.core.Mods
import net.voiddev.vessels.core.Scheduler
import net.voiddev.vessels.core.Vessel
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.item.BloodGemItem
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.registry.ModItems
import net.voiddev.vessels.registry.ModParticles
import java.util.UUID

object BloodVessel : Vessel(VesselType.BLOOD) {
    override val pros = listOf(
        "Blood Hunt: sets your hearts to 15 (Ability, needs a full blood meter)",
        "Brimstone bullet (hold use on the Blood Gem to charge, then left click to fire)",
        "Lifesteal (passive)",
        "Faster movement as your blood meter fills up",
    )
    override val cons = listOf(
        "Charging Brimstone costs the same amount of health you charge",
        "Only 8 hearts",
    )
    override val cooldownTicks get() = VesselsConfig.ticks(VesselsConfig.BLOOD_COOLDOWN)

    private const val CHARGE_KEY = "charge"
    val holdStart = HashMap<java.util.UUID, Long>()

    private val meter = HashMap<UUID, Double>()
    private val hunting = HashSet<UUID>()

    /** True while Brimstone is dealing damage, so the beam does not feed lifesteal or the meter. */
    private var firingBeam = false

    // ---- Vessel ------------------------------------------------------------------------------------------------

    override fun meter(player: Player): Float =
        ((meter[player.uuid] ?: 0.0) / VesselsConfig.MAX_METER.get()).toFloat().coerceIn(0f, 1f)

    /** Adds blood meter directly (used by Sanguine Rush). */
    fun addMeter(player: Player, amount: Double) {
        meter[player.uuid] = minOf((meter[player.uuid] ?: 0.0) + amount, VesselsConfig.MAX_METER.get())
    }

    override fun isActive(player: Player): Boolean = hunting.contains(player.uuid)

    override fun onApply(player: ServerPlayer) {
        applyHealth(player)
        updateSpeed(player)
        ensureGem(player)
    }

    override fun onRemove(player: ServerPlayer) {
        meter.remove(player.uuid)
        hunting.remove(player.uuid)
        removeGems(player)
    }

    override fun onLogout(player: ServerPlayer) {
        hunting.remove(player.uuid) // the hunt does not continue while offline
    }

    override fun onAbility(player: ServerPlayer): Boolean {
        val id = player.uuid
        if (hunting.contains(id) || (meter[id] ?: 0.0) < VesselsConfig.MAX_METER.get()) return false
        hunting.add(id)
        applyHealth(player)
        player.health = player.maxHealth
        val level = player.serverLevel()
        level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_ROAR, SoundSource.PLAYERS, 1.5f, 0.8f)
        level.playSound(null, player.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 0.6f, 1.4f)
        ModNetwork.toNear(level, player.position(), FxPayload(FxKind.BLOOD_HUNT, player.id))
        return true
    }

    override fun tick(player: ServerPlayer, tickCount: Int) {
        if (hunting.contains(player.uuid)) {
            if ((tickCount + player.id) % 3 == 0) ambient(player, ModParticles.BLOOD_MOTE, count = 3, spread = 0.4, speed = 0.02)
        } else if ((tickCount + player.id) % 12 == 0 && (meter[player.uuid] ?: 0.0) > 0.0) {
            ambient(player, ModParticles.BLOOD_MOTE, count = 1, spread = 0.4, speed = 0.01)
        }
    }

    override fun tickSecond(player: ServerPlayer) {
        ensureGem(player)
        val id = player.uuid
        if (hunting.contains(id)) {
            val left = (meter[id] ?: 0.0) - VesselsConfig.HUNT_DRAIN.get() * (1.0 - (SkillEffects.value(player, "blood.hunt_drain") / 100.0).coerceIn(0.0, 0.9))
            meter[id] = left.coerceAtLeast(0.0)
            if (left <= 0.0) endHunt(player)
        }
        updateSpeed(player)
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private fun applyHealth(player: ServerPlayer) {
        // 20 base: -4 is 8 hearts, +10 is 15 hearts during Blood Hunt.
        Mods.set(player, Attributes.MAX_HEALTH, "blood_health", if (hunting.contains(player.uuid)) 10.0 else -4.0, Operation.ADD_VALUE)
        if (player.health > player.maxHealth) player.health = player.maxHealth
    }

    private fun updateSpeed(player: ServerPlayer) {
        val bonus = (VesselsConfig.MAX_SPEED_BONUS.get() + SkillEffects.value(player, "blood.speed_bonus") / 100.0) * meter(player)
        Mods.set(player, Attributes.MOVEMENT_SPEED, "blood_speed", bonus, Operation.ADD_MULTIPLIED_BASE)
    }

    private fun endHunt(player: ServerPlayer) {
        if (hunting.remove(player.uuid)) applyHealth(player)
    }

    fun storedCharge(stack: ItemStack): Int = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getInt(CHARGE_KEY) ?: 0

    private fun setCharge(stack: ItemStack, value: Int) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack) { it.putInt(CHARGE_KEY, value) }
    }

    private fun ticksPerHp(player: Player): Double =
        (VesselsConfig.CHARGE_TICKS_PER_HP.get() * (1.0 - (SkillEffects.value(player, "blood.charge_speed") / 100.0).coerceIn(0.0, 0.9))).coerceAtLeast(1.0)

    /**
     * Exact (fractional) charge holding the gem for [ticks] would add. The HUD draws this directly and the server
     * floors it, so what you see is what you get. Never lets the cost kill you.
     */
    fun chargeExact(player: Player, gem: ItemStack, ticks: Int): Double {
        val room = VesselsConfig.MAX_CHARGE.get() + SkillEffects.value(player, "blood.max_charge").toInt() - storedCharge(gem)
        val affordable = (player.health - 1f).toDouble().coerceAtLeast(0.0)
        return minOf(ticks / ticksPerHp(player), room.toDouble(), affordable).coerceAtLeast(0.0)
    }

    fun chargeFor(player: Player, gem: ItemStack, ticks: Int): Int = chargeExact(player, gem, ticks).toInt()

    /** Called by [BloodGemItem] when right click is released. */
    fun release(player: ServerPlayer, gem: ItemStack, ticksHeld: Int) {
        if (!VesselManager.isVessel(player, VesselType.BLOOD)) return
        val added = chargeFor(player, gem, ticksHeld)
        if (added <= 0) return
        setCharge(gem, storedCharge(gem) + added)
        player.health = player.health - added // you pay when you charge
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1f, 0.8f)
    }

    /** Left click with a Blood Gem in hand (AbilityPayload action 2). */
    fun shoot(player: ServerPlayer) {
        if (!VesselManager.isVessel(player, VesselType.BLOOD)) return
        val gem = player.mainHandItem
        if (gem.item !is BloodGemItem) return
        val charge = storedCharge(gem)
        if (charge <= 0) return
        setCharge(gem, 0)
        fireBrimstone(player, charge)
    }

    private fun fireBrimstone(player: ServerPlayer, charge: Int) {
        val level = player.serverLevel()
        val start = player.eyePosition
        val look = player.lookAngle
        val range = VesselsConfig.BRIMSTONE_RANGE.get() + SkillEffects.value(player, "blood.brimstone_range")
        val farEnd = start.add(look.scale(range))

        val blockHit = level.clip(ClipContext(start, farEnd, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
        val limit = if (blockHit.type != HitResult.Type.MISS) blockHit.location else farEnd
        val entityHit = ProjectileUtil.getEntityHitResult(
            level, player, start, limit, AABB(start, limit).inflate(1.0)
        ) { it is LivingEntity && it !is ArmorStand && it.isAlive && !it.isSpectator && it !== player }

        val end = entityHit?.location ?: limit
        val muzzle = start.add(look.scale(1.2)).add(0.0, -0.2, 0.0)
        level.playSound(null, player.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 1f, 1.2f)
        ModNetwork.toNear(level, start, FxPayload(FxKind.BRIMSTONE, player.id, muzzle, end, charge.toFloat()))

        val target = entityHit?.entity as? LivingEntity ?: return
        firingBeam = true
        try {
            // Indirect magic ignores armor.
            target.hurt(level.damageSources().indirectMagic(player, player), charge.toFloat() * (1f + (SkillEffects.value(player, "blood.brimstone_damage") / 100.0).toFloat()))
            val slow = SkillEffects.value(player, "blood.brimstone_slow")
            if (slow > 0.0) target.addEffect(net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, (slow * 20).toInt().coerceAtLeast(1), 2))
        } finally {
            firingBeam = false
        }
    }

    private fun giveGemStack(player: ServerPlayer) {
        val stack = ItemStack(ModItems.BLOOD_GEM.get())
        if (!player.inventory.add(stack)) player.drop(stack, false)
    }

    private fun hasGem(player: Player): Boolean {
        val inv = player.inventory
        for (i in 0 until inv.containerSize) if (inv.getItem(i).item is BloodGemItem) return true
        return false
    }

    fun ensureGem(player: ServerPlayer) {
        if (VesselManager.isVessel(player, VesselType.BLOOD) && !hasGem(player)) giveGemStack(player)
    }

    private fun removeGems(player: ServerPlayer) {
        val inv = player.inventory
        for (i in 0 until inv.containerSize) if (inv.getItem(i).item is BloodGemItem) inv.setItem(i, ItemStack.EMPTY)
    }

    // ---- events (wired up in Events.kt) ------------------------------------------------------------------------

    /** Lifesteal, and filling the blood meter. Runs after the damage was dealt. */
    fun onDealDamage(victim: LivingEntity, source: DamageSource, damageTaken: Float) {
        val attacker = source.entity as? ServerPlayer ?: return
        if (victim === attacker || victim is ArmorStand || firingBeam) return
        if (!VesselManager.isVessel(attacker, VesselType.BLOOD)) return
        val dealt = damageTaken.toDouble()
        if (dealt <= 0.0) return
        attacker.heal((dealt * (VesselsConfig.LIFESTEAL.get() + SkillEffects.value(attacker, "blood.lifesteal") / 100.0)).toFloat())
        if (!hunting.contains(attacker.uuid)) {
            meter[attacker.uuid] = minOf((meter[attacker.uuid] ?: 0.0) + dealt * (1.0 + SkillEffects.value(attacker, "blood.meter_gain") / 100.0), VesselsConfig.MAX_METER.get())
            updateSpeed(attacker)
            VesselManager.sync(attacker)
        }
    }

    /** Before death: the gem is never dropped as loot, and the blood meter resets. */
    fun beforeDeath(player: ServerPlayer) {
        removeGems(player)
        if (!VesselManager.isVessel(player, VesselType.BLOOD)) return
        meter.remove(player.uuid)
        hunting.remove(player.uuid)
    }
}