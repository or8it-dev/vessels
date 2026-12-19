package net.voiddev.vessels.power

import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.VesselsConfig
import net.voiddev.vessels.core.Mods
import net.voiddev.vessels.core.Vessel
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.registry.ModParticles
import java.util.UUID

object OceansVessel : Vessel(VesselType.OCEANS) {
    override val pros = listOf(
        "Water Dash (Ability)",
        "Swim faster (equivalent to full depth strider)",
        "60 seconds of conduit power in water",
    )
    override val cons = listOf(
        "Weakness 1 in the Nether",
        "After 60 seconds in water you lose conduit power and start glowing",
    )
    override val cooldownTicks get() = VesselsConfig.ticks(VesselsConfig.OCEANS_COOLDOWN)

    private val secondsInWater = HashMap<UUID, Int>()

    override fun onApply(player: ServerPlayer) {
        Mods.set(player, Attributes.WATER_MOVEMENT_EFFICIENCY, "ocean_swim", 1.0, Operation.ADD_VALUE)
    }

    override fun onLogout(player: ServerPlayer) {
        secondsInWater.remove(player.uuid)
    }

    override fun onAbility(player: ServerPlayer): Boolean {
        if (!player.isInWater) return false
        val look = player.lookAngle
        player.deltaMovement = look.scale(VesselsConfig.DASH_SPEED.get() + SkillEffects.value(player, "oceans.dash_speed"))
        player.hurtMarked = true // makes the server push the new velocity to the client
        val dashDamage = SkillEffects.value(player, "oceans.dash_damage")
        if (dashDamage > 0.0) {
            val area = player.boundingBox.inflate(3.0).move(look.scale(3.0))
            for (e in player.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity::class.java, area)) {
                if (e === player || e is net.minecraft.world.entity.decoration.ArmorStand || !e.isAlive) continue
                e.hurt(AbilityDamage.source(player.serverLevel(), "oceans_dash", player), dashDamage.toFloat())
            }
        }
        player.resetFallDistance()
        player.startAutoSpinAttack(10, 0f, ItemStack.EMPTY) // the riptide spin animation
        val level = player.serverLevel()
        level.playSound(null, player.blockPosition(), SoundEvents.TRIDENT_RIPTIDE_3.value(), SoundSource.PLAYERS, 1f, 1f)
        ModNetwork.toNear(level, player.position(), FxPayload(FxKind.OCEAN_DASH, player.id, ticks = 10))
        return true
    }

    override fun tick(player: ServerPlayer, tickCount: Int) {
        if ((tickCount + player.id) % 10 == 0) ambient(player, ModParticles.TIDE, count = 2, spread = 0.5)
    }

    override fun tickSecond(player: ServerPlayer) {
        if (player.isInWater) {
            val time = (secondsInWater[player.uuid] ?: 0) + 1
            secondsInWater[player.uuid] = time
            if (time <= VesselsConfig.CONDUIT_SECONDS.get() + SkillEffects.value(player, "oceans.conduit_time").toInt()) {
                player.addEffect(MobEffectInstance(MobEffects.CONDUIT_POWER, 40, 0, true, false, false))
            } else {
                player.addEffect(MobEffectInstance(MobEffects.GLOWING, 40, 0, true, false, false))
            }
        } else {
            secondsInWater.remove(player.uuid)
        }
        if (player.level().dimension() == Level.NETHER) {
            player.addEffect(MobEffectInstance(MobEffects.WEAKNESS, 40, 0, true, false, false))
        }
    }
}
