package net.voiddev.vessels.power

import net.minecraft.core.Holder
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.BlockParticleOption
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.core.Scheduler
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.skills.SkillEffects
import java.util.UUID

/**
 * Secondary abilities (key G, cycle with H). Each one is unlocked by a toggle skill effect "sec.<vessel>.<id>"
 * that you attach to a skill in the skill-tree editor. Cooldowns are per ability.
 */
object SecondaryAbilities {
    class Ability(
        val vessel: VesselType,
        val id: String,
        val name: String,
        val desc: String,
        val cooldown: Int,
        val run: (ServerPlayer) -> Boolean,
    ) {
        val key: String get() = "sec.${vessel.name.lowercase()}.$id"
    }

    private val selected = HashMap<UUID, String>()
    private val cooldownEnd = HashMap<UUID, HashMap<String, Long>>()
    private val cooldownLen = HashMap<UUID, HashMap<String, Int>>()

    // ---- helpers -----------------------------------------------------------------------------------------------

    private fun near(p: ServerPlayer, r: Double): List<LivingEntity> =
        p.serverLevel().getEntitiesOfClass(LivingEntity::class.java, p.boundingBox.inflate(r)) {
            it !== p && it.isAlive && !it.isSpectator && it !is ArmorStand
        }

    private fun magic(p: ServerPlayer, t: LivingEntity, amount: Float, id: String = "ability") {
        t.hurt(AbilityDamage.source(p.serverLevel(), id, p), amount)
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

    /** Where the player is looking: first entity or block within [range], else the far point. */
    /** The last point an ability aimed at (sent to clients so the visuals land in the right place). */
    private var lastAim: Vec3? = null

    /** Spike made of real blocks that rises out of the ground and sinks back after a moment. */
    fun spike(level: ServerLevel, near: BlockPos, height: Int, delay: Int) {
        var base: BlockPos? = null
        for (dy in 2 downTo -3) {
            val pos = near.offset(0, dy, 0)
            val below = pos.below()
            if (level.getBlockState(pos).isAir && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) { base = pos; break }
        }
        val b = base ?: return
        val placed = ArrayList<Pair<BlockPos, BlockState>>()
        for (h in 0 until height) {
            val pos = b.above(h)
            if (!level.getBlockState(pos).isAir) break
            val state = if (h == height - 1) Blocks.POINTED_DRIPSTONE.defaultBlockState() else Blocks.DRIPSTONE_BLOCK.defaultBlockState()
            Scheduler.runLater(delay + h * 2) {
                if (level.getBlockState(pos).isAir) {
                    level.setBlock(pos, state, 3)
                    placed.add(pos to state)
                    level.sendParticles(BlockParticleOption(ParticleTypes.BLOCK, Blocks.DRIPSTONE_BLOCK.defaultBlockState()), pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, 8, 0.3, 0.3, 0.3, 0.05)
                    level.playSound(null, pos, SoundEvents.POINTED_DRIPSTONE_LAND, SoundSource.BLOCKS, 0.7f, 0.9f + h * 0.1f)
                }
            }
        }
        // Sink back: only remove blocks that are still ours (never touch anything a player changed).
        Scheduler.runLater(delay + 60) {
            for ((pos, state) in placed.asReversed()) {
                if (level.getBlockState(pos).block == state.block) {
                    level.sendParticles(BlockParticleOption(ParticleTypes.BLOCK, Blocks.DRIPSTONE_BLOCK.defaultBlockState()), pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, 6, 0.3, 0.3, 0.3, 0.03)
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)
                }
            }
        }
    }

    private fun aim(p: ServerPlayer, range: Double): Vec3 {
        val level = p.serverLevel()
        val start = p.eyePosition
        val far = start.add(p.lookAngle.scale(range))
        val block = level.clip(ClipContext(start, far, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
        val limit = if (block.type != HitResult.Type.MISS) block.location else far
        val hit = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(
            level, p, start, limit, net.minecraft.world.phys.AABB(start, limit).inflate(1.0)
        ) { it is LivingEntity && it.isAlive && it !is ArmorStand && !it.isSpectator && it !== p }
        return (hit?.location ?: limit).also { lastAim = it }
    }

    private fun pull(p: ServerPlayer, center: Vec3, radius: Double, strength: Double) {
        for (t in p.serverLevel().getEntitiesOfClass(LivingEntity::class.java, net.minecraft.world.phys.AABB(center, center).inflate(radius)) {
            it !== p && it.isAlive && !it.isSpectator && it !is ArmorStand
        }) {
            val d = center.subtract(t.position())
            if (d.lengthSqr() < 0.25) continue
            push(t, t.deltaMovement.scale(0.4).add(d.normalize().scale(strength)))
        }
    }

    private fun repeat(p: ServerPlayer, times: Int, every: Int, body: () -> Unit) {
        for (i in 1..times) Scheduler.runLater(i * every) { if (p.isAlive && !p.isRemoved) body() }
    }

    // ---- the abilities -----------------------------------------------------------------------------------------

    val all: List<Ability> = listOf(
        // Oceans
        Ability(VesselType.OCEANS, "tidal_wave", "Tidal Wave", "Shoves nearby enemies away and slows them.", 200) { p ->
            val targets = near(p, 6.0)
            for (t in targets) {
                push(t, t.position().subtract(p.position()).multiply(1.0, 0.0, 1.0).normalize().scale(1.6).add(0.0, 0.4, 0.0))
                fx(t, MobEffects.MOVEMENT_SLOWDOWN, 60, 1)
            }
            puff(p, ParticleTypes.SPLASH, 120, 3.0); puff(p, ParticleTypes.BUBBLE_POP, 40, 3.0)
            sound(p, SoundEvents.PLAYER_SPLASH_HIGH_SPEED, 0.8f)
            true
        },
        Ability(VesselType.OCEANS, "bubble_shield", "Bubble Shield", "Resistance and absorption hearts for 8 seconds.", 400) { p ->
            fx(p, MobEffects.DAMAGE_RESISTANCE, 160, 1); fx(p, MobEffects.ABSORPTION, 160, 1)
            puff(p, ParticleTypes.BUBBLE, 40, 0.8); sound(p, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT)
            true
        },
        Ability(VesselType.OCEANS, "whirlpool", "Whirlpool", "Drags enemies at your crosshair together.", 300) { p ->
            val c = aim(p, 20.0)
            repeat(p, 10, 6) { pull(p, c, 6.0, 0.35); puff(p, ParticleTypes.BUBBLE_POP, 25, 2.0, c) }
            sound(p, SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT)
            true
        },
        Ability(VesselType.OCEANS, "tide_heal", "Tide Heal", "Heals you, clears fire and gives regeneration.", 500) { p ->
            p.heal(6f); p.clearFire(); fx(p, MobEffects.REGENERATION, 100, 1)
            puff(p, ParticleTypes.HEART, 8, 0.6); puff(p, ParticleTypes.SPLASH, 40, 0.7)
            sound(p, SoundEvents.PLAYER_SPLASH)
            true
        },
        // Flame
        Ability(VesselType.FLAME, "fire_nova", "Fire Nova", "Burns and hurts everything around you.", 240) { p ->
            for (t in near(p, 5.0)) { t.igniteForSeconds(5f); magic(p, t, 5f, "fire_nova") }
            puff(p, ParticleTypes.FLAME, 150, 3.0); puff(p, ParticleTypes.LAVA, 20, 2.0)
            sound(p, SoundEvents.BLAZE_SHOOT, 0.7f)
            true
        },
        Ability(VesselType.FLAME, "fire_leap", "Fire Leap", "Launches you forward and up in a flame trail.", 160) { p ->
            val look = p.lookAngle
            push(p, Vec3(look.x * 1.4, 0.7, look.z * 1.4))
            p.fallDistance = 0f
            repeat(p, 8, 2) { puff(p, ParticleTypes.FLAME, 15, 0.3) }
            sound(p, SoundEvents.FIRECHARGE_USE)
            true
        },
        Ability(VesselType.FLAME, "magma_shield", "Magma Shield", "Fire aura: resistance and burning for anyone who gets close.", 400) { p ->
            fx(p, MobEffects.DAMAGE_RESISTANCE, 160, 1); fx(p, MobEffects.FIRE_RESISTANCE, 200)
            repeat(p, 8, 20) {
                for (t in near(p, 3.0)) { t.igniteForSeconds(3f); magic(p, t, 2f, "magma_shield") }
                puff(p, ParticleTypes.FLAME, 40, 1.5)
            }
            sound(p, SoundEvents.FIRECHARGE_USE, 0.6f)
            true
        },
        Ability(VesselType.FLAME, "meteor", "Meteor", "Calls a meteor down on your crosshair.", 360) { p ->
            val c = aim(p, 40.0)
            val lvl = p.serverLevel()
            for (i in 0..6) Scheduler.runLater(i * 2) { lvl.sendParticles(ParticleTypes.FLAME, c.x, c.y + 14.0 - i * 2.0, c.z, 12, 0.3, 0.3, 0.3, 0.02) }
            Scheduler.runLater(16) {
                lvl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y + 0.5, c.z, 1, 0.0, 0.0, 0.0, 0.0)
                lvl.playSound(null, c.x, c.y, c.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.5f, 0.8f)
                if (p.isAlive) for (t in lvl.getEntitiesOfClass(LivingEntity::class.java, net.minecraft.world.phys.AABB(c, c).inflate(4.0)) { it !== p && it.isAlive && it !is ArmorStand }) {
                    t.igniteForSeconds(6f); magic(p, t, 10f, "meteor")
                    push(t, t.position().subtract(c).normalize().scale(0.8).add(0.0, 0.5, 0.0))
                }
            }
            true
        },
        // Earth
        Ability(VesselType.EARTH, "stone_skin", "Stone Skin", "Heavy resistance but slower for 8 seconds.", 400) { p ->
            fx(p, MobEffects.DAMAGE_RESISTANCE, 160, 2); fx(p, MobEffects.MOVEMENT_SLOWDOWN, 160, 0)
            puff(p, ParticleTypes.POOF, 25, 0.6); sound(p, SoundEvents.STONE_PLACE, 0.6f)
            true
        },
        Ability(VesselType.EARTH, "quake", "Quake", "Slams the ground: damages and launches nearby enemies.", 260) { p ->
            for (t in near(p, 5.0)) { magic(p, t, 6f, "quake"); push(t, Vec3(t.deltaMovement.x, 0.8, t.deltaMovement.z)) }
            puff(p, ParticleTypes.EXPLOSION, 10, 2.5); puff(p, ParticleTypes.CAMPFIRE_COSY_SMOKE, 20, 2.5, speed = 0.02)
            sound(p, SoundEvents.GENERIC_EXPLODE.value(), 0.6f, 0.8f)
            true
        },
        Ability(VesselType.EARTH, "earth_spikes", "Earth Spikes", "A line of stone spikes bursts out of the ground in front of you.", 220) { p ->
            val dir = p.lookAngle.multiply(1.0, 0.0, 1.0).normalize()
            val hit = HashSet<LivingEntity>()
            val lvl = p.serverLevel()
            for (i in 1..10) Scheduler.runLater(i) {
                val at = p.position().add(dir.scale(i.toDouble()))
                spike(lvl, BlockPos.containing(at), 2 + (i % 2), 0)
                for (t in lvl.getEntitiesOfClass(LivingEntity::class.java, net.minecraft.world.phys.AABB(at, at).inflate(1.0, 1.5, 1.0)) { it !== p && it.isAlive && it !is ArmorStand }) {
                    if (hit.add(t)) { magic(p, t, 7f, "earth_spikes"); push(t, Vec3(t.deltaMovement.x, 0.6, t.deltaMovement.z)) }
                }
            }
            true
        },
        Ability(VesselType.EARTH, "miners_focus", "Miner's Focus", "Haste and night vision for 30 seconds.", 600) { p ->
            fx(p, MobEffects.DIG_SPEED, 600, 2); fx(p, MobEffects.NIGHT_VISION, 600)
            sound(p, SoundEvents.AMETHYST_BLOCK_CHIME)
            true
        },
        // Space
        Ability(VesselType.SPACE, "gravity_well", "Gravity Well", "Pulls enemies at your crosshair into one spot.", 300) { p ->
            val c = aim(p, 25.0)
            repeat(p, 12, 5) { pull(p, c, 7.0, 0.45); puff(p, ParticleTypes.REVERSE_PORTAL, 30, 2.0, c) }
            sound(p, SoundEvents.ENDERMAN_TELEPORT, 0.6f)
            true
        },
        Ability(VesselType.SPACE, "phase_step", "Phase Step", "Short teleport in the direction you look.", 100) { p ->
            val look = p.lookAngle
            val level = p.serverLevel()
            var best = 0.0
            var d = 1.0
            while (d <= 8.0) {
                val box = p.boundingBox.move(look.scale(d))
                if (level.noCollision(p, box)) best = d else break
                d += 0.5
            }
            if (best < 1.0) false else {
                puff(p, ParticleTypes.PORTAL, 40, 0.5)
                val to = p.position().add(look.scale(best))
                lastAim = to
                p.teleportTo(to.x, to.y, to.z)
                p.fallDistance = 0f
                puff(p, ParticleTypes.PORTAL, 40, 0.5)
                sound(p, SoundEvents.ENDERMAN_TELEPORT)
                true
            }
        },
        Ability(VesselType.SPACE, "lift_burst", "Lift Burst", "Floats nearby enemies into the air.", 260) { p ->
            for (t in near(p, 6.0)) fx(t, MobEffects.LEVITATION, 50, 1)
            puff(p, ParticleTypes.END_ROD, 60, 3.0); sound(p, SoundEvents.SHULKER_BULLET_HIT)
            true
        },
        Ability(VesselType.SPACE, "time_slip", "Time Slip", "Speed and high jumps for 8 seconds.", 400) { p ->
            fx(p, MobEffects.MOVEMENT_SPEED, 160, 2); fx(p, MobEffects.JUMP, 160, 2); fx(p, MobEffects.SLOW_FALLING, 160)
            puff(p, ParticleTypes.END_ROD, 30, 0.6); sound(p, SoundEvents.BEACON_ACTIVATE, 1.6f)
            true
        },
        // Blood
        Ability(VesselType.BLOOD, "blood_pact", "Blood Pact", "Pay 4 HP for strength and speed for 10 seconds.", 400) { p ->
            if (p.health <= 6f) false else {
                p.health = p.health - 4f
                fx(p, MobEffects.DAMAGE_BOOST, 200, 1); fx(p, MobEffects.MOVEMENT_SPEED, 200, 1)
                puff(p, net.voiddev.vessels.registry.ModParticles.BLOOD_MOTE, 30, 0.6); sound(p, SoundEvents.WITHER_SPAWN, 1.6f, 0.4f)
                true
            }
        },
        Ability(VesselType.BLOOD, "crimson_burst", "Crimson Burst", "Damages everything around you and heals you for each hit.", 260) { p ->
            val targets = near(p, 5.0)
            for (t in targets) magic(p, t, 4f, "crimson_burst")
            if (targets.isNotEmpty()) p.heal(minOf(8f, targets.size * 2f))
            puff(p, net.voiddev.vessels.registry.ModParticles.BLOOD_MOTE, 80, 2.5); puff(p, ParticleTypes.DAMAGE_INDICATOR, 20, 2.0)
            sound(p, SoundEvents.WARDEN_SONIC_CHARGE, 1.4f, 0.7f)
            true
        },
        Ability(VesselType.BLOOD, "hemorrhage", "Hemorrhage", "Wither and glow the target at your crosshair.", 240) { p ->
            val c = aim(p, 30.0)
            val t = p.serverLevel().getEntitiesOfClass(LivingEntity::class.java, net.minecraft.world.phys.AABB(c, c).inflate(1.5)) { it !== p && it.isAlive && it !is ArmorStand }
                .minByOrNull { it.position().distanceToSqr(c) }
            if (t == null) false else {
                fx(t, MobEffects.WITHER, 120, 1); fx(t, MobEffects.GLOWING, 120); fx(t, MobEffects.WEAKNESS, 120)
                puff(p, ParticleTypes.DAMAGE_INDICATOR, 20, 0.5, t.position().add(0.0, 1.0, 0.0))
                sound(p, SoundEvents.WITHER_HURT, 0.8f)
                true
            }
        },
        Ability(VesselType.BLOOD, "sanguine_rush", "Sanguine Rush", "Instantly fills 40% of your blood meter.", 600) { p ->
            BloodVessel.addMeter(p, net.voiddev.vessels.VesselsConfig.MAX_METER.get() * 0.4)
            puff(p, net.voiddev.vessels.registry.ModParticles.BLOOD_MOTE, 40, 0.6); sound(p, SoundEvents.RESPAWN_ANCHOR_CHARGE, 0.8f)
            true
        },
        // Light
        Ability(VesselType.LIGHT, "holy_nova", "Holy Nova", "Heals nearby players, burns undead.", 260) { p ->
            for (t in near(p, 6.0)) {
                if (t is net.minecraft.world.entity.player.Player) t.heal(6f)
                else if (t.type.`is`(net.minecraft.tags.EntityTypeTags.UNDEAD)) { t.igniteForSeconds(5f); magic(p, t, 8f, "holy_nova") }
            }
            p.heal(4f)
            puff(p, ParticleTypes.END_ROD, 80, 3.0); puff(p, ParticleTypes.HEART, 8, 0.8)
            sound(p, SoundEvents.BEACON_POWER_SELECT, 1.4f)
            true
        },
        Ability(VesselType.LIGHT, "blinding_flash", "Blinding Flash", "Blinds and slows everyone around you.", 260) { p ->
            for (t in near(p, 8.0)) { fx(t, MobEffects.BLINDNESS, 80); fx(t, MobEffects.MOVEMENT_SLOWDOWN, 60, 0) }
            puff(p, ParticleTypes.FLASH, 1, 0.0); puff(p, ParticleTypes.END_ROD, 60, 3.0)
            sound(p, SoundEvents.FIREWORK_ROCKET_BLAST, 1.2f)
            true
        },
        Ability(VesselType.LIGHT, "sanctuary", "Sanctuary", "Resistance and regeneration for you and nearby players.", 500) { p ->
            val group = near(p, 6.0).filterIsInstance<net.minecraft.world.entity.player.Player>() + p
            for (t in group) { fx(t, MobEffects.DAMAGE_RESISTANCE, 160, 0); fx(t, MobEffects.REGENERATION, 160, 1) }
            puff(p, ParticleTypes.END_ROD, 60, 2.5); puff(p, ParticleTypes.HAPPY_VILLAGER, 20, 2.0)
            sound(p, SoundEvents.BEACON_ACTIVATE)
            true
        },
        Ability(VesselType.LIGHT, "radiant_dash", "Radiant Dash", "Dash forward, hurting enemies you pass through.", 140) { p ->
            val look = p.lookAngle
            push(p, Vec3(look.x * 1.8, 0.2, look.z * 1.8))
            p.fallDistance = 0f
            repeat(p, 6, 2) { for (t in near(p, 2.0)) magic(p, t, 2f, "radiant_dash"); puff(p, ParticleTypes.END_ROD, 12, 0.3) }
            sound(p, SoundEvents.ENDER_DRAGON_FLAP, 1.4f)
            true
        },
    )

    // ---- selection / use ---------------------------------------------------------------------------------------

    /** Same list on client and server (the wheel sends an index into it). */
    fun unlockedFor(type: VesselType?, value: (String) -> Double): List<Ability> =
        if (type == null) emptyList() else all.filter { it.vessel == type && value(it.key) > 0.0 }

    fun unlocked(p: ServerPlayer): List<Ability> = unlockedFor(VesselManager.typeOf(p)) { SkillEffects.value(p, it) }

    fun cooldownLeft(p: ServerPlayer): Int {
        val a = current(p) ?: return 0
        return ((cooldownEnd[p.uuid]?.get(a.id) ?: 0L) - p.level().gameTime).toInt().coerceAtLeast(0)
    }

    fun cooldownTotal(p: ServerPlayer): Int {
        val a = current(p) ?: return 0
        return cooldownLen[p.uuid]?.get(a.id) ?: 0
    }

    /** Picked on the client wheel: index into the unlocked list. */
    fun select(p: ServerPlayer, index: Int) {
        val a = unlocked(p).getOrNull(index) ?: return
        selected[p.uuid] = a.id
        VesselManager.sync(p)
    }

    private fun current(p: ServerPlayer): Ability? {
        val list = unlocked(p)
        return list.firstOrNull { it.id == selected[p.uuid] } ?: list.firstOrNull()
    }

    private fun say(p: ServerPlayer, text: String) = p.displayClientMessage(Component.literal(text), true)

    fun cycle(p: ServerPlayer) {
        val list = unlocked(p)
        if (list.isEmpty()) { say(p, "No secondary ability unlocked. Unlock one in the skill tree."); return }
        val i = list.indexOfFirst { it.id == selected[p.uuid] }
        val next = list[(i + 1) % list.size]
        selected[p.uuid] = next.id
        VesselManager.sync(p)
        say(p, "Secondary: ${next.name} (${next.desc})")
    }

    fun use(p: ServerPlayer) {
        val a = current(p)
        if (a == null) { say(p, "No secondary ability unlocked. Unlock one in the skill tree."); return }
        val map = cooldownEnd.getOrPut(p.uuid) { HashMap() }
        val now = p.level().gameTime
        val left = (map[a.id] ?: 0L) - now
        if (left > 0) { say(p, "${a.name}: %.1fs".format(left / 20.0)); return }
        lastAim = null
        val from = p.position()
        if (!a.run(p)) return
        ModNetwork.toNear(p.serverLevel(), from, FxPayload(FxKind.SECONDARY, p.id, from, lastAim ?: from.add(p.lookAngle.scale(6.0)), 0f, all.indexOf(a)))
        val less = (SkillEffects.value(p, "any.cooldown") / 100.0).coerceIn(0.0, 0.9)
        val len = (a.cooldown * (1.0 - less)).toInt().coerceAtLeast(1)
        map[a.id] = now + len
        cooldownLen.getOrPut(p.uuid) { HashMap() }[a.id] = len
        VesselManager.sync(p)
    }

    fun forget(p: ServerPlayer) {
        selected.remove(p.uuid)
        cooldownEnd.remove(p.uuid)
        cooldownLen.remove(p.uuid)
    }
}
