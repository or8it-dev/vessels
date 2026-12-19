package net.voiddev.vessels.client.fx

import net.minecraft.client.Minecraft
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.phys.Vec3
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.power.WeaponAbilities
import kotlin.math.cos
import kotlin.math.sin

/** Client visuals for the weapon abilities: a Veil point light, an expanding ring, and a screen pulse in the deity's style. */
object WeaponFx {
    private fun part(t: ParticleOptions, p: Vec3, vy: Double = 0.02) {
        Minecraft.getInstance().level?.addParticle(t, true, p.x, p.y, p.z, 0.0, vy, 0.0)
    }

    fun play(p: FxPayload) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val a = WeaponAbilities.all.getOrNull(p.ticks) ?: return
        val caster = if (p.entityId >= 0) level.getEntity(p.entityId) else null
        val local = mc.player
        val rgb = a.vessel.rgb
        val center = p.pos
        val near = local != null && local.position().distanceTo(center) < 24.0

        val light = VeilFx.light(center.add(0.0, 1.0, 0.0), rgb, 7f, 1.2f)
        var age = 0
        val life = 14
        FxManager.runTask {
            if (age >= life) { VeilFx.release(light); true } else {
                val at = if (caster != null && !caster.isRemoved) caster.position().add(0.0, 1.0, 0.0) else center.add(0.0, 1.0, 0.0)
                light?.move(at, 7f, 1.2f * (1f - age / life.toFloat() * 0.8f))
                val r = 0.6 + age * 0.35
                val spark = when (a.vessel) {
                    VesselType.LIGHT -> ParticleTypes.END_ROD
                    VesselType.FLAME -> ParticleTypes.FLAME
                    VesselType.OCEANS -> ParticleTypes.BUBBLE_POP
                    VesselType.EARTH -> ParticleTypes.CAMPFIRE_COSY_SMOKE
                    VesselType.SPACE -> ParticleTypes.REVERSE_PORTAL
                    VesselType.BLOOD -> ParticleTypes.DAMAGE_INDICATOR
                }
                for (i in 0 until 16) {
                    val ang = Math.PI * 2 * i / 16
                    part(spark, center.add(cos(ang) * r, 0.2, sin(ang) * r))
                }
                age++
                false
            }
        }
        if (near) {
            val mode = when (a.vessel) {
                VesselType.LIGHT -> ScreenFx.FLASH
                VesselType.FLAME -> ScreenFx.HEAT
                VesselType.OCEANS -> ScreenFx.WATER
                VesselType.EARTH -> ScreenFx.QUAKE
                VesselType.SPACE -> ScreenFx.VOID
                VesselType.BLOOD -> ScreenFx.VIGNETTE
            }
            ScreenFx.pulse(mode, if (caster === local) 0.7f else 0.35f, 16, rgb)
        }
    }
}
