package net.voiddev.vessels.core

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.network.SyncPayload
import net.voiddev.vessels.power.BloodVessel
import net.voiddev.vessels.power.EarthVessel
import net.voiddev.vessels.power.FlameVessel
import net.voiddev.vessels.power.LightVessel
import net.voiddev.vessels.power.OceansVessel
import net.voiddev.vessels.power.SpaceVessel
import net.voiddev.vessels.registry.ModAttachments
import java.util.UUID

/** Owns vessel assignment, cooldowns, the per-tick loop and HUD syncing. */
object VesselManager {
    val vessels: Map<VesselType, Vessel> by lazy {
        listOf(OceansVessel, FlameVessel, EarthVessel, SpaceVessel, BloodVessel, LightVessel).associateBy { it.type }
    }

    private val cooldownEnd = HashMap<UUID, Long>()
    private val cooldownTotal = HashMap<UUID, Int>()

    // ---- lookup -----------------------------------------------------------------------------------------------

    fun typeOf(player: Player): VesselType? = VesselType.byId(player.getAttachedOrElse(ModAttachments.VESSEL, 0))

    fun vesselOf(player: Player): Vessel? = typeOf(player)?.let { vessels[it] }

    fun isVessel(player: Player, type: VesselType): Boolean = typeOf(player) == type

    // ---- assignment -------------------------------------------------------------------------------------------

    fun assign(player: ServerPlayer, type: VesselType, announce: Boolean = true) {
        vesselOf(player)?.onRemove(player)
        Mods.clear(player)
        player.setAttached(ModAttachments.VESSEL, type.id)
        cooldownEnd.remove(player.uuid)
        reapply(player)
        if (announce) announce(player, type)

    }

    /** Login / respawn / dimension safety net: put every transient thing back. */
    fun reapply(player: ServerPlayer) {
        Mods.clear(player)
        vesselOf(player)?.onApply(player)
        net.voiddev.vessels.skills.SkillEffects.apply(player)
        sync(player)
        ModNetwork.sendTag(player)
    }

    fun onLogin(player: ServerPlayer) {
        val type = typeOf(player)
        if (type != null) {
            reapply(player)   // no title when you just log back in
        } else if (net.voiddev.vessels.VesselsConfig.CHOOSE_VESSEL.get()) {
            reapply(player)
            ModNetwork.toPlayer(player, net.voiddev.vessels.network.OpenChoicePayload())
        } else {
            assign(player, VesselType.entries.random(), announce = true)
        }
    }

    /** The player picked a vessel on the choice screen. Only allowed while they have none. */
    fun choose(player: ServerPlayer, id: Int) {
        if (typeOf(player) != null) return
        val type = VesselType.byId(id) ?: return
        assign(player, type, announce = true)
    }

    fun onLogout(player: ServerPlayer) {
        vesselOf(player)?.onLogout(player)
        cooldownEnd.remove(player.uuid)
        cooldownTotal.remove(player.uuid)
        lastMeter.remove(player.uuid)
        hovering.remove(player.uuid)
        net.voiddev.vessels.power.SecondaryAbilities.forget(player)
    }

    private fun announce(player: ServerPlayer, type: VesselType) {
        val color = type.rgb
        player.connection.send(ClientboundSetTitlesAnimationPacket(10, 70, 20))
        player.connection.send(
            ClientboundSetTitleTextPacket(
                Component.translatable("vessels.title", Component.translatable(type.translationKey))
                    .withStyle { it.withColor(color) }
            )
        )
        player.connection.send(
            ClientboundSetSubtitleTextPacket(
                Component.translatable("vessels.subtitle", Component.keybind("key.vessels.ability"))
                    .withStyle(ChatFormatting.GRAY)
            )
        )
    }

    // ---- keybinds / cooldowns ---------------------------------------------------------------------------------

    fun cooldownLeft(player: Player): Int {
        val end = cooldownEnd[player.uuid] ?: return 0
        return maxOf(0, (end - player.level().gameTime).toInt())
    }

    fun startCooldown(player: ServerPlayer, ticks: Int) {
        val less = (net.voiddev.vessels.skills.SkillEffects.value(player, "any.cooldown") / 100.0).coerceIn(0.0, 0.9)
        val scaled = (ticks * (1.0 - less)).toInt().coerceAtLeast(1)
        cooldownEnd[player.uuid] = player.level().gameTime + scaled
        cooldownTotal[player.uuid] = scaled
        sync(player)
    }

    fun onKey(player: ServerPlayer, action: Int) {
        if (!player.isAlive || player.isSpectator) return
        val vessel = vesselOf(player) ?: return
        when (action) {
            0 -> {
                if (cooldownLeft(player) > 0) return
                if (vessel.onAbility(player)) startCooldown(player, vessel.cooldownTicks)
            }
            1 -> net.voiddev.vessels.power.SecondaryAbilities.use(player)
            2 -> if (vessel.type == VesselType.BLOOD) net.voiddev.vessels.power.BloodVessel.shoot(player)
            3 -> net.voiddev.vessels.power.SecondaryAbilities.cycle(player)
            in 30..32 -> net.voiddev.vessels.power.WeaponAbilities.use(player, action - 30)
            in 10..29 -> net.voiddev.vessels.power.SecondaryAbilities.select(player, action - 10)
        }
    }

    // ---- hover (Space) ----------------------------------------------------------------------------------------

    private val lastMeter = HashMap<UUID, Float>()

    val hovering = HashMap<UUID, Long>() // uuid -> game time the hover started

    fun onHover(player: ServerPlayer, active: Boolean) {
        if (active && isVessel(player, VesselType.SPACE)) hovering[player.uuid] = player.level().gameTime
        else hovering.remove(player.uuid)
    }

    // ---- tick -------------------------------------------------------------------------------------------------

    fun tick(server: MinecraftServer) {
        val tickCount = server.tickCount
        for (player in server.playerList.players) {
            if (!player.isAlive || player.isSpectator) continue
            val vessel = vesselOf(player) ?: continue
            vessel.tick(player, tickCount)
            net.voiddev.vessels.power.WeaponAbilities.tick(player, vessel.type)
            if ((tickCount + player.id) % 20 == 0) {
                vessel.tickSecond(player)
                net.voiddev.vessels.skills.SkillEffects.tickSecond(player)
                sync(player)
                lastMeter[player.uuid] = vessel.meter(player)
            } else if ((tickCount + player.id) % 2 == 0) {
                // Keep the HUD meter live: send an update as soon as the value visibly changes.
                val now = vessel.meter(player)
                val before = lastMeter[player.uuid] ?: -1f
                if (kotlin.math.abs(now - before) >= 0.004f) {
                    lastMeter[player.uuid] = now
                    sync(player)
                }
            }
        }
    }

    // ---- HUD sync ---------------------------------------------------------------------------------------------

    fun sync(player: ServerPlayer) {
        val type = typeOf(player)
        val vessel = type?.let { vessels[it] }
        ModNetwork.toPlayer(
            player,
            SyncPayload(
                vessel = type?.id ?: 0,
                cooldownLeft = cooldownLeft(player),
                cooldownTotal = cooldownTotal[player.uuid] ?: 0,
                meter = vessel?.meter(player) ?: 0f,
                active = vessel?.isActive(player) ?: false,
                secLeft = net.voiddev.vessels.power.SecondaryAbilities.cooldownLeft(player),
                secTotal = net.voiddev.vessels.power.SecondaryAbilities.cooldownTotal(player),
            )
        )
    }
}
