package net.voiddev.vessels.power

import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageTypes
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.projectile.LargeFireball
import net.minecraft.world.entity.projectile.ThrownPotion
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.player.Player
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.VesselsConfig
import net.voiddev.vessels.core.Vessel
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.registry.ModParticles
import java.util.UUID
import kotlin.math.cos

object FlameVessel : Vessel(VesselType.FLAME) {
    override val pros = listOf(
        "Fire Breath (Ability)",
        "Fire immunity",
        "You can shoot fireballs (Fire Charges; smelt slime balls to make them)",
    )
    override val cons = listOf(
        "Weakness to water (you start to die after 15 seconds in water)",
        "Splash water bottles give you Weakness 1 for 10 seconds",
    )
    override val cooldownTicks get() = VesselsConfig.ticks(VesselsConfig.FLAME_COOLDOWN)

    private const val BREATH_TICKS = 40
    private const val BURN_TICKS = 80
    const val FIREBALL_TAG = "vessels_fireball"
    private const val FIREBALL_COOLDOWN = 100

    private val breathLeft = HashMap<UUID, Int>()
    private val secondsInWater = HashMap<UUID, Int>()

    override fun onLogout(player: ServerPlayer) {
        breathLeft.remove(player.uuid)
        secondsInWater.remove(player.uuid)
    }

    override fun onRemove(player: ServerPlayer) = onLogout(player)

    override fun onAbility(player: ServerPlayer): Boolean {
        breathLeft[player.uuid] = BREATH_TICKS
        ModNetwork.toNear(player.serverLevel(), player.position(), FxPayload(FxKind.FLAME_BREATH, player.id, ticks = BREATH_TICKS))
        return true
    }

    override fun tick(player: ServerPlayer, tickCount: Int) {
        // Fire immunity without a permanent effect: never stay on fire (damage is cancelled in an event).
        if (player.remainingFireTicks > 0) player.clearFire()

        val left = breathLeft[player.uuid]
        if (left != null) {
            if (left <= 0) {
                breathLeft.remove(player.uuid)
            } else {
                breathLeft[player.uuid] = left - 1
                if (left % 2 == 0) breathe(player)
                if (left % 5 == 0) {
                    player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.4f, 0.8f)
                }
            }
        } else if ((tickCount + player.id) % 10 == 0) {
            ambient(player, ModParticles.EMBER, count = 2, spread = 0.4, speed = 0.02)
        }
    }

    private fun breathe(player: ServerPlayer) {
        val level = player.serverLevel()
        val eye = player.eyePosition
        val look = player.lookAngle
        val range = VesselsConfig.BREATH_RANGE.get() + SkillEffects.value(player, "flame.breath_range")
        val angle = (VesselsConfig.BREATH_ANGLE.get() + SkillEffects.value(player, "flame.breath_angle")).coerceAtMost(90.0)
        val minDot = cos(Math.toRadians(angle))
        val damage = (VesselsConfig.BREATH_DAMAGE.get() + SkillEffects.value(player, "flame.breath_damage")).toFloat()
        val source = DamageSource(
            level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DamageTypes.IN_FIRE),
            player, player
        )
        val box = player.boundingBox.inflate(range)
        // One AABB query instead of scanning a sphere, then cheap math before the costly line-of-sight ray.
        for (target in level.getEntitiesOfClass(LivingEntity::class.java, box)) {
            if (target === player || !target.isAlive || target is ArmorStand) continue
            if (target is Player && (target.isCreative || target.isSpectator)) continue
            val to = target.boundingBox.center.subtract(eye)
            val dist = to.length()
            if (dist > range || dist < 1.0e-4) continue
            if (to.scale(1.0 / dist).dot(look) < minDot) continue
            if (!player.hasLineOfSight(target)) continue
            target.remainingFireTicks = maxOf(target.remainingFireTicks, BURN_TICKS)
            target.hurt(source, damage)
        }
    }

    override fun tickSecond(player: ServerPlayer) {
        if (player.isInWater) {
            val time = (secondsInWater[player.uuid] ?: 0) + 1
            secondsInWater[player.uuid] = time
            if (time > VesselsConfig.WATER_DEATH_SECONDS.get() + SkillEffects.value(player, "flame.water_tolerance").toInt()) {
                player.addEffect(MobEffectInstance(MobEffects.WITHER, 40, 2, true, false, false))
            }
        } else {
            secondsInWater.remove(player.uuid)
        }
    }

    // ---- events (wired up in Events.kt) ------------------------------------------------------------------------

    /** Right click with a Fire Charge shoots a fireball. Returns null to let vanilla carry on. */
    fun onUse(player: Player, level: Level, hand: InteractionHand): InteractionResultHolder<ItemStack>? {
        if (player !is ServerPlayer || level.isClientSide) return null
        val stack = player.getItemInHand(hand)
        if (!stack.`is`(Items.FIRE_CHARGE) || !VesselManager.isVessel(player, VesselType.FLAME)) return null
        if (player.cooldowns.isOnCooldown(Items.FIRE_CHARGE)) return null

        val serverLevel = player.serverLevel()
        val look = player.lookAngle
        val fireball = LargeFireball(serverLevel, player, look, (VesselsConfig.FIREBALL_POWER.get() + SkillEffects.value(player, "flame.fireball_power").toInt()).coerceIn(0, 10))
        fireball.setPos(player.eyePosition.add(look.scale(1.2)))
        fireball.addTag(FIREBALL_TAG)
        serverLevel.addFreshEntity(fireball)
        serverLevel.playSound(null, player.blockPosition(), SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 1f, 1f)

        player.cooldowns.addCooldown(Items.FIRE_CHARGE, FIREBALL_COOLDOWN)
        if (!player.abilities.instabuild) stack.shrink(1)
        player.swing(hand, true)
        return InteractionResultHolder.success(stack)
    }

    private var boosting = false

    /**
     * Fabric has no "change the damage" event, so a Flame fireball's hit is cancelled and re-dealt with the
     * configured amount. Returns false to cancel the damage (also used for the Flame fire immunity).
     */
    fun allowDamage(victim: LivingEntity, source: DamageSource, amount: Float): Boolean {
        val direct = source.directEntity
        if (!boosting && direct != null && direct.tags.contains(FIREBALL_TAG)) {
            boosting = true
            try {
                victim.hurt(source, (VesselsConfig.FIREBALL_DAMAGE.get() + SkillEffects.valueOf(source.entity, "flame.fireball_damage")).toFloat())
            } finally {
                boosting = false
            }
            return false
        }
        // Fire immunity: fire, lava, campfires, magma, burning.
        if (victim is Player && source.`is`(DamageTypeTags.IS_FIRE) && VesselManager.isVessel(victim, VesselType.FLAME)) return false
        return true
    }

    /** Called from the ThrownPotion mixin when a thrown potion lands. */
    fun onPotionImpact(potion: ThrownPotion) {
        val level = potion.level() as? ServerLevel ?: return
        val contents = potion.item.get(DataComponents.POTION_CONTENTS) ?: return
        if (contents.potion().orElse(null) != Potions.WATER) return
        for (p in level.getEntitiesOfClass(ServerPlayer::class.java, potion.boundingBox.inflate(4.0, 2.0, 4.0))) {
            if (VesselManager.isVessel(p, VesselType.FLAME)) p.addEffect(MobEffectInstance(MobEffects.WEAKNESS, 200, 0))
        }
    }
}
