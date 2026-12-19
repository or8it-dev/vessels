package net.voiddev.vessels.oracle

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.mojang.authlib.GameProfile
import com.mojang.brigadier.Command
import com.mojang.brigadier.CommandDispatcher
import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.EntityType
import net.voiddev.vessels.core.Oracle
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.network.OracleSkinPayload
import net.voiddev.vessels.network.OracleSyncPayload
import java.nio.file.Files
import java.util.UUID

/**
 * "The Oracle": a mode only the people listed in config/vessels_oracle.json can switch on, with /oracle.
 * While it is on they show up as the Oracle (name and skin) and are an operator; switching it off, logging out,
 * or a server stop/start takes the operator status away again.
 *
 * Who is allowed is decided by account UUID, so it is only as safe as your server's login check:
 * run the server in online mode, or behind a proxy that is set up with a forwarding secret.
 */
object OracleServer {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val authorized = HashSet<UUID>()
    private val authorizedNames = HashSet<String>()   // lower-case account names, for entries that are not UUIDs
    private var skinFile = "vessels_oracle_skin.png"
    private var skinBytes = ByteArray(0)
    private var slim = false

    private fun file() = FabricLoader.getInstance().configDir.resolve("vessels_oracle.json")

    fun load(server: MinecraftServer) {
        authorized.clear()
        authorizedNames.clear()
        val path = file()
        if (!Files.exists(path)) save()
        try {
            val o = gson.fromJson(Files.readString(path), JsonObject::class.java)
            o.getAsJsonArray("authorized")?.forEach {
                val text = it.asString.trim()
                // A UUID (safest) or a plain account name such as "void_dev3d".
                runCatching { authorized.add(UUID.fromString(text)) }.onFailure { authorizedNames.add(text.lowercase()) }
            }
            o.get("name")?.asString?.let { Oracle.nameText = it }
            o.get("skin")?.asString?.let { skinFile = it }
            o.get("slim")?.asBoolean?.let { slim = it }
        } catch (e: Exception) {
            net.voiddev.vessels.Vessels.LOGGER.warn("Could not read {}: {}", path, e.message)
        }
        val skin = FabricLoader.getInstance().configDir.resolve(skinFile)
        skinBytes = if (Files.exists(skin)) Files.readAllBytes(skin).takeIf { it.size <= 400_000 } ?: ByteArray(0) else ByteArray(0)
        if (skinBytes.isEmpty()) net.voiddev.vessels.Vessels.LOGGER.info("Oracle skin not found: put a 64x64 png at config/{}", skinFile)

        // Nobody should be an operator through this mode when the server starts (covers a crash while in the mode).
        Oracle.active.clear()
        for (opName in server.playerList.opNames.toList()) {
            val profile = server.profileCache?.get(opName)?.orElse(null) ?: continue
            if (profile.id in authorized || profile.name.lowercase() in authorizedNames) server.playerList.deop(profile)
        }
    }

    private fun save() {
        val o = JsonObject()
        o.add("authorized", com.google.gson.JsonArray().also { a -> authorizedNames.forEach { a.add(it) }; authorized.forEach { a.add(it.toString()) } })
        o.addProperty("name", Oracle.nameText)
        o.addProperty("skin", skinFile)
        o.addProperty("slim", slim)
        Files.writeString(file(), gson.toJson(o))
    }

    fun isAuthorized(p: ServerPlayer) = p.uuid in authorized || p.gameProfile.name.lowercase() in authorizedNames

    // ---- state sync --------------------------------------------------------------------------------------------

    fun syncTo(p: ServerPlayer) {
        ModNetwork.toPlayer(p, OracleSyncPayload(Oracle.nameText, slim, Oracle.active.toList()))
        ModNetwork.toPlayer(p, OracleSkinPayload(skinBytes))
    }

    private fun syncAll(server: MinecraftServer) {
        for (p in PlayerLookup.all(server)) syncTo(p)
    }

    // ---- switching ---------------------------------------------------------------------------------------------

    fun toggle(player: ServerPlayer) {
        if (Oracle.isActive(player.uuid)) exit(player, announce = true) else enter(player)
    }

    private fun refreshName(player: ServerPlayer) {
        val server = player.server
        server.playerList.broadcastAll(ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, player))
        syncAll(server)
    }

    private fun realName(player: ServerPlayer): Component = Component.literal(player.gameProfile.name)

    private fun announceLeft(server: MinecraftServer, name: Component) =
        server.playerList.broadcastSystemMessage(Component.translatable("multiplayer.player.left", name).withStyle(ChatFormatting.YELLOW), false)

    private fun announceJoined(server: MinecraftServer, name: Component) =
        server.playerList.broadcastSystemMessage(Component.translatable("multiplayer.player.joined", name).withStyle(ChatFormatting.YELLOW), false)

    private fun enter(player: ServerPlayer) {
        val server = player.server
        announceLeft(server, realName(player))   // "<you> left the game" ...
        Oracle.active.add(player.uuid)
        server.playerList.op(player.gameProfile)
        refreshName(player)
        player.server.commands.sendCommands(player)
        announceJoined(server, Oracle.name())     // ... "The Oracle joined the game"
        player.displayClientMessage(Component.literal("You are the Oracle."), true)
    }

    fun exit(player: ServerPlayer, announce: Boolean) {
        if (!Oracle.isActive(player.uuid)) return
        val server = player.server
        if (announce) announceLeft(server, Oracle.name())   // "The Oracle left the game" ...
        Oracle.active.remove(player.uuid)
        server.playerList.deop(player.gameProfile)
        if (announce) {
            refreshName(player)
            announceJoined(server, realName(player))        // ... "<you> joined the game"
            player.displayClientMessage(Component.literal("You are yourself again."), true)
        } else syncAll(server)
        server.commands.sendCommands(player)
    }

    /** Chat from an Oracle shows the Oracle name (sent as a system message so the sender name cannot be the real one). */
    fun registerEvents() {
        net.fabricmc.fabric.api.message.v1.ServerMessageEvents.ALLOW_CHAT_MESSAGE.register { message, sender, _ ->
            if (!Oracle.isActive(sender.uuid)) true
            else {
                sender.server.playerList.broadcastSystemMessage(Component.translatable("chat.type.text", Oracle.name(), message.decoratedContent()), false)
                false
            }
        }
    }

    fun onLogout(player: ServerPlayer) = exit(player, announce = false)

    fun onStopping(server: MinecraftServer) {
        for (p in PlayerLookup.all(server)) exit(p, announce = false)
    }

    // ---- command -----------------------------------------------------------------------------------------------

    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        dispatcher.register(
            Commands.literal("oracle")
                // Only listed accounts see or can run the bare command; operators who are not listed cannot.
                .requires { it.player?.let { p -> isAuthorized(p) } == true }
                .executes { ctx -> toggle(ctx.source.playerOrException); Command.SINGLE_SUCCESS }
        )
        // Managing the list is console-only (no player, not even an operator, can add themselves).
        dispatcher.register(
            Commands.literal("oracleadmin")
                .requires { it.entity == null && it.hasPermission(4) }
                .then(Commands.literal("add").then(Commands.argument("player", EntityArgument.player()).executes { ctx ->
                    val p = EntityArgument.getPlayer(ctx, "player"); authorized.add(p.uuid); save()
                    ctx.source.sendSuccess({ Component.literal("${p.gameProfile.name} may now use /oracle") }, true); Command.SINGLE_SUCCESS }))
                .then(Commands.literal("remove").then(Commands.argument("player", EntityArgument.player()).executes { ctx ->
                    val p = EntityArgument.getPlayer(ctx, "player"); exit(p, announce = true); authorized.remove(p.uuid); authorizedNames.remove(p.gameProfile.name.lowercase()); save()
                    ctx.source.sendSuccess({ Component.literal("${p.gameProfile.name} can no longer use /oracle") }, true); Command.SINGLE_SUCCESS }))
                .then(Commands.literal("reload").executes { ctx ->
                    load(ctx.source.server); syncAll(ctx.source.server)
                    ctx.source.sendSuccess({ Component.literal("Oracle config and skin reloaded") }, true); Command.SINGLE_SUCCESS })
        )
    }
}
