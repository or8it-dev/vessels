package net.voiddev.vessels.core

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.chunk.LevelChunk

object GlobalWeaponLimits {
    private enum class Kind { MACE, SPEAR }

    private data class Category(val kind: Kind, val enchanted: Boolean)
    private data class StackRef(val stack: ItemStack, val replace: (ItemStack) -> Unit)

    private val loadedChunks = HashMap<ServerLevel, MutableSet<LevelChunk>>()
    private var scanPending = false
    private var lastScanTick = -20

    fun register() {
        ServerChunkEvents.CHUNK_LOAD.register { level, chunk ->
            loadedChunks.getOrPut(level) { LinkedHashSet() }.add(chunk)
            scanPending = true
        }
        ServerChunkEvents.CHUNK_UNLOAD.register { level, chunk ->
            loadedChunks[level]?.remove(chunk)
            scanPending = true
        }
        ServerPlayConnectionEvents.JOIN.register { _, _, _ -> scanPending = true }
        ServerTickEvents.END_SERVER_TICK.register { server -> tick(server) }
        ServerLifecycleEvents.SERVER_STOPPING.register {
            loadedChunks.clear()
            scanPending = false
            lastScanTick = -20
        }
    }

    private fun tick(server: MinecraftServer) {
        if (!scanPending && server.tickCount % 20 != 0) return
        if (server.tickCount - lastScanTick < 20) return
        scanPending = false
        lastScanTick = server.tickCount
        enforce(server)
    }

    private fun enforce(server: MinecraftServer) {
        val stacks = HashMap<Category, MutableList<StackRef>>()

        fun add(stack: ItemStack, replace: (ItemStack) -> Unit) {
            if (stack.isEmpty) return
            val id = BuiltInRegistries.ITEM.getKey(stack.item)
            if (id.namespace != "minecraft" && id.namespace != "vanillabackport") return
            val kind = when {
                id.path == "mace" -> Kind.MACE
                id.path == "spear" || id.path.endsWith("_spear") -> Kind.SPEAR
                else -> return
            }
            val category = Category(kind, stack.isEnchanted)
            stacks.getOrPut(category) { ArrayList() }.add(StackRef(stack, replace))
        }

        fun addContainer(container: Container) {
            for (slot in 0 until container.containerSize) {
                val stack = container.getItem(slot)
                add(stack) { replacement ->
                    container.setItem(slot, replacement)
                    container.setChanged()
                }
            }
        }

        // Keep player-held items before removing overflow from storage or dropped items.
        for (player in server.playerList.players) {
            addContainer(player.inventory)
            addContainer(player.enderChestInventory)
            add(player.containerMenu.carried) { replacement -> player.containerMenu.setCarried(replacement) }
        }

        for ((level, chunks) in loadedChunks) {
            if (level.server !== server) continue
            for (chunk in chunks.toList()) {
                for (blockEntity in chunk.blockEntities.values) {
                    if (blockEntity is Container) addContainer(blockEntity)
                }
            }
        }

        for (level in server.allLevels) {
            for (entity in level.allEntities) {
                if (entity is Player) continue
                if (entity is Container) addContainer(entity)
                if (entity is LivingEntity) {
                    for (slot in EquipmentSlot.values()) {
                        val stack = entity.getItemBySlot(slot)
                        add(stack) { replacement -> entity.setItemSlot(slot, replacement) }
                    }
                }
                if (entity is ItemFrame) {
                    add(entity.item) { replacement -> entity.setItem(replacement) }
                }
                if (entity is ItemEntity) {
                    add(entity.item) { replacement ->
                        if (replacement.isEmpty) entity.discard() else entity.setItem(replacement)
                    }
                }
            }
        }

        for ((category, refs) in stacks) {
            var remaining = if (category.enchanted) 1 else 2
            for (ref in refs) {
                val keep = ref.stack.count.coerceAtMost(remaining)
                val remove = ref.stack.count - keep
                if (remove > 0) {
                    val replacement = ref.stack.copy()
                    replacement.shrink(remove)
                    ref.replace(replacement)
                }
                remaining -= keep
            }
        }
    }
}