package net.voiddev.vessels.client

import net.minecraft.client.Minecraft
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.core.Balance
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.HoverPayload

/**
 * Space vessel ledge hover, like the plugin: walk off an edge and you hang at that height for a few
 * seconds. Jump to leave the hover, hold sneak to sink slowly.
 *
 * Player movement is client-authoritative, so the client applies the hover and tells the server;
 * the server validates and cuts it off (see SpaceVessel).
 */
object ClientHover {
    private var hovering = false
    private var used = 0            // ticks hovered in this airtime
    private var wasOnGround = true
    private var spent = false       // hover already used (or cancelled) this airtime; resets on landing

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { onTick() }
    }

    private fun onTick() {
        val mc = Minecraft.getInstance()
        val player = mc.player
        if (player == null || ClientState.vessel != VesselType.SPACE) {
            stop(); used = 0; spent = false; wasOnGround = true
            return
        }
        val onGround = player.onGround()

        if (onGround || player.isInWater || player.isInLava || player.abilities.flying ||
            player.isFallFlying || player.onClimbable() || player.isPassenger
        ) {
            stop()
            used = 0
            spent = false
            wasOnGround = onGround
            return
        }

        // Start: we were on the ground last tick and are not any more, without having jumped up.
        if (!hovering && !spent && wasOnGround && player.deltaMovement.y <= 0.0 && !mc.options.keyJump.isDown) {
            hovering = true
            ClientPlayNetworking.send(HoverPayload(true))
        }
        wasOnGround = false

        if (!hovering) return

        // Leave the hover by jumping, or when the time is up.
        if (mc.options.keyJump.isDown || used >= SkillEffects.hoverTicks(player)) {
            spent = true
            stop()
            return
        }

        used++
        val dm = player.deltaMovement
        val y = if (mc.options.keyShift.isDown) -0.08 else 0.0
        player.setDeltaMovement(dm.x, y, dm.z)
        player.resetFallDistance()
    }

    private fun stop() {
        if (!hovering) return
        hovering = false
        ClientPlayNetworking.send(HoverPayload(false))
    }

    /** 0..1 of the hover budget left, for the HUD. */
    fun remaining(): Float {
        val p = Minecraft.getInstance().player ?: return 1f
        return 1f - (used.toFloat() / SkillEffects.hoverTicks(p)).coerceIn(0f, 1f)
    }

    fun isHovering(): Boolean = hovering
}
