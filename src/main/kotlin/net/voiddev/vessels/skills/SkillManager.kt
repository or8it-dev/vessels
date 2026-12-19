package net.voiddev.vessels.skills

import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.server.MinecraftServer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.Item
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.SkillSyncPayload
import net.voiddev.vessels.registry.ModAttachments

/** Server side of the skill trees: syncing, editing (opped players only) and unlocking (costs Vessel items). */
object SkillManager {
    fun unlockedOf(player: Player): List<String> = player.getAttachedOrElse(ModAttachments.SKILLS, emptyList())

    fun sync(player: ServerPlayer) {
        SkillTrees.ensureDefaults()
        ServerPlayNetworking.send(
            player,
            SkillSyncPayload(SkillTrees.toJson(SkillTrees.trees), unlockedOf(player), player.hasPermissions(2))
        )
    }

    fun syncAll(player: ServerPlayer) {
        for (p in PlayerLookup.all(player.serverLevel().server)) sync(p)
    }

    private fun count(player: ServerPlayer, item: Item): Int {
        val inv = player.inventory
        var have = 0
        for (i in 0 until inv.containerSize) {
            val s = inv.getItem(i)
            if (s.`is`(item)) have += s.count
        }
        return have
    }

    private fun take(player: ServerPlayer, item: Item, amount: Int) {
        var left = amount
        val inv = player.inventory
        for (i in 0 until inv.containerSize) {
            if (left <= 0) return
            val s = inv.getItem(i)
            if (!s.`is`(item)) continue
            val n = minOf(left, s.count)
            s.shrink(n)
            left -= n
        }
    }

    private fun say(player: ServerPlayer, msg: Component) = player.displayClientMessage(msg, true)

    private fun deny(player: ServerPlayer, msg: Component) {
        say(player, msg)
        player.playNotifySound(SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.8f, 1f)
    }

    /** Unlock a skill of the player's own vessel tree. Nothing happens yet beyond recording it. */
    fun unlock(player: ServerPlayer, nodeId: String) {
        val type = VesselManager.typeOf(player) ?: return
        val node = SkillTrees.tree(type).firstOrNull { it.id == nodeId }
        if (node == null) {
            deny(player, Component.translatable("vessels.skills.not_yours"))
            return
        }
        val unlocked = unlockedOf(player)
        if (nodeId in unlocked) return
        when (SkillTrees.gate(node, unlocked)) {
            SkillTrees.Gate.MISSING -> {
                deny(player, Component.translatable("vessels.skills.need_parent"))
                return
            }
            SkillTrees.Gate.BLOCKED -> {
                val by = SkillTrees.tree(type).firstOrNull { it.id in node.excludes && it.id in unlocked }
                deny(player, Component.translatable("vessels.skills.blocked", by?.name ?: "?"))
                return
            }
            SkillTrees.Gate.OPEN -> {}
        }
        val item = SkillTrees.itemOf(node)
        val free = player.abilities.instabuild || node.cost <= 0
        if (!free && count(player, item) < node.cost) {
            deny(player, Component.translatable("vessels.skills.need_items", node.cost, item.description))
            return
        }
        if (!free) take(player, item, node.cost)
        player.setAttached(ModAttachments.SKILLS, unlocked + nodeId)
        if (!free) {
            val itemId = BuiltInRegistries.ITEM.getKey(item).toString()
            val paid = player.getAttachedOrElse(ModAttachments.SKILL_PAID, emptyList())
            player.setAttached(ModAttachments.SKILL_PAID, paid + "$nodeId;$itemId;${node.cost}")
        }
        say(player, Component.translatable("vessels.skills.unlocked", node.name))
        for (spec in node.gives) {
            val (id, count) = SkillTrees.parseGive(spec) ?: continue
            val item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(id) ?: continue).orElse(null) ?: continue
            if (item == net.minecraft.world.item.Items.AIR) continue
            var left = count
            while (left > 0) {
                val n = minOf(left, item.getDefaultMaxStackSize())
                val stack = ItemStack(item, n)
                if (!player.inventory.add(stack)) player.drop(stack, false)
                left -= n
            }
        }
        SkillEffects.apply(player)
        player.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.9f, 1.15f)
        sync(player)
    }

    /** Give back everything spent on skills (what each one actually cost when bought) and lock them all again. */
    fun refundAll(player: ServerPlayer) {
        val unlocked = unlockedOf(player)
        if (unlocked.isEmpty()) return
        val paid = player.getAttachedOrElse(ModAttachments.SKILL_PAID, emptyList())
        val totals = LinkedHashMap<Item, Int>()
        for (entry in paid) {
            val parts = entry.split(";")
            if (parts.size != 3 || parts[0] !in unlocked) continue
            val id = ResourceLocation.tryParse(parts[1]) ?: continue
            val item = BuiltInRegistries.ITEM.getOptional(id).orElse(null) ?: continue
            val amount = parts[2].toIntOrNull() ?: continue
            if (amount > 0) totals[item] = (totals[item] ?: 0) + amount
        }
        for ((item, total) in totals) {
            var left = total
            while (left > 0) {
                val n = minOf(left, item.getDefaultMaxStackSize())
                val stack = ItemStack(item, n)
                if (!player.inventory.add(stack)) player.drop(stack, false)
                left -= n
            }
        }
        // Take back the items the unlocked skills handed out (best effort: only what is still in the inventory),
        // so refund + re-unlock can't be used to farm them.
        val type = VesselManager.typeOf(player)
        if (type != null) for (node in SkillTrees.tree(type)) if (node.id in unlocked) for (spec in node.gives) {
            val (id, count) = SkillTrees.parseGive(spec) ?: continue
            val item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(id) ?: continue).orElse(null) ?: continue
            take(player, item, minOf(count, count(player, item)))
        }
        player.setAttached(ModAttachments.SKILLS, emptyList<String>())
        player.setAttached(ModAttachments.SKILL_PAID, emptyList<String>())
        say(player, Component.translatable("vessels.skills.refunded", totals.values.sum()))
        SkillEffects.apply(player)
        player.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.9f, 0.8f)
        sync(player)
    }

    /** Re-read the JSON file (e.g. after copying a new one into config/) and push it to everyone. */
    fun reload(server: MinecraftServer): Boolean {
        val ok = SkillTrees.load()
        for (p in PlayerLookup.all(server)) sync(p)
        return ok
    }

    /** An opped player saved an edited tree for [vesselId]. */
    fun edit(player: ServerPlayer, vesselId: Int, json: String) {
        if (!player.hasPermissions(2)) return
        val type = VesselType.byId(vesselId) ?: return
        val nodes = SkillTrees.parseList(json) ?: return
        SkillTrees.trees[type.id] = nodes
        SkillTrees.save()
        syncAll(player)
    }
}
