package net.voiddev.vessels.core

import net.minecraft.core.Holder
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.ai.attributes.Attribute
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation
import net.minecraft.world.entity.player.Player
import net.voiddev.vessels.registry.rl

/**
 * Attribute modifiers owned by this mod. They are transient (never saved to the player file), so removing the
 * mod or changing vessel can never leave stray stat changes behind, unlike the plugin's "reset every attribute".
 */
object Mods {
    private val owned = HashMap<ResourceLocation, Holder<Attribute>>()

    fun set(player: Player, attribute: Holder<Attribute>, name: String, amount: Double, op: Operation) {
        val id = rl(name)
        owned[id] = attribute
        val inst = player.getAttribute(attribute) ?: return
        val existing = inst.getModifier(id)
        if (existing != null && existing.amount == amount && existing.operation == op) return
        inst.removeModifier(id)
        if (amount != 0.0) inst.addTransientModifier(AttributeModifier(id, amount, op))
    }

    fun remove(player: Player, name: String) {
        val id = rl(name)
        owned[id]?.let { player.getAttribute(it)?.removeModifier(id) }
    }

    fun clear(player: Player) {
        for ((id, attr) in owned) player.getAttribute(attr)?.removeModifier(id)
    }
}
