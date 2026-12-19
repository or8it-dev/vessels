package net.voiddev.vessels.skills

import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageTypes
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectCategory
import net.minecraft.world.entity.ExperienceOrb
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.level.Level
import net.minecraft.tags.EntityTypeTags
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.voiddev.vessels.core.Balance
import net.voiddev.vessels.core.Mods
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType

/**
 * What unlocked skills actually do. A skill in the editor carries an effect key and a number; the powers ask
 * `SkillEffects.value(player, "flame.breath_range")` and add whatever the player's unlocked skills give.
 * Only skills of the player's CURRENT vessel tree count. Toggle effects are "on" when their total is above 0.
 */
object SkillEffects {
    class Def(
        val key: String,
        /** The vessel whose tree this effect is offered in (null = any tree). */
        val vessel: VesselType?,
        val label: String,
        val unit: String,
        val default: Double,
        val toggle: Boolean = false,
    )

    private fun any(key: String, label: String, unit: String, def: Double, toggle: Boolean = false) = Def(key, null, label, unit, def, toggle)
    private fun v(vessel: VesselType, key: String, label: String, unit: String, def: Double, toggle: Boolean = false) =
        Def(key, vessel, label, unit, def, toggle)

    val defs: List<Def> = listOf(
        // ---- any vessel ----
        any("any.max_health", "Max health", "+HP (2 = one heart)", 2.0),
        any("any.move_speed", "Movement speed", "+%", 10.0),
        any("any.attack_damage", "Attack damage", "+%", 10.0),
        any("any.armor", "Armor", "+armor points", 2.0),
        any("any.jump", "Jump height", "+%", 15.0),
        any("any.safe_fall", "Safe fall distance", "+blocks", 3.0),
        any("any.knockback_resist", "Knockback resistance", "+% (100 = immune)", 20.0),
        any("any.reach", "Reach", "+blocks", 1.0),
        any("any.mining_speed", "Mining speed", "+%", 20.0),
        any("any.luck", "Luck", "+points", 1.0),
        any("any.regen", "Regeneration", "HP per second", 0.5),
        any("any.hunger_floor", "Hunger floor", "food never drops below (20 = full)", 8.0),
        any("any.cooldown", "Ability cooldown", "% shorter", 10.0),
        any("any.mace_cooldown", "Mace cooldown", "% shorter", 20.0),
        any("any.fire_resist", "Fire resistance", "on", 1.0, true),
        any("any.night_vision", "Night vision", "on", 1.0, true),
        any("any.water_breathing", "Water breathing", "on", 1.0, true),
        // ---- Oceans ----
        v(VesselType.OCEANS, "oceans.dash_speed", "Dash speed", "+blocks/tick", 0.5),
        v(VesselType.OCEANS, "oceans.conduit_time", "Conduit Power time", "+seconds", 30.0),
        v(VesselType.OCEANS, "oceans.dolphin", "Dolphin's Grace in water", "on", 1.0, true),
        // ---- Flame ----
        v(VesselType.FLAME, "flame.breath_damage", "Fire Breath damage", "+HP", 1.0),
        v(VesselType.FLAME, "flame.breath_range", "Fire Breath range", "+blocks", 2.0),
        v(VesselType.FLAME, "flame.breath_angle", "Fire Breath cone", "+degrees", 5.0),
        v(VesselType.FLAME, "flame.fireball_damage", "Fireball damage", "+HP", 4.0),
        v(VesselType.FLAME, "flame.fireball_power", "Fireball explosion power", "+power", 1.0),
        v(VesselType.FLAME, "flame.water_tolerance", "Water tolerance", "+seconds", 10.0),
        v(VesselType.FLAME, "flame.fire_aura", "Fire aura (ignites nearby enemies)", "radius in blocks", 3.0),
        // ---- Earth ----
        v(VesselType.EARTH, "earth.max_walls", "Max walls at once", "+walls", 1.0),
        v(VesselType.EARTH, "earth.wall_seconds", "Wall duration", "+seconds", 15.0),
        v(VesselType.EARTH, "earth.ore_bonus", "Ore bonus (extra ingot)", "% chance", 25.0),
        // ---- Space ----
        v(VesselType.SPACE, "space.hover_time", "Ledge hover time", "+ticks (max 70 total)", 10.0),
        // ---- Blood ----
        v(VesselType.BLOOD, "blood.max_charge", "Max Brimstone charge", "+HP", 4.0),
        v(VesselType.BLOOD, "blood.lifesteal", "Lifesteal", "+%", 10.0),
        v(VesselType.BLOOD, "blood.brimstone_range", "Brimstone range", "+blocks", 20.0),
        v(VesselType.BLOOD, "blood.speed_bonus", "Speed at full blood meter", "+%", 20.0),
        v(VesselType.BLOOD, "blood.charge_speed", "Brimstone charge speed", "% faster", 25.0),
        v(VesselType.BLOOD, "blood.hunt_drain", "Blood Hunt drain", "% slower", 25.0),
        // ---- Light ----
        v(VesselType.LIGHT, "light.beam_damage", "Divine Light damage", "+HP", 2.0),
        v(VesselType.LIGHT, "light.beam_radius", "Divine Light radius", "+blocks", 1.5),
        v(VesselType.LIGHT, "light.sun_hearts", "Sun hearts", "+HP in sunlight", 2.0),
        v(VesselType.LIGHT, "light.dark_immunity", "No hunger in the dark", "on", 1.0, true),
        v(VesselType.LIGHT, "light.smite_aura", "Smite aura (burns undead nearby)", "radius in blocks", 4.0),
        v(VesselType.LIGHT, "light.wings_stack", "Wings + chest slot (wear a chestplate or elytra too)", "on", 1.0, true),
        v(VesselType.LIGHT, "light.mace_glide", "Mace smash works while gliding", "on", 1.0, true),
        // ---- more: any vessel ----
        any("any.attack_speed", "Attack speed", "+%", 15.0),
        any("any.sweeping", "Sweeping edge damage", "+% of sword damage", 25.0),
        any("any.step_height", "Step height (walk up blocks)", "+blocks", 0.5),
        any("any.sneak_speed", "Sneaking speed", "+% of walking speed", 30.0),
        any("any.low_gravity", "Low gravity", "% less gravity", 20.0),
        any("any.oxygen", "Underwater breath", "+oxygen bonus", 2.0),
        any("any.haste", "Haste", "level (1-5)", 1.0),
        any("any.strength", "Strength", "level (1-5)", 1.0),
        any("any.resistance", "Resistance", "level (1-5)", 1.0),
        any("any.absorption", "Absorption shield (regrows)", "max HP", 4.0),
        any("any.damage_resist", "Damage recovery", "% of damage taken healed back", 15.0),
        any("any.thorns", "Thorns", "% of damage reflected", 25.0),
        any("any.lifesteal", "Lifesteal (any weapon)", "% of damage dealt", 10.0),
        any("any.ignite_on_hit", "Hits ignite enemies", "seconds", 3.0),
        any("any.kill_heal", "Heal on kill", "HP", 2.0),
        any("any.fall_immune", "No fall damage", "on", 1.0, true),
        any("any.drown_immune", "No drowning damage", "on", 1.0, true),
        any("any.explosion_immune", "No explosion damage", "on", 1.0, true),
        any("any.cleanse", "Cleanse (removes harmful effects)", "on", 1.0, true),
        any("any.magnet", "Item and XP magnet", "radius in blocks", 5.0),
        // ---- more: Oceans ----
        v(VesselType.OCEANS, "oceans.swim", "Swim speed", "+% efficiency", 50.0),
        v(VesselType.OCEANS, "oceans.water_regen", "Regeneration in water", "HP per second", 1.0),
        v(VesselType.OCEANS, "oceans.dash_damage", "Dash damages enemies in front", "HP", 6.0),
        // ---- more: Flame ----
        v(VesselType.FLAME, "flame.ignite_on_hit", "Hits ignite enemies", "seconds", 4.0),
        // ---- more: Earth ----
        v(VesselType.EARTH, "earth.double_drops", "Double drops (any block you mine)", "% chance", 15.0),
        // ---- more: Space ----
        v(VesselType.SPACE, "space.levitate_hit", "Hits levitate enemies", "seconds", 2.0),
        v(VesselType.SPACE, "space.slow_fall", "Always slow falling", "on", 1.0, true),
        // ---- more: Blood ----
        v(VesselType.BLOOD, "blood.brimstone_damage", "Brimstone damage", "+%", 25.0),
        v(VesselType.BLOOD, "blood.meter_gain", "Blood meter gain", "+%", 30.0),
        v(VesselType.BLOOD, "blood.brimstone_slow", "Brimstone slows targets", "seconds", 3.0),
        // ---- more: Light ----
        v(VesselType.LIGHT, "light.sun_regen", "Regeneration in sunlight", "HP per second", 1.0),
        v(VesselType.LIGHT, "light.sun_speed", "Speed in sunlight", "+%", 20.0),
        v(VesselType.LIGHT, "light.heal_aura", "Healing aura (you and nearby players)", "HP per second", 1.0),
    ) + listOf(
        v(VesselType.LIGHT, "craft.light", "Unlock crafting: Radiant Blade", "on", 1.0, true),
        v(VesselType.BLOOD, "craft.blood", "Unlock crafting: Crimson Axe", "on", 1.0, true),
        v(VesselType.EARTH, "craft.earth", "Unlock crafting: Earthbreaker", "on", 1.0, true),
        v(VesselType.OCEANS, "craft.oceans", "Unlock crafting: Tidecaller Crossbow", "on", 1.0, true),
        v(VesselType.SPACE, "craft.space", "Unlock crafting: Void Orb", "on", 1.0, true),
        v(VesselType.FLAME, "craft.flame", "Unlock crafting: Emberlance", "on", 1.0, true),
    ) + net.voiddev.vessels.power.SecondaryAbilities.all.map {
        v(it.vessel, it.key, "Unlock secondary: ${it.name}", "on", 1.0, true)
    } + VesselType.entries.map {
        v(it, "craft.${it.key}", "Unlock crafting: deity weapon", "on", 1.0, true)
    }

    val byKey: Map<String, Def> = defs.associateBy { it.key }

    fun defsFor(v: VesselType): List<Def> = defs.filter { it.vessel == null || it.vessel == v }

    /** Set by the client entry point: reads the local player's effects from the synced skill data. */
    @JvmField
    @Volatile
    var clientSource: ((String) -> Double)? = null

    fun value(player: Player, key: String): Double {
        if (player.level().isClientSide) return clientSource?.invoke(key) ?: 0.0
        val type = VesselManager.typeOf(player) ?: return 0.0
        val tree = SkillTrees.trees[type.id] ?: return 0.0
        val unlocked = SkillManager.unlockedOf(player)
        if (unlocked.isEmpty()) return 0.0
        var sum = 0.0
        for (n in tree) if (n.id in unlocked) for ((k, v) in SkillTrees.effectsOf(n)) if (k == key) sum += v
        return sum
    }

    fun valueOf(entity: Entity?, key: String): Double = if (entity is Player) value(entity, key) else 0.0

    fun has(player: Player, key: String): Boolean = value(player, key) > 0.0

    /** Ledge hover length in ticks (the client drives it; the server validates with the same number). */
    fun hoverTicks(player: Player): Int =
        (Balance.HOVER_TICKS + value(player, "space.hover_time").toInt()).coerceIn(Balance.HOVER_TICKS, 70)

    /** Attribute-based effects. Called after the vessel applies itself, and again whenever skills change. */
    fun apply(player: ServerPlayer) {
        fun e(k: String) = value(player, k)
        Mods.set(player, Attributes.MAX_HEALTH, "skill_health", e("any.max_health"), Operation.ADD_VALUE)
        Mods.set(player, Attributes.MOVEMENT_SPEED, "skill_speed", e("any.move_speed") / 100.0, Operation.ADD_MULTIPLIED_BASE)
        Mods.set(player, Attributes.ATTACK_DAMAGE, "skill_damage", e("any.attack_damage") / 100.0, Operation.ADD_MULTIPLIED_BASE)
        Mods.set(player, Attributes.ARMOR, "skill_armor", e("any.armor"), Operation.ADD_VALUE)
        Mods.set(player, Attributes.JUMP_STRENGTH, "skill_jump", e("any.jump") / 100.0, Operation.ADD_MULTIPLIED_BASE)
        Mods.set(player, Attributes.SAFE_FALL_DISTANCE, "skill_fall", e("any.safe_fall"), Operation.ADD_VALUE)
        Mods.set(player, Attributes.KNOCKBACK_RESISTANCE, "skill_kb", e("any.knockback_resist") / 100.0, Operation.ADD_VALUE)
        Mods.set(player, Attributes.ENTITY_INTERACTION_RANGE, "skill_reach_e", e("any.reach"), Operation.ADD_VALUE)
        Mods.set(player, Attributes.BLOCK_INTERACTION_RANGE, "skill_reach_b", e("any.reach"), Operation.ADD_VALUE)
        Mods.set(player, Attributes.BLOCK_BREAK_SPEED, "skill_mining", e("any.mining_speed") / 100.0, Operation.ADD_MULTIPLIED_BASE)
        Mods.set(player, Attributes.LUCK, "skill_luck", e("any.luck"), Operation.ADD_VALUE)
        Mods.set(player, Attributes.ATTACK_SPEED, "skill_atkspeed", e("any.attack_speed") / 100.0, Operation.ADD_MULTIPLIED_BASE)
        Mods.set(player, Attributes.SWEEPING_DAMAGE_RATIO, "skill_sweep", e("any.sweeping") / 100.0, Operation.ADD_VALUE)
        Mods.set(player, Attributes.STEP_HEIGHT, "skill_step", e("any.step_height"), Operation.ADD_VALUE)
        Mods.set(player, Attributes.SNEAKING_SPEED, "skill_sneak", e("any.sneak_speed") / 100.0, Operation.ADD_VALUE)
        Mods.set(player, Attributes.GRAVITY, "skill_gravity", -(e("any.low_gravity") / 100.0).coerceIn(0.0, 0.9), Operation.ADD_MULTIPLIED_BASE)
        Mods.set(player, Attributes.OXYGEN_BONUS, "skill_oxygen", e("any.oxygen"), Operation.ADD_VALUE)
        Mods.set(player, Attributes.WATER_MOVEMENT_EFFICIENCY, "skill_swim", e("oceans.swim") / 100.0, Operation.ADD_VALUE)
        Mods.set(player, Attributes.MOVEMENT_SPEED, "skill_sunspeed", if (sunlit(player)) e("light.sun_speed") / 100.0 else 0.0, Operation.ADD_MULTIPLIED_BASE)
        if (player.health > player.maxHealth) player.health = player.maxHealth
    }

    fun sunlit(player: ServerPlayer): Boolean {
        val level = player.serverLevel()
        if (level.dimension() != Level.OVERWORLD || !level.isDay || level.isRaining) return false
        return level.canSeeSky(player.blockPosition().above())
    }

    private var reflecting = false

    /** ALLOW_DAMAGE: return false to cancel the hit entirely. */
    fun allowDamage(entity: LivingEntity, source: DamageSource): Boolean {
        if (entity !is ServerPlayer) return true
        if (source.`is`(DamageTypes.FALL) && has(entity, "any.fall_immune")) return false
        if (source.`is`(DamageTypes.DROWN) && has(entity, "any.drown_immune")) return false
        if (source.`is`(DamageTypeTags.IS_EXPLOSION) && has(entity, "any.explosion_immune")) return false
        return true
    }

    /** AFTER_DAMAGE: [victim] just took [taken] damage from [source]. */
    fun afterDamage(victim: LivingEntity, source: DamageSource, taken: Float) {
        if (taken <= 0f || reflecting) return
        if (victim is ServerPlayer && victim.isAlive) {
            val rec = value(victim, "any.damage_resist").coerceIn(0.0, 90.0)
            if (rec > 0.0) victim.heal((taken * rec / 100.0).toFloat())
            val thorns = value(victim, "any.thorns")
            val hitter = source.entity as? LivingEntity
            if (thorns > 0.0 && hitter != null && hitter !== victim) {
                reflecting = true
                try { hitter.hurt(victim.damageSources().thorns(victim), (taken * thorns / 100.0).toFloat()) } finally { reflecting = false }
            }
        }
        val attacker = source.entity as? ServerPlayer ?: return
        if (attacker === victim) return
        val steal = value(attacker, "any.lifesteal")
        if (steal > 0.0) attacker.heal((taken * steal / 100.0).toFloat())
        val ignite = value(attacker, "any.ignite_on_hit") + value(attacker, "flame.ignite_on_hit")
        if (ignite > 0.0) victim.remainingFireTicks = maxOf(victim.remainingFireTicks, (ignite * 20).toInt())
        val lev = value(attacker, "space.levitate_hit")
        if (lev > 0.0) victim.addEffect(MobEffectInstance(MobEffects.LEVITATION, (lev * 20).toInt().coerceAtLeast(1), 0))
    }

    /** AFTER_DEATH: [entity] died to [source]. */
    fun afterDeath(entity: LivingEntity, source: DamageSource) {
        val killer = source.entity as? ServerPlayer ?: return
        if (killer === entity) return
        val heal = value(killer, "any.kill_heal")
        if (heal > 0.0) killer.heal(heal.toFloat())
    }

    private fun level(player: ServerPlayer, key: String, effect: net.minecraft.core.Holder<MobEffect>) {
        val l = value(player, key).toInt()
        if (l > 0) player.addEffect(MobEffectInstance(effect, 60, (l - 1).coerceAtMost(4), true, false, false))
    }

    /** Once per second: refresh attributes, then the effects that act over time. */
    fun tickSecond(player: ServerPlayer) {
        apply(player)
        val regen = value(player, "any.regen")
        if (regen > 0.0 && player.health < player.maxHealth) player.heal(regen.toFloat())
        val floor = value(player, "any.hunger_floor").toInt()
        if (floor > 0 && player.foodData.foodLevel < floor) player.foodData.foodLevel = floor.coerceAtMost(20)

        if (has(player, "any.fire_resist")) player.addEffect(MobEffectInstance(MobEffects.FIRE_RESISTANCE, 60, 0, true, false, false))
        if (has(player, "any.night_vision")) player.addEffect(MobEffectInstance(MobEffects.NIGHT_VISION, 320, 0, true, false, false))
        if (has(player, "any.water_breathing")) player.addEffect(MobEffectInstance(MobEffects.WATER_BREATHING, 60, 0, true, false, false))
        if (player.isInWater && has(player, "oceans.dolphin")) player.addEffect(MobEffectInstance(MobEffects.DOLPHINS_GRACE, 60, 0, true, false, false))

        level(player, "any.haste", MobEffects.DIG_SPEED)
        level(player, "any.strength", MobEffects.DAMAGE_BOOST)
        level(player, "any.resistance", MobEffects.DAMAGE_RESISTANCE)
        if (has(player, "space.slow_fall")) player.addEffect(MobEffectInstance(MobEffects.SLOW_FALLING, 60, 0, true, false, false))
        val shield = value(player, "any.absorption")
        if (shield > 0.0 && player.absorptionAmount < shield) player.absorptionAmount = minOf(shield.toFloat(), player.absorptionAmount + 1f)
        if (has(player, "any.cleanse")) {
            for (inst in player.activeEffects.toList()) if (inst.effect.value().category == MobEffectCategory.HARMFUL) player.removeEffect(inst.effect)
        }
        val water = value(player, "oceans.water_regen")
        if (water > 0.0 && player.isInWater && player.health < player.maxHealth) player.heal(water.toFloat())
        val sun = value(player, "light.sun_regen")
        if (sun > 0.0 && sunlit(player) && player.health < player.maxHealth) player.heal(sun.toFloat())
        val healAura = value(player, "light.heal_aura")
        if (healAura > 0.0) {
            for (p in player.serverLevel().players()) {
                if (p.isSpectator || !p.isAlive || p.distanceTo(player) > 6.0 || p.health >= p.maxHealth) continue
                p.heal(healAura.toFloat())
            }
        }
        val magnet = value(player, "any.magnet").coerceAtMost(16.0)
        if (magnet > 0.0) {
            val box = player.boundingBox.inflate(magnet)
            for (it in player.serverLevel().getEntitiesOfClass(ItemEntity::class.java, box)) if (!it.hasPickUpDelay()) it.setPos(player.x, player.y, player.z)
            for (it in player.serverLevel().getEntitiesOfClass(ExperienceOrb::class.java, box)) it.setPos(player.x, player.y, player.z)
        }

        val fire = value(player, "flame.fire_aura")
        if (fire > 0.0) aura(player, fire) { it.remainingFireTicks = maxOf(it.remainingFireTicks, 60) }
        val smite = value(player, "light.smite_aura")
        if (smite > 0.0) aura(player, smite) { if (it.type.`is`(EntityTypeTags.UNDEAD)) it.remainingFireTicks = maxOf(it.remainingFireTicks, 80) }
    }

    private fun aura(player: ServerPlayer, radius: Double, action: (LivingEntity) -> Unit) {
        val r = radius.coerceAtMost(16.0)
        for (e in player.serverLevel().getEntitiesOfClass(LivingEntity::class.java, player.boundingBox.inflate(r))) {
            if (e === player || e is ArmorStand || !e.isAlive) continue
            if (e is Player && (e.isCreative || e.isSpectator)) continue
            if (e.distanceTo(player) > r) continue
            action(e)
        }
    }
}
