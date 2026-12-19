package net.voiddev.vessels.core

import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.effect.MobEffectInstance

/**
 * Changes the duration of an effect that was just applied (Space halves good potions, Light doubles Darkness).
 * It waits one tick so the effect is never mutated while vanilla is still in the middle of adding it.
 */
object EffectRetimer {
    /** True while we re-add an effect, so the handler that triggered us ignores our own change. */
    var busy = false
        private set

    fun retime(player: ServerPlayer, applied: MobEffectInstance, transform: (Int) -> Int) {
        val effect = applied.effect
        val originalDuration = applied.duration
        Scheduler.runLater(0) {
            val current = player.getEffect(effect) ?: return@runLater
            // Only touch the effect we were just given, not a longer one that was already running.
            if (current.duration > originalDuration || current.duration < originalDuration - 3) return@runLater
            busy = true
            try {
                player.removeEffect(effect)
                player.addEffect(
                    MobEffectInstance(
                        effect, maxOf(1, transform(current.duration)), current.amplifier,
                        current.isAmbient, current.isVisible, current.showIcon()
                    )
                )
            } finally {
                busy = false
            }
        }
    }
}
