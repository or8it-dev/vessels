package net.voiddev.vessels.client.fx

import net.minecraft.client.Minecraft
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.phys.Vec3
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.registry.ModParticles
import kotlin.math.cos
import kotlin.math.sin

/**
 * Veil visuals for a deity weapon ritual: a pulsing coloured point light, a column of light into the sky, a rising
 * particle spiral, ground rings and (when you stand close) the matching full-screen shader. Everything grows with
 * the ritual's progress. The server refreshes the effect once a second; it fades out by itself if the packets stop.
 */
object RitualFx {
    private class Site(var pos: Vec3, var progress: Float, val vessel: VesselType) {
        var light: VeilFx.Light? = null
        var expires = 30
        var age = 0
    }

    private val sites = HashMap<Int, Site>()

    fun clear() { sites.clear() }

    private fun particleFor(v: VesselType): ParticleOptions = when (v) {
        VesselType.LIGHT -> ModParticles.RADIANCE
        VesselType.BLOOD -> ModParticles.BLOOD_MOTE
        VesselType.FLAME -> ModParticles.EMBER
        VesselType.OCEANS -> ModParticles.TIDE
        VesselType.SPACE -> ModParticles.VOID_SPARK
        else -> ModParticles.GLOW
    }

    private fun screenMode(v: VesselType): Int = when (v) {
        VesselType.LIGHT -> ScreenFx.SANCTUARY
        VesselType.BLOOD -> ScreenFx.VIGNETTE
        VesselType.FLAME -> ScreenFx.HEAT
        VesselType.OCEANS -> ScreenFx.WATER
        VesselType.SPACE -> ScreenFx.VOID
        else -> ScreenFx.QUAKE
    }

    private fun part(t: ParticleOptions, p: Vec3, vx: Double = 0.0, vy: Double = 0.0, vz: Double = 0.0) {
        Minecraft.getInstance().level?.addParticle(t, true, p.x, p.y, p.z, vx, vy, vz)
    }

    private fun distance(pos: Vec3): Double = Minecraft.getInstance().player?.position()?.distanceTo(pos) ?: 9999.0

    fun play(p: FxPayload, finale: Boolean) {
        val v = VesselType.byId(p.ticks) ?: return
        if (finale) { finale(v, p.pos); return }
        val progress = p.a.coerceIn(0f, 1f)
        BeamRenderer.add(BeamRenderer.Beam(p.pos.add(0.0, -1.0, 0.0), p.pos.add(0.0, 90.0, 0.0), 0.25f + 0.45f * progress, v.rgb, 26, pulse = true))
        if (distance(p.pos) < 18.0) ScreenFx.pulse(screenMode(v), 0.25f + 0.4f * progress, 26, v.rgb)
        val existing = sites[v.id]
        if (existing != null) { existing.pos = p.pos; existing.progress = progress; existing.expires = 30; return }
        val site = Site(p.pos, progress, v)
        sites[v.id] = site
        site.light = VeilFx.light(p.pos.add(0.0, 1.5, 0.0), v.rgb, 12f, 1.2f)
        val particle = particleFor(v)
        FxManager.runTask {
            if (--site.expires <= 0 || Minecraft.getInstance().level == null) {
                VeilFx.release(site.light); sites.remove(v.id); return@runTask true
            }
            site.age++
            val c = site.pos
            val a = site.age
            // Rising spiral: three arms that narrow as they climb.
            for (k in 0 until 3) {
                val ang = a * 0.15 + k * Math.PI * 2 / 3
                val h = (a * 0.08 + k * 1.7) % 5.0
                val r = 2.6 * (1.0 - h / 6.5)
                part(particle, c.add(cos(ang) * r, 0.2 + h, sin(ang) * r), 0.0, 0.02, 0.0)
            }
            // Ground ring.
            if (a % 10 == 0) for (i in 0 until 24) {
                val ang = Math.PI * 2 * i / 24
                part(ModParticles.GLOW, c.add(cos(ang) * 3.2, 0.1, sin(ang) * 3.2), 0.0, 0.03, 0.0)
            }
            // Glow around where the weapon floats.
            if (a % 3 == 0) repeat(2) {
                part(particle, c.add((Math.random() - 0.5) * 0.9, 1.4 + (Math.random() - 0.5) * 0.9, (Math.random() - 0.5) * 0.9), 0.0, 0.01, 0.0)
            }
            site.light?.move(c.add(0.0, 1.5, 0.0), 10f + 12f * site.progress, 1.0f + 0.5f * site.progress + 0.25f * sin(a * 0.25).toFloat())
            false
        }
    }

    private fun finale(v: VesselType, pos: Vec3) {
        val particle = particleFor(v)
        BeamRenderer.add(BeamRenderer.Beam(pos.add(0.0, -1.0, 0.0), pos.add(0.0, 120.0, 0.0), 1.6f, v.rgb, 80, pulse = true))
        BeamRenderer.add(BeamRenderer.Beam(pos.add(0.0, -1.0, 0.0), pos.add(0.0, 120.0, 0.0), 0.7f, 0xFFFFFF, 60))
        val light = VeilFx.light(pos.add(0.0, 1.5, 0.0), v.rgb, 32f, 3.0f)
        val d = distance(pos)
        if (d < 48.0) ScreenFx.pulse(ScreenFx.FLASH, 1.0f, 50, v.rgb)
        if (d < 24.0) ScreenFx.pulse(ScreenFx.QUAKE, 0.8f, 40, v.rgb)
        var age = 0
        FxManager.runTask {
            if (age >= 50) { VeilFx.release(light); return@runTask true }
            if (age % 6 == 0) for (i in 0 until 48) {
                val ang = Math.PI * 2 * i / 48
                val r = 0.5 + age * 0.35
                part(particle, pos.add(cos(ang) * r, 0.2, sin(ang) * r), cos(ang) * 0.15, 0.05, sin(ang) * 0.15)
            }
            repeat(6) { part(ParticleTypes.END_ROD, pos.add((Math.random() - 0.5) * 1.5, Math.random() * 8.0, (Math.random() - 0.5) * 1.5), 0.0, 0.2, 0.0) }
            light?.move(pos.add(0.0, 1.5, 0.0), 32f * (1f - age / 80f), 3.0f * (1f - age / 60f))
            age++
            false
        }
    }
}
