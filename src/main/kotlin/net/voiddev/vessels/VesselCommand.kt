package net.voiddev.vessels

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.Command
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import com.mojang.brigadier.CommandDispatcher
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType

/** `/vessel` explains your deity; `/vessel set <player> <vessel>` (op) changes it. */
object VesselCommand {
    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        dispatcher.register(
            Commands.literal("vessel")
                .executes { ctx -> explain(ctx.source) }
                .then(
                    Commands.literal("skills")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.literal("reload").executes { ctx ->
                                val ok = net.voiddev.vessels.skills.SkillManager.reload(ctx.source.server)
                                if (ok) ctx.source.sendSuccess({ Component.translatable("vessels.skills.reloaded") }, true)
                                else ctx.source.sendFailure(Component.translatable("vessels.skills.reload_failed"))
                                Command.SINGLE_SUCCESS
                            }
                        )
                )
                .then(
                    Commands.literal("ritual")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.argument("weapon", StringArgumentType.word())
                                .suggests { _, builder -> SharedSuggestionProvider.suggest(VesselType.entries.map { it.key }, builder) }
                                .executes { ctx -> ritualInfo(ctx.source, StringArgumentType.getString(ctx, "weapon")) }
                                .then(
                                    Commands.literal("set").then(
                                        Commands.literal("time").then(
                                            Commands.argument("minutes", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0, 100000.0))
                                                .executes { ctx -> ritualSetTime(ctx.source, StringArgumentType.getString(ctx, "weapon"), com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "minutes")) }
                                        )
                                    )
                                )
                                .then(Commands.literal("end").executes { ctx -> ritualEnd(ctx.source, StringArgumentType.getString(ctx, "weapon")) })
                        )
                )
                .then(
                    Commands.literal("set")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.argument("player", EntityArgument.player())
                                .then(
                                    Commands.argument("vessel", StringArgumentType.word())
                                        .suggests { _, builder ->
                                            SharedSuggestionProvider.suggest(VesselType.entries.map { it.key }, builder)
                                        }
                                        .executes { ctx ->
                                            val target = EntityArgument.getPlayer(ctx, "player")
                                            val input = StringArgumentType.getString(ctx, "vessel")
                                            val type = VesselType.byKey(input)
                                            if (type == null) {
                                                ctx.source.sendFailure(Component.translatable("vessels.unknown", input))
                                            } else {
                                                VesselManager.assign(target, type)
                                                ctx.source.sendSuccess(
                                                    { Component.translatable("vessels.set", target.name, Component.translatable(type.translationKey)) },
                                                    true
                                                )
                                            }
                                            Command.SINGLE_SUCCESS
                                        }
                                )
                        )
                )
        )
    }

    private fun ritualType(source: CommandSourceStack, name: String): VesselType? {
        val t = VesselType.byKey(name)
        if (t == null) source.sendFailure(Component.translatable("vessels.unknown", name))
        return t
    }

    private fun ritualInfo(source: CommandSourceStack, name: String): Int {
        val t = ritualType(source, name) ?: return 0
        source.sendSuccess({ net.voiddev.vessels.core.Rituals.describe(t) }, false)
        return Command.SINGLE_SUCCESS
    }

    private fun ritualSetTime(source: CommandSourceStack, name: String, minutes: Double): Int {
        val t = ritualType(source, name) ?: return 0
        if (!net.voiddev.vessels.core.Rituals.setTime(source.server, t, minutes)) {
            source.sendFailure(Component.translatable("vessels.ritual.none_running"))
            return 0
        }
        source.sendSuccess({ Component.translatable("vessels.ritual.time_set", minutes) }, true)
        return Command.SINGLE_SUCCESS
    }

    private fun ritualEnd(source: CommandSourceStack, name: String): Int {
        val t = ritualType(source, name) ?: return 0
        if (net.voiddev.vessels.core.Rituals.end(source.server, t) == null) {
            source.sendFailure(Component.translatable("vessels.ritual.none_running"))
            return 0
        }
        return Command.SINGLE_SUCCESS
    }

    private fun explain(source: CommandSourceStack): Int {
        val player = source.player
        if (player == null) {
            source.sendFailure(Component.literal("Only players can use this command."))
            return 0
        }
        val type = VesselManager.typeOf(player)
        val vessel = VesselManager.vesselOf(player)
        if (type == null || vessel == null) {
            source.sendFailure(Component.translatable("vessels.not_ready"))
            return 0
        }
        val text: MutableComponent = Component.translatable("vessels.explain.title", Component.translatable(type.translationKey))
            .withStyle { it.withColor(type.rgb).withBold(true) }
        text.append("\n\n").append(Component.translatable("vessels.explain.pros").withStyle(ChatFormatting.DARK_GREEN, ChatFormatting.BOLD))
        for (pro in vessel.pros) text.append("\n • $pro")
        text.append("\n\n").append(Component.translatable("vessels.explain.cons").withStyle(ChatFormatting.RED, ChatFormatting.BOLD))
        for (con in vessel.cons) text.append("\n • $con")
        player.sendSystemMessage(text)
        return Command.SINGLE_SUCCESS
    }
}
