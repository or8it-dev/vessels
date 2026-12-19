package net.voiddev.vessels.power

import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageTypes
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.projectile.AbstractArrow
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.voiddev.vessels.core.Mods
import net.voiddev.vessels.core.Scheduler
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.item.DeityWeaponItem
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.network.WeaponCdPayload
import net.voiddev.vessels.skills.SkillEffects
import java.util.UUID

/**
 * Powers of the six deity weapons. Each weapon has one passive (applied on hit while you hold it) and two or three
 * actives, fired with the Weapon 1 / 2 / 3 keys while the weapon is in your main hand. Cooldowns are per ability
 * and honour the "any.cooldown" skill effect. Only the owning vessel can ever hold its weapon, so no extra check.
 */
object WeaponAbilities {
    class Ability(
        val vessel: VesselType,
        val id: String,
        val name: String,
        val desc: String,
        val cooldown: Int,
        val run: (ServerPlayer) -> Boolean,
    )

    class Passive(val name: String, val desc: String)

    val passives: Map<VesselType, Passive> = mapOf(
        VesselType.LIGHT to Passive("Radiant Edge", "Extra damage to undead and in daylight."),
        VesselType.BLOOD to Passive("Lifesteal", "Heal for 20% of the damage you deal."),
        VesselType.EARTH to Passive("Stunning Blows", "25% chance to stun on hit."),
        VesselType.OCEANS to Passive("Frostbite Bolts", "Bolts slow and freeze the target."),
        VesselType.SPACE to Passive("Weightless Touch", "Hits make enemies float."),
        VesselType.FLAME to Passive("Long Reach", "+2.5 reach and hits set enemies on fire."),
    )

    private val cooldownEnd = HashMap<UUID, HashMap<String, Long>>()
    private var busy = false

    // ---- helpers -----------------------------------------------------------------------------------------------

    private fun near(p: ServerPlayer, r: Double, at: Vec3 = p.position()): List<LivingEntity> =
        p.serverLevel().getEntitiesOfClass(LivingEntity::class.java, AABB(at, at).inflate(r)) {
            it !== p && it.isAlive && !it.isSpectator && it !is ArmorStand
        }

    private fun magic(p: ServerPlayer, t: LivingEntity, amount: Float, id: String = "ability") {
        busy = true
        try { t.hurt(AbilityDamage.source(p.serverLevel(), id, p), amount) } finally { busy = false }
    }

    private fun fx(e: LivingEntity, eff: Holder<MobEffect>, ticks: Int, amp: Int = 0) {
        e.addEffect(MobEffectInstance(eff, ticks, amp))
    }

    private fun push(e: LivingEntity, v: Vec3) {
        e.deltaMovement = v
        e.hurtMarked = true
    }

    private fun puff(p: ServerPlayer, particle: ParticleOptions, count: Int, spread: Double, at: Vec3 = p.position().add(0.0, 1.0, 0.0), speed: Double = 0.05) {
        p.serverLevel().sendParticles(particle, at.x, at.y, at.z, count, spread, spread * 0.6, spread, speed)
    }

    private fun sound(p: ServerPlayer, s: net.minecraft.sounds.SoundEvent, pitch: Float = 1f, vol: Float = 1f) {
        p.serverLevel().playSound(null, p.blockPosition(), s, SoundSource.PLAYERS, vol, pitch)
    }

    private fun repeat(p: ServerPlayer, times: Int, every: Int, body: () -> Unit) {
        for (i in 1..times) Scheduler.runLater(i * every) { if (p.isAlive && !p.isRemoved) body() }
    }

    private fun flat(v: Vec3): Vec3 {
        val f = v.multiply(1.0, 0.0, 1.0)
        return if (f.lengthSqr() < 1.0E-4) Vec3(0.0, 0.0, 1.0) else f.normalize()
    }

    /** The point the player is aiming at (first block or entity within [range]). */
    private fun aim(p: ServerPlayer, range: Double): Vec3 {
        val level = p.serverLevel()
        val start = p.eyePosition
        val far = start.add(p.lookAngle.scale(range))
        val block = level.clip(ClipContext(start, far, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
        val limit = if (block.type != HitResult.Type.MISS) block.location else far
        val hit = ProjectileUtil.getEntityHitResult(level, p, start, limit, AABB(start, limit).inflate(1.0)) {
            it is LivingEntity && it.isAlive && it !is ArmorStand && !it.isSpectator && it !== p
        }
        return hit?.location ?: limit
    }

    /** Where a ray from the eyes along [dir] stops (a wall or [range] blocks). */
    private fun rayEnd(p: ServerPlayer, dir: Vec3, range: Double): Vec3 {
        val start = p.eyePosition
        val far = start.add(dir.scale(range))
        val block = p.serverLevel().clip(ClipContext(start, far, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
        return if (block.type != HitResult.Type.MISS) block.location else far
    }

    /** Everything within [width] of the ray from the eyes along [dir], up to the first wall. */
    private fun along(p: ServerPlayer, dir: Vec3, range: Double, width: Double): List<LivingEntity> {
        val start = p.eyePosition
        val end = rayEnd(p, dir, range)
        val len = end.subtract(start).length()
        if (len < 0.5) return emptyList()
        val d = end.subtract(start).normalize()
        return p.serverLevel().getEntitiesOfClass(LivingEntity::class.java, AABB(start, end).inflate(width + 1.0)) {
            if (it === p || !it.isAlive || it.isSpectator || it is ArmorStand) false else {
                val rel = it.position().add(0.0, it.bbHeight / 2.0, 0.0).subtract(start)
                val t = rel.dot(d)
                t in 0.0..len && rel.subtract(d.scale(t)).length() <= width + it.bbWidth / 2.0
            }
        }
    }

    private fun trail(p: ServerPlayer, dir: Vec3, range: Double, particle: ParticleOptions, step: Double = 0.7) {
        val start = p.eyePosition.add(dir.scale(0.8)).subtract(0.0, 0.2, 0.0)
        val end = rayEnd(p, dir, range)
        val len = end.subtract(start).length()
        var d = 0.0
        while (d < len) {
            val at = start.add(dir.scale(d))
            p.serverLevel().sendParticles(particle, at.x, at.y, at.z, 1, 0.05, 0.05, 0.05, 0.0)
            d += step
        }
    }

    // ---- the abilities -----------------------------------------------------------------------------------------

    val all: List<Ability> = listOf(
        // Light sword
        Ability(VesselType.LIGHT, "sunbeam_slash", "Sunbeam Slash", "A crescent of light cuts through everything in front of you.", 160) { p ->
            val dir = p.lookAngle
            for (t in along(p, dir, 14.0, 1.3)) {
                magic(p, t, if (t.type.`is`(net.minecraft.tags.EntityTypeTags.UNDEAD)) 12f else 8f, "sunbeam_slash")
                if (t.type.`is`(net.minecraft.tags.EntityTypeTags.UNDEAD)) t.igniteForSeconds(4f)
            }
            trail(p, dir, 14.0, ParticleTypes.END_ROD, 0.5)
            sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 1.4f); sound(p, SoundEvents.BEACON_POWER_SELECT, 1.8f, 0.6f)
            true
        },
        Ability(VesselType.LIGHT, "dawnstep", "Dawnstep", "Step forward in a flash of light, healing allies where you land.", 220) { p ->
            val look = p.lookAngle
            val level = p.serverLevel()
            var best = 0.0
            var d = 1.0
            while (d <= 8.0) {
                if (level.noCollision(p, p.boundingBox.move(look.scale(d)))) best = d else break
                d += 0.5
            }
            if (best < 2.0) false else {
                puff(p, ParticleTypes.END_ROD, 40, 0.5)
                val to = p.position().add(look.scale(best))
                p.teleportTo(to.x, to.y, to.z)
                p.fallDistance = 0f
                for (t in near(p, 5.0)) if (t is net.minecraft.world.entity.player.Player) t.heal(5f)
                p.heal(3f); fx(p, MobEffects.MOVEMENT_SPEED, 40, 1)
                puff(p, ParticleTypes.END_ROD, 60, 2.0); puff(p, ParticleTypes.HEART, 6, 0.6)
                sound(p, SoundEvents.ENDERMAN_TELEPORT, 1.5f)
                true
            }
        },
        // Blood axe
        Ability(VesselType.BLOOD, "blood_cleave", "Blood Cleave", "Sweep everything in front of you. Costs 1 heart, refunds more if it hits 2+ enemies.", 140) { p ->
            if (p.health <= 6f) false else {
                p.health = p.health - 2f
                val look = flat(p.lookAngle)
                val hit = near(p, 4.5).filter { flat(it.position().subtract(p.position())).dot(look) > 0.1 }
                for (t in hit) { magic(p, t, 7f, "blood_cleave"); push(t, Vec3(look.x * 0.5, 0.3, look.z * 0.5)) }
                if (hit.size >= 2) p.heal(minOf(8f, 2f + hit.size * 2f))
                puff(p, net.voiddev.vessels.registry.ModParticles.BLOOD_MOTE, 60, 1.6, p.position().add(look.scale(2.0)).add(0.0, 1.0, 0.0))
                puff(p, ParticleTypes.SWEEP_ATTACK, 3, 1.0, p.position().add(look.scale(2.0)).add(0.0, 1.0, 0.0))
                sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 0.7f); sound(p, SoundEvents.WARDEN_SONIC_CHARGE, 1.6f, 0.5f)
                true
            }
        },
        Ability(VesselType.BLOOD, "blood_leap", "Blood Leap", "Lunge forward; enemies at the landing are bitten and heal you.", 200) { p ->
            val look = p.lookAngle
            push(p, Vec3(look.x * 1.7, 0.35, look.z * 1.7))
            p.fallDistance = 0f
            repeat(p, 5, 3) {
                puff(p, net.voiddev.vessels.registry.ModParticles.BLOOD_MOTE, 10, 0.3)
                for (t in near(p, 2.2)) { magic(p, t, 3f, "blood_leap"); p.heal(1f); fx(t, MobEffects.WEAKNESS, 40) }
            }
            sound(p, SoundEvents.RAVAGER_ROAR, 1.2f, 1.2f)
            true
        },
        // Earth mace
        Ability(VesselType.EARTH, "earth_slam", "Earth Slam", "Slam the ground: damages and launches everything around you, stone bursts up.", 240) { p ->
            for (t in near(p, 6.0)) {
                magic(p, t, 9f, "earth_slam")
                val away = flat(t.position().subtract(p.position()))
                push(t, Vec3(away.x * 0.5, 0.9, away.z * 0.5))
            }
            for (i in 0 until 6) {
                val a = Math.PI * 2 * i / 6
                SecondaryAbilities.spike(p.serverLevel(), BlockPos.containing(p.position().add(Math.cos(a) * 3.0, 0.0, Math.sin(a) * 3.0)), 2, i)
            }
            puff(p, ParticleTypes.EXPLOSION, 8, 2.5); puff(p, ParticleTypes.CAMPFIRE_COSY_SMOKE, 25, 3.0, speed = 0.02)
            sound(p, SoundEvents.GENERIC_EXPLODE.value(), 0.7f, 0.7f)
            true
        },
        Ability(VesselType.EARTH, "rockslide_dash", "Rockslide Dash", "Dash forward, leaving a ridge of stone behind you.", 200) { p ->
            val dir = flat(p.lookAngle)
            push(p, Vec3(dir.x * 2.0, 0.15, dir.z * 2.0))
            p.fallDistance = 0f
            for (i in 1..6) Scheduler.runLater(i * 2) {
                if (p.isAlive) {
                    SecondaryAbilities.spike(p.serverLevel(), BlockPos.containing(p.position().subtract(dir.scale(2.5))), 2, 0)
                    for (t in near(p, 2.5)) { magic(p, t, 3f, "rockslide_dash"); push(t, Vec3(t.deltaMovement.x, 0.5, t.deltaMovement.z)) }
                }
            }
            sound(p, SoundEvents.STONE_BREAK, 0.6f)
            true
        },
        // Oceans crossbow
        Ability(VesselType.OCEANS, "tidal_volley", "Tidal Volley", "Fire a fan of five water bolts that slow what they hit.", 180) { p ->
            val look = p.lookAngle
            for (i in -2..2) {
                val dir = look.yRot((i * 9.0 * Math.PI / 180.0).toFloat())
                val first = along(p, dir, 22.0, 0.5).minByOrNull { it.distanceToSqr(p) }
                if (first != null) { magic(p, first, 5f, "tidal_volley"); fx(first, MobEffects.MOVEMENT_SLOWDOWN, 50, 1) }
                trail(p, dir, 22.0, ParticleTypes.BUBBLE_POP, 0.8)
                trail(p, dir, 22.0, ParticleTypes.SPLASH, 1.6)
            }
            sound(p, SoundEvents.CROSSBOW_SHOOT, 1.2f); sound(p, SoundEvents.PLAYER_SPLASH_HIGH_SPEED, 1.2f, 0.7f)
            true
        },
        Ability(VesselType.OCEANS, "riptide_dash", "Riptide Dash", "A rushing water dash that hurts and slows enemies you pass.", 200) { p ->
            val look = p.lookAngle
            push(p, Vec3(look.x * 2.0, 0.1 + look.y * 0.6, look.z * 2.0))
            p.fallDistance = 0f
            fx(p, MobEffects.DOLPHINS_GRACE, 40)
            ModNetwork.toNear(p.serverLevel(), p.position(), FxPayload(FxKind.OCEAN_DASH, p.id, p.position(), p.position(), 0f, 12))
            repeat(p, 6, 2) {
                for (t in near(p, 2.5)) { magic(p, t, 3f, "riptide_dash"); fx(t, MobEffects.MOVEMENT_SLOWDOWN, 40, 1) }
                puff(p, ParticleTypes.SPLASH, 25, 0.8)
            }
            sound(p, SoundEvents.PLAYER_SPLASH_HIGH_SPEED, 0.9f)
            true
        },
        // Space orb
        Ability(VesselType.SPACE, "gravity_shift", "Gravity Shift", "Flip gravity around your crosshair: enemies rise, then crash back down.", 360) { p ->
            val c = aim(p, 25.0)
            val caught = near(p, 6.0, c)
            for (t in caught) fx(t, MobEffects.LEVITATION, 60, 2)
            repeat(p, 12, 5) { puff(p, ParticleTypes.REVERSE_PORTAL, 25, 2.5, c) }
            Scheduler.runLater(62) {
                for (t in caught) if (t.isAlive) { push(t, Vec3(t.deltaMovement.x, -1.3, t.deltaMovement.z)); if (p.isAlive) magic(p, t, 4f, "gravity_shift") }
            }
            sound(p, SoundEvents.ENDERMAN_TELEPORT, 0.5f)
            true
        },
        Ability(VesselType.SPACE, "repulse", "Repulse", "A shockwave that blows everyone nearby away, players included.", 240) { p ->
            for (t in near(p, 9.0)) {
                val away = flat(t.position().subtract(p.position()))
                push(t, Vec3(away.x * 2.2, 0.55, away.z * 2.2))
            }
            puff(p, ParticleTypes.END_ROD, 70, 4.0, speed = 0.2); puff(p, ParticleTypes.PORTAL, 80, 3.0)
            sound(p, SoundEvents.WARDEN_SONIC_BOOM, 1.0f, 1.3f)
            true
        },
        Ability(VesselType.SPACE, "sky_orb", "Sky Orb", "Your orb rises and rains pulses of starlight on the target area.", 400) { p ->
            val c = aim(p, 30.0)
            val lvl = p.serverLevel()
            for (i in 1..6) Scheduler.runLater(i * 10) {
                for (k in 0..8) lvl.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 10.0 - k, c.z, 4, 0.3, 0.1, 0.3, 0.02)
                lvl.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y + 0.3, c.z, 1, 1.5, 0.1, 1.5, 0.0)
                lvl.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 1.4f, 0.6f)
                if (p.isAlive) for (t in near(p, 3.5, c)) magic(p, t, 5f, "sky_orb")
            }
            sound(p, SoundEvents.BEACON_POWER_SELECT, 1.8f)
            true
        },
        // Flame spear
        Ability(VesselType.FLAME, "flame_beam", "Flame Beam", "Hold a searing beam of fire on whatever you look at for 2 seconds.", 400) { p ->
            repeat(p, 20, 2) {
                val dir = p.lookAngle
                for (t in along(p, dir, 14.0, 0.9)) { magic(p, t, 1f, "flame_beam"); t.igniteForSeconds(4f) }
                trail(p, dir, 14.0, ParticleTypes.FLAME, 0.5)
                if (p.tickCount % 3 == 0) trail(p, dir, 14.0, ParticleTypes.SMALL_FLAME, 1.0)
                sound(p, SoundEvents.FIRECHARGE_USE, 1.3f, 0.5f)
            }
            true
        },
        Ability(VesselType.FLAME, "fire_dash", "Fire Dash", "Dash forward in a trail of fire that burns everything it touches.", 220) { p ->
            val look = p.lookAngle
            push(p, Vec3(look.x * 2.0, 0.15, look.z * 2.0))
            p.fallDistance = 0f
            fx(p, MobEffects.FIRE_RESISTANCE, 60)
            repeat(p, 8, 2) {
                for (t in near(p, 2.5)) { t.igniteForSeconds(5f); magic(p, t, 3f, "fire_dash") }
                puff(p, ParticleTypes.FLAME, 25, 0.5); puff(p, ParticleTypes.LAVA, 3, 0.4)
            }
            sound(p, SoundEvents.BLAZE_SHOOT, 1.2f)
            true
        },
    )

    fun forVessel(v: VesselType?): List<Ability> = if (v == null) emptyList() else all.filter { it.vessel == v }

    /** The deity weapon in the player's main hand, if it belongs to their vessel. */
    fun held(p: net.minecraft.world.entity.player.Player, vessel: VesselType?): DeityWeaponItem? {
        val item = p.mainHandItem.item as? DeityWeaponItem ?: return null
        return if (item.vessel == vessel) item else null
    }

    // ---- using -------------------------------------------------------------------------------------------------

    fun use(p: ServerPlayer, slot: Int) {
        val vessel = VesselManager.typeOf(p)
        val w = held(p, vessel) ?: return
        val a = forVessel(w.vessel).getOrNull(slot) ?: return
        val map = cooldownEnd.getOrPut(p.uuid) { HashMap() }
        val now = p.level().gameTime
        val left = (map[a.id] ?: 0L) - now
        if (left > 0) { p.displayClientMessage(Component.literal("${a.name}: %.1fs".format(left / 20.0)), true); return }
        val from = p.position()
        if (!a.run(p)) return
        ModNetwork.toNear(p.serverLevel(), from, FxPayload(FxKind.WEAPON, p.id, from, aim(p, 14.0), 0f, all.indexOf(a)))
        val less = (SkillEffects.value(p, "any.cooldown") / 100.0).coerceIn(0.0, 0.9)
        val len = (a.cooldown * (1.0 - less)).toInt().coerceAtLeast(1)
        map[a.id] = now + len
        ModNetwork.toPlayer(p, WeaponCdPayload(all.indexOf(a), len))
    }

    // ---- passives ----------------------------------------------------------------------------------------------

    private fun heldAnyHand(p: ServerPlayer, vessel: VesselType?): DeityWeaponItem? {
        for (stack in listOf(p.mainHandItem, p.offhandItem)) {
            val item = stack.item as? DeityWeaponItem ?: continue
            if (item.vessel == vessel) return item
        }
        return null
    }

    /** AFTER_DAMAGE: [victim] took [taken] from [source]. */
    fun onHit(victim: LivingEntity, source: DamageSource, taken: Float) {
        if (busy || taken <= 0f) return
        val p = source.entity as? ServerPlayer ?: return
        if (p === victim) return
        val vessel = VesselManager.typeOf(p) ?: return
        val w = heldAnyHand(p, vessel) ?: return
        val melee = source.`is`(DamageTypes.PLAYER_ATTACK)
        val bolt = source.directEntity is AbstractArrow
        when (w.vessel) {
            VesselType.LIGHT -> if (melee) {
                val undead = victim.type.`is`(net.minecraft.tags.EntityTypeTags.UNDEAD)
                val day = p.serverLevel().isDay && p.serverLevel().canSeeSky(p.blockPosition())
                if (undead || day) { magic(p, victim, if (undead) 5f else 2f, "holy_light"); puff(p, ParticleTypes.END_ROD, 8, 0.3, victim.position().add(0.0, 1.0, 0.0)) }
            }
            VesselType.BLOOD -> if (melee) { p.heal(taken * 0.2f); puff(p, net.voiddev.vessels.registry.ModParticles.BLOOD_MOTE, 6, 0.3, victim.position().add(0.0, 1.0, 0.0)) }
            VesselType.EARTH -> if (melee && p.random.nextFloat() < 0.25f) {
                fx(victim, MobEffects.MOVEMENT_SLOWDOWN, 25, 6)
                fx(victim, MobEffects.WEAKNESS, 40)
                puff(p, ParticleTypes.CRIT, 12, 0.4, victim.position().add(0.0, 1.0, 0.0))
                p.serverLevel().playSound(null, victim.blockPosition(), SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.5f, 1.4f)
            }
            VesselType.OCEANS -> if (bolt) {
                victim.ticksFrozen = victim.ticksRequiredToFreeze + 80
                fx(victim, MobEffects.MOVEMENT_SLOWDOWN, 60, 2)
                puff(p, ParticleTypes.SNOWFLAKE, 14, 0.4, victim.position().add(0.0, 1.0, 0.0))
            }
            VesselType.SPACE -> if (melee) fx(victim, MobEffects.LEVITATION, 25, 0)
            VesselType.FLAME -> if (melee) victim.remainingFireTicks = maxOf(victim.remainingFireTicks, 80)
        }
    }

    /** Every tick: the spear's extra reach while it is in hand. */
    fun tick(p: ServerPlayer, vessel: VesselType?) {
        val reach = if (held(p, vessel)?.vessel == VesselType.FLAME) 2.5 else 0.0
        Mods.set(p, Attributes.ENTITY_INTERACTION_RANGE, "weapon_reach", reach, Operation.ADD_VALUE)
    }

    fun forget(p: ServerPlayer) { cooldownEnd.remove(p.uuid) }
}
