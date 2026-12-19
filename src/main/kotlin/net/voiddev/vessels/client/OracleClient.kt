package net.voiddev.vessels.client

import com.mojang.blaze3d.platform.NativeImage
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.resources.ResourceLocation
import net.voiddev.vessels.core.Oracle
import net.voiddev.vessels.network.OracleSkinPayload
import net.voiddev.vessels.network.OracleSyncPayload
import java.io.ByteArrayInputStream
import java.util.UUID

/** Client side of Oracle mode: remembers who is in it and shows the skin file the server sent. */
object OracleClient {
    private val LOCATION: ResourceLocation = ResourceLocation.fromNamespaceAndPath("vessels", "oracle_skin")
    private var png = ByteArray(0)
    private var slim = false
    private var skin: PlayerSkin? = null

    fun register() {
        // Other system lines (deaths, advancements, /msg ...) that name an Oracle show the Oracle name instead.
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.MODIFY_GAME.register { message, _ ->
            val translationKey = (message.contents as? TranslatableContents)?.key
            if (translationKey == "multiplayer.player.joined" || translationKey == "multiplayer.player.left" || Oracle.active.isEmpty()) message
            else {
                val conn = Minecraft.getInstance().connection
                val names = Oracle.active.mapNotNull { conn?.getPlayerInfo(it)?.profile?.name }
                Oracle.scrub(message, names)
            }
        }
        ClientPlayNetworking.registerGlobalReceiver(OracleSyncPayload.TYPE) { p, _ ->
            Minecraft.getInstance().execute {
                Oracle.nameText = p.name
                slim = p.slim
                Oracle.active.clear()
                Oracle.active.addAll(p.active)
                rebuild()
            }
        }
        ClientPlayNetworking.registerGlobalReceiver(OracleSkinPayload.TYPE) { p, _ ->
            Minecraft.getInstance().execute { png = p.png; rebuild() }
        }
    }

    private fun rebuild() {
        skin = null
        if (png.isEmpty()) return
        try {
            val image = NativeImage.read(ByteArrayInputStream(png))
            Minecraft.getInstance().textureManager.register(LOCATION, DynamicTexture(image))
            skin = PlayerSkin(LOCATION, null, null, null, if (slim) PlayerSkin.Model.SLIM else PlayerSkin.Model.WIDE, true)
        } catch (e: Exception) {
            net.voiddev.vessels.Vessels.LOGGER.warn("Bad Oracle skin png: {}", e.message)
        }
    }

    /** Called from PlayerInfoMixin: the skin to use for [id], or null for their normal one. */
    @JvmStatic
    fun skinFor(id: UUID): PlayerSkin? = if (Oracle.isActive(id)) skin else null
}
