package net.voiddev.vessels.client.fx

import net.minecraft.util.Mth
import net.voiddev.vessels.client.ClientState
import net.voiddev.vessels.core.VesselType

/**
 * Desired state of the full-screen shader. Pure data: VeilFx pushes it into the post pipeline each frame,
 * and the HUD paints a plain vignette instead if Veil is missing or its API call failed.
 */
object ScreenFx {
    const val VIGNETTE = 0   // Blood Hunt
    const val HEAT = 1       // Flame breath
    const val CHROMA = 2     // Space blink / Ocean dash
    const val FLASH = 3      // Light
    const val SANCTUARY = 4  // Light Sanctuary: gold rotating rays
    const val WATER = 5      // Oceans secondaries: caustic ripple
    const val QUAKE = 6      // Earth: screen shake and dust
    const val VOID = 7       // Space: swirl and invert

    private class Pulse(val mode: Int, val strength: Float, val rgb: Int, var ticksLeft: Int, val total: Int)

    private val pulses = ArrayList<Pulse>()

    var mode = VIGNETTE; private set
    var intensity = 0f; private set
    var rgb = 0xFFFFFF; private set
    private var prev = 0f

    fun pulse(mode: Int, strength: Float, ticks: Int, rgb: Int) {
        pulses.add(Pulse(mode, strength, rgb, ticks, ticks))
    }

    fun tick() {
        prev = intensity
        var best: Pulse? = null
        var bestValue = 0f
        val it = pulses.iterator()
        while (it.hasNext()) {
            val p = it.next()
            if (--p.ticksLeft <= 0) { it.remove(); continue }
            // Fast attack, slow fade.
            val t = p.ticksLeft.toFloat() / p.total
            val value = p.strength * (if (t > 0.85f) (1f - t) / 0.15f else t / 0.85f)
            if (value > bestValue) { bestValue = value; best = p }
        }
        var target = bestValue
        if (best != null) { mode = best.mode; rgb = best.rgb }
        // Ambient: the Blood Hunt tints the edges of the screen for as long as it lasts.
        if (ClientState.vessel == VesselType.BLOOD && ClientState.active && target < 0.55f) {
            mode = VIGNETTE; rgb = VesselType.BLOOD.rgb; target = 0.55f
        }
        intensity = Mth.lerp(0.35f, intensity, target)
        if (intensity < 0.004f) intensity = 0f
    }

    fun intensity(partial: Float): Float = Mth.lerp(partial, prev, intensity)

    fun clear() { pulses.clear(); intensity = 0f; prev = 0f }
}
