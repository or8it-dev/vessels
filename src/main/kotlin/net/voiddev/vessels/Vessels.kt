package net.voiddev.vessels

import com.mojang.logging.LogUtils
import net.fabricmc.api.ModInitializer
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.registry.ModAttachments
import net.voiddev.vessels.registry.ModBlocks
import net.voiddev.vessels.registry.ModItems
import net.voiddev.vessels.registry.ModParticles
import org.slf4j.Logger

/**
 * Vessels: every player is the Vessel of a deity. Ported from the Paper plugin to a Fabric 1.21.1 mod.
 *
 * Layout:  core/     assignment, cooldowns, tick loop       power/   the six vessels + mace rule
 *          network/  keybind + HUD + effect packets         world/   Earth walls (saved data)
 *          client/   keybinds, HUD, particles, Veil fx      registry/ items, blocks, particles, attachments
 *          mixin/    the few hooks Fabric API has no event for (drops, effects, pearls, potions, wings)
 */
object Vessels : ModInitializer {
    const val ID = "vessels"
    val LOGGER: Logger = LogUtils.getLogger()

    override fun onInitialize() {
        VesselsConfig.load()

        ModAttachments.VESSEL // touching it registers the attachment
        ModItems.register()
        ModBlocks.register()
        ModParticles.register()

        ModNetwork.registerPayloads()
        Events.register()
        net.voiddev.vessels.core.Rituals.register()
    }
}
