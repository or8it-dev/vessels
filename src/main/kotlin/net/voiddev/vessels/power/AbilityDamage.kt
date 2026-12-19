package net.voiddev.vessels.power

import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageType
import net.minecraft.world.entity.LivingEntity

/** Damage from the vessels' powers. Each id has its own damage type (data/vessels/damage_type) and death message (lang: death.attack.vessels.<id>). */
object AbilityDamage {
    fun source(level: ServerLevel, id: String, attacker: LivingEntity?): DamageSource {
        val key = ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath("vessels", id))
        val registry = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
        val holder = registry.getHolder(key).orElseGet { registry.getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath("vessels", "ability"))) }
        return DamageSource(holder, attacker, attacker)
    }
}
