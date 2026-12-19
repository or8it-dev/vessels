package net.voiddev.vessels.client

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.AbilityPayload
import net.voiddev.vessels.registry.ModItems
import net.minecraft.network.chat.Component
import net.voiddev.vessels.power.SecondaryAbilities
import net.voiddev.vessels.skills.SkillEffects
import org.lwjgl.glfw.GLFW

/** Rebindable keys (Options > Controls > Vessels). Ability = R, Secondary = G by default. */
object Keybinds {
    private const val CATEGORY = "key.categories.vessels"

    val ABILITY: KeyMapping = KeyBindingHelper.registerKeyBinding(
        KeyMapping("key.vessels.ability", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY)
    )
    val SECONDARY: KeyMapping = KeyBindingHelper.registerKeyBinding(
        KeyMapping("key.vessels.secondary", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY)
    )

    val SKILLS: KeyMapping = KeyBindingHelper.registerKeyBinding(
        KeyMapping("key.vessels.skills", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY)
    )

    val CYCLE: KeyMapping = KeyBindingHelper.registerKeyBinding(
        KeyMapping("key.vessels.cycle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY)
    )

    /** Weapon abilities 1-3: only do anything while a deity weapon of your vessel is in your main hand. */
    val WEAPON: List<KeyMapping> = listOf(GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_C).mapIndexed { i, key ->
        KeyBindingHelper.registerKeyBinding(KeyMapping("key.vessels.weapon${i + 1}", InputConstants.Type.KEYSYM, key, CATEGORY))
    }

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { onTick() }
    }

    private fun onTick() {
        val mc = Minecraft.getInstance()
        if (mc.player == null || mc.screen != null) {
            // Drain queued clicks so they don't fire the moment a menu closes.
            while (ABILITY.consumeClick()) { }
            while (SECONDARY.consumeClick()) { }
            while (SKILLS.consumeClick()) { }
            while (CYCLE.consumeClick()) { }
            for (w in WEAPON) while (w.consumeClick()) { }
            return
        }
        while (ABILITY.consumeClick()) ClientPlayNetworking.send(AbilityPayload(0))
        while (SECONDARY.consumeClick()) ClientPlayNetworking.send(AbilityPayload(1))
        while (CYCLE.consumeClick()) {
            val list = SecondaryAbilities.unlockedFor(ClientState.vessel) { SkillEffects.value(mc.player!!, it) }
            if (list.isEmpty()) mc.player!!.displayClientMessage(Component.literal("No secondary ability unlocked. Unlock one in the skill tree."), true)
            else if (mc.screen == null) mc.setScreen(SecondaryWheelScreen(list))
        }
        for ((i, w) in WEAPON.withIndex()) while (w.consumeClick()) ClientPlayNetworking.send(AbilityPayload(30 + i))
        while (SKILLS.consumeClick()) mc.setScreen(SkillScreen())
    }

    /** Blood vessel: left click while holding a Blood Gem fires the banked Brimstone. Returns true to cancel the attack. */
    fun onAttackClick(): Boolean {
        val player = Minecraft.getInstance().player ?: return false
        if (ClientState.vessel != VesselType.BLOOD || player.isUsingItem) return false
        if (!player.mainHandItem.`is`(ModItems.BLOOD_GEM.get())) return false
        ClientPlayNetworking.send(AbilityPayload(2))
        return true
    }
}
