package net.voiddev.vessels.client

import net.minecraft.client.Minecraft
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.power.LightVessel

/** Client-side check for Light's innate wings (the "wings + chest slot" skill), used by the elytra layer mixin. */
object WingsClient {
    @JvmStatic
    fun virtual(entity: LivingEntity): Boolean {
        if (entity !is Player) return false
        val mc = Minecraft.getInstance()
        val local = entity === mc.player
        val light = if (local) ClientState.vessel == VesselType.LIGHT else ClientState.tags[entity.id] == VesselType.LIGHT.id
        if (!light) return false
        // Real wings in the chest slot are drawn by the normal path.
        if (LightVessel.isWings(entity.getItemBySlot(EquipmentSlot.CHEST))) return false
        // For other players we can't see their skills, but a Light player without the skill always wears the wings item.
        return if (local) SkillClient.value("light.wings_stack") > 0.0 else true
    }
}
