package net.voiddev.vessels.client.fx

import net.minecraft.client.Minecraft
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.registry.ModParticles
import kotlin.math.cos
import kotlin.math.sin

/**
 * Turns the server's small FxPayloads into particles, beams, lights and screen shaders. Everything
 * here is cosmetic and client-side only; losing a packet loses nothing but a visual.
 */
object FxManager {
    /** A running effect. Returns true when it has finished. */
    private fun interface Running { fun tick(): Boolean }

    private val running = ArrayList<Running>()

    fun play(p: FxPayload) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val entity = if (p.entityId >= 0) level.getEntity(p.entityId) else null
        val local = mc.player

        when (p.kind) {
            FxKind.FLAME_BREATH -> if (entity != null) flameBreath(entity, p.ticks.coerceAtLeast(10), entity === local)
            FxKind.BLOOD_HUNT -> if (entity != null) bloodHunt(entity, entity === local)
            FxKind.DIVINE_LIGHT -> divineLight(p.pos, p.a.coerceAtLeast(2f), p.ticks.coerceAtLeast(10), local?.position())
            FxKind.BRIMSTONE -> brimstone(p.pos, p.pos2, p.a)
            FxKind.BLINK -> blink(p.pos, p.pos2, local?.position())
            FxKind.SECONDARY -> SecondaryFx.play(p)
            FxKind.WEAPON -> WeaponFx.play(p)
            FxKind.RITUAL -> RitualFx.play(p, false)
            FxKind.RITUAL_END -> RitualFx.play(p, true)
            FxKind.OCEAN_DASH -> if (entity != null) oceanDash(entity, p.ticks.coerceAtLeast(8), entity === local)
        }
    }

    /** Lets other client fx files run a per-tick task; return true from [block] when it is finished. */
    fun runTask(block: () -> Boolean) { pending.add(Running { block() }) }

    // Tasks started from inside a running task (a light created when another effect ends, etc.) wait here,
    // otherwise adding to [running] mid-iteration throws and the new effect's light is never released.
    private val pending = ArrayList<Running>()

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { onTick() }
    }

    private fun onTick() {
        if (Minecraft.getInstance().level == null) return
        running.removeAll { it.tick() }
        if (pending.isNotEmpty()) { running.addAll(pending); pending.clear() }
        BeamRenderer.tick()
        ScreenFx.tick()
        VeilFx.updatePipeline()
    }

    fun clear() {
        running.forEach { }
        running.clear()
        pending.clear()
        RitualFx.clear()
        BeamRenderer.clear()
        VeilFx.clear()
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private fun particle(type: ParticleOptions, pos: Vec3, vx: Double, vy: Double, vz: Double) {
        Minecraft.getInstance().level?.addParticle(type, true, pos.x, pos.y, pos.z, vx, vy, vz)
    }

    private fun eyeLook(e: Entity): Pair<Vec3, Vec3> {
        val eye = e.getEyePosition(1f)
        return eye to e.getViewVector(1f)
    }

    // ---- effects --------------------------------------------------------------------------------------------

    private fun flameBreath(entity: Entity, ticks: Int, self: Boolean) {
        val rnd = Minecraft.getInstance().level!!.random
        var age = 0
        val light = VeilFx.light(entity.position(), VesselType.FLAME.rgb, 9f, 0.9f)
        if (self) ScreenFx.pulse(ScreenFx.HEAT, 0.7f, ticks + 10, VesselType.FLAME.rgb)
        running.add(Running {
            if (age++ >= ticks || entity.isRemoved) {
                VeilFx.release(light); return@Running true
            }
            val (eye, look) = eyeLook(entity)
            val origin = eye.add(look.scale(0.8)).add(0.0, -0.25, 0.0)
            repeat(6) {
                val spread = 0.16
                val vel = look.scale(0.55 + rnd.nextDouble() * 0.25)
                    .add((rnd.nextDouble() - 0.5) * spread, (rnd.nextDouble() - 0.5) * spread, (rnd.nextDouble() - 0.5) * spread)
                particle(ModParticles.EMBER, origin, vel.x, vel.y, vel.z)
            }
            if (age % 3 == 0) particle(net.minecraft.core.particles.ParticleTypes.SMOKE, origin.add(look.scale(3.0)), 0.0, 0.02, 0.0)
            light?.move(origin.add(look.scale(3.0)), 9f, 0.8f + 0.2f * rnd.nextFloat())
            false
        })
    }

    private fun bloodHunt(entity: Entity, self: Boolean) {
        val rnd = Minecraft.getInstance().level!!.random
        val center = entity.position().add(0.0, entity.bbHeight * 0.5, 0.0)
        // Expanding ring of motes plus a rising swirl.
        for (i in 0 until 48) {
            val a = Math.PI * 2 * i / 48
            particle(ModParticles.BLOOD_MOTE, center, cos(a) * 0.45, 0.02 + rnd.nextDouble() * 0.06, sin(a) * 0.45)
        }
        for (i in 0 until 24) {
            val a = Math.PI * 2 * i / 12
            particle(ModParticles.BLOOD_MOTE, entity.position().add(cos(a) * 0.6, i * 0.09, sin(a) * 0.6), 0.0, 0.08, 0.0)
        }
        if (self) ScreenFx.pulse(ScreenFx.VIGNETTE, 0.9f, 24, VesselType.BLOOD.rgb)
        val light = VeilFx.light(center, VesselType.BLOOD.rgb, 10f, 1.0f)
        var age = 0
        running.add(Running { if (age++ >= 12) { VeilFx.release(light); true } else false })
    }

    private fun divineLight(pos: Vec3, radius: Float, ticks: Int, player: Vec3?) {
        val rnd = Minecraft.getInstance().level!!.random
        val top = pos.add(0.0, 70.0, 0.0)
        BeamRenderer.add(BeamRenderer.Beam(pos.add(0.0, -1.0, 0.0), top, radius * 0.45f, VesselType.LIGHT.rgb, ticks, pulse = true))
        val light = VeilFx.light(pos.add(0.0, 2.0, 0.0), VesselType.LIGHT.rgb, radius * 3f, 1.4f)
        if (player != null && player.distanceTo(pos) < radius * 3.0) ScreenFx.pulse(ScreenFx.FLASH, 0.8f, 30, VesselType.LIGHT.rgb)
        var age = 0
        running.add(Running {
            if (age++ >= ticks) { VeilFx.release(light); return@Running true }
            repeat(5) {
                val a = rnd.nextDouble() * Math.PI * 2
                val d = rnd.nextDouble() * radius
                val p = pos.add(cos(a) * d, rnd.nextDouble() * 0.5, sin(a) * d)
                particle(ModParticles.RADIANCE, p, 0.0, 0.12 + rnd.nextDouble() * 0.18, 0.0)
            }
            // Ground ring marking the burn radius.
            if (age % 4 == 0) for (i in 0 until 16) {
                val a = Math.PI * 2 * i / 16
                particle(ModParticles.GLOW, pos.add(cos(a) * radius, 0.1, sin(a) * radius), 0.0, 0.03, 0.0)
            }
            light?.move(pos.add(0.0, 2.0, 0.0), radius * 3f, 1.2f + 0.3f * rnd.nextFloat())
            false
        })
    }

    private fun brimstone(from: Vec3, to: Vec3, charge: Float) {
        val rnd = Minecraft.getInstance().level!!.random
        val width = 0.07f + 0.025f * charge.coerceIn(0f, 8f)
        BeamRenderer.add(BeamRenderer.Beam(from, to, width, VesselType.BLOOD.rgb, 12))
        val dir = to.subtract(from)
        val steps = (dir.length() * 1.5).toInt().coerceIn(2, 120)
        for (i in 0..steps) {
            val p = from.add(dir.scale(i.toDouble() / steps))
            particle(ModParticles.BLOOD_MOTE, p, (rnd.nextDouble() - 0.5) * 0.05, (rnd.nextDouble() - 0.5) * 0.05, (rnd.nextDouble() - 0.5) * 0.05)
        }
        for (i in 0 until 20) {
            particle(ModParticles.EMBER, to, (rnd.nextDouble() - 0.5) * 0.4, rnd.nextDouble() * 0.3, (rnd.nextDouble() - 0.5) * 0.4)
        }
        val light = VeilFx.light(to, VesselType.BLOOD.rgb, 8f + charge, 1.6f)
        var age = 0
        running.add(Running { if (age++ >= 8) { VeilFx.release(light); true } else false })
    }

    private fun blink(from: Vec3, to: Vec3, player: Vec3?) {
        val rnd = Minecraft.getInstance().level!!.random
        for (end in arrayOf(from, to)) {
            for (i in 0 until 30) {
                val a = rnd.nextDouble() * Math.PI * 2
                val up = rnd.nextDouble() * 2.0 - 0.2
                particle(ModParticles.VOID_SPARK, end.add(0.0, 0.9, 0.0), cos(a) * 0.25, up * 0.1, sin(a) * 0.25)
            }
        }
        val dir = to.subtract(from)
        val steps = (dir.length() * 2).toInt().coerceIn(2, 100)
        for (i in 0..steps) particle(ModParticles.VOID_SPARK, from.add(dir.scale(i.toDouble() / steps)).add(0.0, 1.0, 0.0), 0.0, 0.01, 0.0)
        if (player != null && (player.distanceTo(to) < 3.0 || player.distanceTo(from) < 3.0)) {
            ScreenFx.pulse(ScreenFx.CHROMA, 0.85f, 18, VesselType.SPACE.rgb)
        }
        val light = VeilFx.light(to.add(0.0, 1.0, 0.0), VesselType.SPACE.rgb, 7f, 1.2f)
        var age = 0
        running.add(Running { if (age++ >= 10) { VeilFx.release(light); true } else false })
    }

    private fun oceanDash(entity: Entity, ticks: Int, self: Boolean) {
        val rnd = Minecraft.getInstance().level!!.random
        var age = 0
        if (self) ScreenFx.pulse(ScreenFx.CHROMA, 0.6f, ticks + 6, VesselType.OCEANS.rgb)
        running.add(Running {
            if (age++ >= ticks || entity.isRemoved) return@Running true
            val c = entity.position().add(0.0, entity.bbHeight * 0.5, 0.0)
            val back = entity.deltaMovement.normalize().scale(-0.3)
            repeat(5) {
                particle(
                    ModParticles.TIDE, c.add((rnd.nextDouble() - 0.5) * 0.8, (rnd.nextDouble() - 0.5) * 0.8, (rnd.nextDouble() - 0.5) * 0.8),
                    back.x + (rnd.nextDouble() - 0.5) * 0.1, back.y + 0.03, back.z + (rnd.nextDouble() - 0.5) * 0.1
                )
            }
            false
        })
    }
}
