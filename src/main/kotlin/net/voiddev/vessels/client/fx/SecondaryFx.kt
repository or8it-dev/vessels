package net.voiddev.vessels.client.fx

import net.minecraft.client.Minecraft
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.power.SecondaryAbilities
import net.voiddev.vessels.registry.ModParticles
import kotlin.math.cos
import kotlin.math.sin

/**
 * Client visuals for the secondary abilities: Veil point lights, the full-screen Veil shader modes and beams,
 * plus mod particles. Purely cosmetic; the server already did the gameplay.
 */
object SecondaryFx {
    private fun mc() = Minecraft.getInstance()

    private fun part(t: ParticleOptions, p: Vec3, vx: Double = 0.0, vy: Double = 0.0, vz: Double = 0.0) {
        mc().level?.addParticle(t, true, p.x, p.y, p.z, vx, vy, vz)
    }

    private fun close(pos: Vec3, r: Double): Boolean = (mc().player?.position()?.distanceTo(pos) ?: 999.0) < r

    /** Runs [body] once per tick for [ticks] ticks, then [end]. */
    private fun timed(ticks: Int, end: () -> Unit = {}, body: (Int) -> Unit) {
        var age = 0
        FxManager.runTask { if (age >= ticks) { end(); true } else { body(age++); false } }
    }

    /** A Veil point light that lives for [ticks] ticks (optionally following [follow]). */
    private fun glow(pos: Vec3, rgb: Int, radius: Float, brightness: Float, ticks: Int, follow: Entity? = null) {
        val light = VeilFx.light(pos, rgb, radius, brightness)
        timed(ticks, { VeilFx.release(light) }) { age ->
            val at = if (follow != null && !follow.isRemoved) follow.position().add(0.0, 1.0, 0.0) else pos
            light?.move(at, radius, brightness * (1f - age.toFloat() / ticks * 0.6f))
        }
    }

    private fun ring(center: Vec3, radius: Double, n: Int, type: ParticleOptions, out: Double = 0.0, up: Double = 0.02, y: Double = 0.15) {
        for (i in 0 until n) {
            val a = Math.PI * 2 * i / n
            part(type, center.add(cos(a) * radius, y, sin(a) * radius), cos(a) * out, up, sin(a) * out)
        }
    }

    /** A ring that grows from 0 to [max] over [ticks]. */
    private fun expanding(center: Vec3, max: Double, ticks: Int, type: ParticleOptions, n: Int = 28, y: Double = 0.15) {
        timed(ticks) { age -> ring(center, max * (age + 1) / ticks, n, type, 0.0, 0.03, y) }
    }

    private fun column(center: Vec3, height: Double, n: Int, type: ParticleOptions, spread: Double = 0.4) {
        val r = mc().level!!.random
        for (i in 0 until n) part(type, center.add((r.nextDouble() - 0.5) * spread * 2, r.nextDouble() * height, (r.nextDouble() - 0.5) * spread * 2), 0.0, 0.08 + r.nextDouble() * 0.08, 0.0)
    }

    private fun swirl(center: Vec3, radius: Double, ticks: Int, type: ParticleOptions, inward: Boolean) {
        timed(ticks) { age ->
            for (k in 0 until 3) {
                val a = age * 0.5 + k * Math.PI * 2 / 3
                val rr = if (inward) radius * (1.0 - (age % 20) / 20.0) else radius
                part(type, center.add(cos(a) * rr, 0.2 + (age % 20) * 0.05, sin(a) * rr), 0.0, 0.01, 0.0)
            }
        }
    }

    private fun screen(mode: Int, strength: Float, ticks: Int, rgb: Int, pos: Vec3, radius: Double) {
        if (close(pos, radius)) ScreenFx.pulse(mode, strength, ticks, rgb)
    }

    fun play(p: FxPayload) {
        val level = mc().level ?: return
        val a = SecondaryAbilities.all.getOrNull(p.ticks) ?: return
        val caster = if (p.entityId >= 0) level.getEntity(p.entityId) else null
        val pos = p.pos
        val aim = p.pos2
        val mid = pos.add(0.0, 1.0, 0.0)
        val rgb = a.vessel.rgb
        val look = caster?.getViewVector(1f) ?: Vec3(0.0, 0.0, 1.0)
        when (a.id) {
            // ---- Oceans ----
            "tidal_wave" -> {
                expanding(pos, 6.0, 10, ModParticles.TIDE, 36, 0.4)
                glow(mid, rgb, 12f, 1.0f, 14)
                screen(ScreenFx.WATER, 0.8f, 24, rgb, pos, 8.0)
            }
            "bubble_shield" -> {
                glow(mid, rgb, 8f, 0.9f, 60, caster)
                timed(60) { age ->
                    val c = (caster?.position() ?: pos).add(0.0, 1.0, 0.0)
                    for (k in 0 until 4) {
                        val th = age * 0.3 + k * 1.6
                        val ph = age * 0.17 + k
                        part(ModParticles.TIDE, c.add(cos(th) * cos(ph) * 1.2, sin(ph) * 1.2, sin(th) * cos(ph) * 1.2))
                    }
                }
            }
            "whirlpool" -> {
                swirl(aim, 3.5, 60, ModParticles.TIDE, true)
                glow(aim.add(0.0, 1.0, 0.0), rgb, 10f, 0.9f, 60)
                screen(ScreenFx.WATER, 0.6f, 40, rgb, aim, 7.0)
            }
            "tide_heal" -> {
                column(pos, 2.4, 30, ModParticles.TIDE, 0.6)
                glow(mid, rgb, 9f, 1.0f, 20, caster)
                if (caster === mc().player) ScreenFx.pulse(ScreenFx.WATER, 0.45f, 20, rgb)
            }
            // ---- Flame ----
            "fire_nova" -> {
                expanding(pos, 5.0, 8, ModParticles.EMBER, 40, 0.3)
                glow(mid, rgb, 14f, 1.5f, 14)
                screen(ScreenFx.HEAT, 0.8f, 26, rgb, pos, 8.0)
            }
            "fire_leap" -> {
                glow(mid, rgb, 9f, 1.0f, 18, caster)
                timed(16) {
                    val c = (caster?.position() ?: pos).add(0.0, 0.4, 0.0)
                    repeat(4) { part(ModParticles.EMBER, c, (Math.random() - 0.5) * 0.1, -0.02, (Math.random() - 0.5) * 0.1) }
                }
                if (caster === mc().player) ScreenFx.pulse(ScreenFx.HEAT, 0.4f, 16, rgb)
            }
            "magma_shield" -> {
                glow(mid, rgb, 10f, 1.1f, 160, caster)
                timed(160) { age ->
                    val c = (caster?.position() ?: pos)
                    ring(c, 2.6, 2, ModParticles.EMBER, 0.0, 0.05, 0.3 + (age % 10) * 0.12)
                    if (age % 20 == 0) ring(c, 3.0, 20, ModParticles.EMBER, 0.05, 0.02, 0.2)
                }
            }
            "meteor" -> {
                BeamRenderer.add(BeamRenderer.Beam(aim.add(0.0, 30.0, 0.0), aim, 1.1f, rgb, 16, pulse = true))
                glow(aim.add(0.0, 8.0, 0.0), rgb, 18f, 1.6f, 16)
                timed(16, {
                    expanding(aim, 4.0, 8, ModParticles.EMBER, 36, 0.2)
                    glow(aim.add(0.0, 1.0, 0.0), rgb, 16f, 2.0f, 14)
                    screen(ScreenFx.QUAKE, 0.9f, 20, rgb, aim, 14.0)
                    screen(ScreenFx.HEAT, 0.7f, 26, rgb, aim, 10.0)
                }) { age -> part(ModParticles.EMBER, aim.add(0.0, 30.0 - age * 1.9, 0.0), 0.0, -0.3, 0.0) }
            }
            // ---- Earth ----
            "stone_skin" -> {
                ring(pos, 0.9, 24, ParticleTypes.POOF, 0.03, 0.05, 0.1); column(pos, 2.0, 16, ParticleTypes.POOF, 0.5)
                glow(mid, rgb, 7f, 0.7f, 20, caster)
            }
            "quake" -> {
                expanding(pos, 5.0, 8, ParticleTypes.POOF, 32, 0.1)
                screen(ScreenFx.QUAKE, 1.0f, 26, rgb, pos, 12.0)
                glow(mid, rgb, 10f, 0.8f, 10)
            }
            "earth_spikes" -> {
                // The spikes themselves are real blocks (server side); this adds the dust and a shake.
                val dir = Vec3(look.x, 0.0, look.z).normalize()
                timed(10) { age -> repeat(3) { part(ParticleTypes.POOF, pos.add(dir.scale(age + 1.0)).add((Math.random() - 0.5), 0.2, (Math.random() - 0.5)), 0.0, 0.06, 0.0) } }
                screen(ScreenFx.QUAKE, 0.45f, 16, rgb, pos, 12.0)
            }
            "miners_focus" -> {
                glow(mid, 0xFFD27A, 12f, 1.0f, 40, caster)
                column(pos, 2.2, 14, ModParticles.GLOW, 0.5)
            }
            // ---- Space ----
            "gravity_well" -> {
                swirl(aim, 4.0, 60, ModParticles.VOID_SPARK, true)
                glow(aim.add(0.0, 1.0, 0.0), rgb, 11f, 1.2f, 60)
                screen(ScreenFx.VOID, 0.8f, 50, rgb, aim, 8.0)
            }
            "phase_step" -> {
                for (end in arrayOf(pos, aim)) { column(end, 2.0, 24, ModParticles.VOID_SPARK, 0.4); glow(end.add(0.0, 1.0, 0.0), rgb, 8f, 1.2f, 10) }
                val dir = aim.subtract(pos); val steps = (dir.length() * 2).toInt().coerceIn(2, 40)
                for (i in 0..steps) part(ModParticles.VOID_SPARK, pos.add(dir.scale(i.toDouble() / steps)).add(0.0, 1.0, 0.0))
                if (caster === mc().player) ScreenFx.pulse(ScreenFx.VOID, 0.8f, 16, rgb)
            }
            "lift_burst" -> {
                expanding(pos, 6.0, 8, ModParticles.VOID_SPARK, 36, 0.1)
                column(pos, 3.0, 30, ModParticles.VOID_SPARK, 2.5)
                glow(mid, rgb, 12f, 1.1f, 20)
                screen(ScreenFx.VOID, 0.55f, 24, rgb, pos, 8.0)
            }
            "time_slip" -> {
                glow(mid, rgb, 9f, 1.0f, 40, caster)
                if (caster === mc().player) ScreenFx.pulse(ScreenFx.CHROMA, 0.9f, 40, rgb)
                ring(pos, 1.2, 24, ModParticles.VOID_SPARK, 0.1, 0.04, 0.3)
            }
            // ---- Blood ----
            "blood_pact" -> {
                swirl(pos, 1.0, 24, ModParticles.BLOOD_MOTE, false)
                glow(mid, rgb, 9f, 1.2f, 20, caster)
                if (caster === mc().player) ScreenFx.pulse(ScreenFx.VIGNETTE, 0.9f, 30, rgb)
            }
            "crimson_burst" -> {
                expanding(pos, 5.0, 8, ModParticles.BLOOD_MOTE, 40, 0.3)
                glow(mid, rgb, 12f, 1.4f, 14)
                screen(ScreenFx.VIGNETTE, 0.85f, 26, rgb, pos, 7.0)
            }
            "hemorrhage" -> {
                val from = (caster?.getEyePosition(1f) ?: pos.add(0.0, 1.6, 0.0)).add(0.0, -0.2, 0.0)
                BeamRenderer.add(BeamRenderer.Beam(from, aim, 0.06f, rgb, 10))
                column(aim, 1.8, 24, ModParticles.BLOOD_MOTE, 0.4)
                glow(aim.add(0.0, 1.0, 0.0), rgb, 7f, 1.2f, 16)
            }
            "sanguine_rush" -> {
                swirl(pos, 1.4, 30, ModParticles.BLOOD_MOTE, true)
                glow(mid, rgb, 8f, 1.0f, 24, caster)
                if (caster === mc().player) ScreenFx.pulse(ScreenFx.VIGNETTE, 0.6f, 24, rgb)
            }
            // ---- Light ----
            "holy_nova" -> {
                expanding(pos, 6.0, 10, ModParticles.RADIANCE, 40, 0.2)
                column(pos, 3.0, 24, ModParticles.RADIANCE, 0.8)
                glow(mid, rgb, 14f, 1.6f, 16)
                screen(ScreenFx.FLASH, 0.7f, 22, rgb, pos, 8.0)
            }
            "blinding_flash" -> {
                glow(mid, 0xFFFFFF, 18f, 2.5f, 12)
                column(pos, 2.5, 30, ModParticles.RADIANCE, 2.0)
                screen(ScreenFx.FLASH, 1.0f, 40, 0xFFFFFF, pos, 14.0)
            }
            "sanctuary" -> {
                // Custom Veil dome: a warm light, rotating rays of radiance, and the SANCTUARY screen shader
                // for anyone standing inside it.
                val r = 6.0
                val light = VeilFx.light(mid, rgb, 16f, 1.3f)
                expanding(pos, r, 12, ModParticles.RADIANCE, 40, 0.2)
                timed(160, { VeilFx.release(light) }) { age ->
                    light?.move(mid, 16f, 1.0f + 0.25f * sin(age * 0.2).toFloat())
                    val spin = age * 0.08
                    for (k in 0 until 6) {
                        val ang = spin + k * Math.PI / 3
                        val h = (age * 0.05 + k * 0.4) % 3.0
                        part(ModParticles.RADIANCE, pos.add(cos(ang) * r, h, sin(ang) * r), 0.0, 0.02, 0.0)
                    }
                    for (k in 0 until 3) {
                        val ang = -spin * 1.5 + k * Math.PI * 2 / 3
                        val rr = r * 0.5
                        part(ModParticles.GLOW, pos.add(cos(ang) * rr, 0.1 + (age % 30) * 0.06, sin(ang) * rr), 0.0, 0.01, 0.0)
                    }
                    if (age % 12 == 0 && close(pos, r + 0.5)) ScreenFx.pulse(ScreenFx.SANCTUARY, 0.75f, 18, rgb)
                    if (age % 40 == 0) ring(pos, r, 36, ModParticles.GLOW, 0.0, 0.03, 0.1)
                }
            }
            "radiant_dash" -> {
                glow(mid, rgb, 10f, 1.3f, 16, caster)
                timed(14) {
                    val c = (caster?.position() ?: pos).add(0.0, 1.0, 0.0)
                    repeat(4) { part(ModParticles.RADIANCE, c.add((Math.random() - 0.5) * 0.6, (Math.random() - 0.5) * 0.8, (Math.random() - 0.5) * 0.6)) }
                }
                if (caster === mc().player) ScreenFx.pulse(ScreenFx.CHROMA, 0.5f, 14, rgb)
            }
        }
    }
}
