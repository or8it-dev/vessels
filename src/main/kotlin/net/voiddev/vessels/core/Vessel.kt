package net.voiddev.vessels.core

import net.minecraft.core.particles.ParticleOptions
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player

/**
 * One deity's behaviour. Instances are singletons (see [VesselManager.vessels]); per-player state lives in
 * maps keyed by UUID and is released in [onLogout].
 */
abstract class Vessel(val type: VesselType) {
    abstract val pros: List<String>
    abstract val cons: List<String>

    /** Ability cooldown in ticks. */
    abstract val cooldownTicks: Int

    /** Called on assignment, login and respawn. Must be idempotent. */
    open fun onApply(player: ServerPlayer) {}

    /** Called when the player stops being this vessel (or logs out). */
    open fun onRemove(player: ServerPlayer) {}

    open fun onLogout(player: ServerPlayer) {}

    /** The main keybind. Return true when the ability fired (that starts the cooldown). */
    open fun onAbility(player: ServerPlayer): Boolean = false

    /** Every server tick for every player of this vessel. Keep it cheap; use [tickCount] to throttle. */
    open fun tick(player: ServerPlayer, tickCount: Int) {}

    /** Once per second. */
    open fun tickSecond(player: ServerPlayer) {}

    /** 0..1 value shown as the second HUD bar (Blood's meter). */
    open fun meter(player: Player): Float = 0f

    /** True while a timed state is running (Blood Hunt). Tints the HUD. */
    open fun isActive(player: Player): Boolean = false

    /** Cheap ambient sparkle so every vessel is recognisable from a distance. One packet, a few particles. */
    protected fun ambient(
        player: ServerPlayer,
        particle: ParticleOptions,
        count: Int = 2,
        spread: Double = 0.45,
        speed: Double = 0.01,
    ) {
        player.serverLevel().sendParticles(
            particle, player.x, player.y + player.bbHeight * 0.55, player.z,
            count, spread, player.bbHeight * 0.4, spread, speed
        )
    }
}
