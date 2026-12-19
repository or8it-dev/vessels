package net.voiddev.vessels.core

import com.google.gson.GsonBuilder
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.storage.LevelResource
import net.voiddev.vessels.Vessels
import net.voiddev.vessels.item.DeityWeaponItem
import net.minecraft.world.phys.Vec3
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.registry.ModItems
import org.joml.Vector3f
import java.nio.file.Files
import java.util.UUID

/**
 * Deity weapon rituals. Only ONE of each weapon can exist on the server at a time.
 * Crafting a deity weapon does not hand it over: it starts a 30 minute ritual at the crafter's coordinates (announced
 * to the whole server), and when the ritual ends the weapon drops on the ground there. Whoever picks it up (only a
 * vessel of that deity can) keeps it.
 *
 * States per deity: NONE (can be crafted), RITUAL (counting down), EXISTS (dropped / owned somewhere).
 * Saved in `vessels_rituals.json` in the world folder.
 */
object Rituals {
    enum class Status { NONE, RITUAL, EXISTS }

    class State(
        var status: String = Status.NONE.name,
        var dim: String = "minecraft:overworld",
        var x: Int = 0, var y: Int = 0, var z: Int = 0,
        var ticks: Int = 0,
        var starter: String = "",
    ) {
        fun status(): Status = runCatching { Status.valueOf(status) }.getOrDefault(Status.NONE)
    }

    const val RITUAL_TICKS = 30 * 60 * 20
    private const val TAG = "vessels_ritual_item"

    private val states = LinkedHashMap<VesselType, State>()
    private val gson = GsonBuilder().setPrettyPrinting().create()

    /** Players who just took a deity weapon out of a crafting result: uuid -> game tick the claim expires. */
    private val crafting = HashMap<UUID, Pair<VesselType, Int>>()

    fun state(v: VesselType): State = states.getOrPut(v) { State() }

    fun weaponItem(v: VesselType): net.minecraft.world.item.Item = ModItems.WEAPONS.map { it.get() }.first { (it as DeityWeaponItem).vessel == v }

    private fun weaponName(v: VesselType): Component = Component.translatable(weaponItem(v).descriptionId)

    private fun colored(v: VesselType, c: Component): MutableComponent = c.copy().withStyle { it.withColor(v.rgb).withBold(true) }

    // ---- setup ---------------------------------------------------------------------------------------------------

    fun register() {
        ServerLifecycleEvents.SERVER_STARTED.register { load(it) }
        ServerLifecycleEvents.SERVER_STOPPING.register { save(it) }
        ServerTickEvents.END_SERVER_TICK.register { tick(it) }
        // Weapon item entities never despawn; if one is really destroyed (void, lava, ...) the weapon can be forged again.
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            if (entity is ItemEntity && entity.item.item is DeityWeaponItem) entity.setUnlimitedLifetime()
        }
        ServerEntityEvents.ENTITY_UNLOAD.register { entity, world ->
            if (entity is ItemEntity) {
                val weapon = entity.item.item as? DeityWeaponItem
                if (weapon != null && entity.removalReason?.shouldDestroy() == true) {
                    val server = world.server
                    Scheduler.runLater(3) { verifyStillExists(server, weapon.vessel) }
                }
            }
        }
    }

    private fun file(server: MinecraftServer) = server.getWorldPath(LevelResource.ROOT).resolve("vessels_rituals.json")

    private fun load(server: MinecraftServer) {
        states.clear()
        runCatching {
            val f = file(server)
            if (Files.exists(f)) {
                val raw: Map<String, State>? = gson.fromJson(Files.readString(f), object : com.google.gson.reflect.TypeToken<Map<String, State>>() {}.type)
                raw?.forEach { (k, s) -> VesselType.byKey(k)?.let { states[it] = s } }
            }
        }.onFailure { Vessels.LOGGER.warn("Could not read vessels_rituals.json", it) }
    }

    fun save(server: MinecraftServer) {
        runCatching {
            Files.writeString(file(server), gson.toJson(states.mapKeys { it.key.key }))
        }.onFailure { Vessels.LOGGER.warn("Could not save vessels_rituals.json", it) }
    }

    // ---- crafting ------------------------------------------------------------------------------------------------

    /** Called when [player] is about to take a deity weapon out of a crafting result. False (with a message) if it can't be made now. */
    fun mayCraft(player: Player, v: VesselType): Boolean {
        val s = state(v)
        // Another player's pending craft blocks this one; the crafter's own pending claim must not (vanilla asks twice per take).
        if (s.status() == Status.NONE && crafting.entries.none { it.key != player.uuid && it.value.first == v }) return true
        val key = if (s.status() == Status.RITUAL) "vessels.ritual.in_progress" else "vessels.ritual.exists"
        player.displayClientMessage(Component.translatable(key, weaponName(v)), true)
        return false
    }

    /** The craft is allowed; the weapon will be turned into a ritual in the next tick. */
    fun markCrafting(player: Player, v: VesselType) {
        val server = (player as? ServerPlayer)?.server ?: return
        crafting[player.uuid] = v to (server.tickCount + 10)
    }

    private fun isRitualMade(stack: ItemStack): Boolean =
        stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)?.copyTag()?.getBoolean(TAG) == true

    private fun processCrafting(server: MinecraftServer) {
        val it = crafting.entries.iterator()
        while (it.hasNext()) {
            val (uuid, claim) = it.next()
            val (v, expires) = claim
            val player = server.playerList.getPlayer(uuid)
            if (player == null) { it.remove(); continue }
            var found = false
            val inv = player.inventory
            for (i in 0 until inv.containerSize) {
                val st = inv.getItem(i)
                if (st.item is DeityWeaponItem && (st.item as DeityWeaponItem).vessel == v && !isRitualMade(st)) { inv.setItem(i, ItemStack.EMPTY); found = true }
            }
            val carried = player.containerMenu.carried
            if (carried.item is DeityWeaponItem && (carried.item as DeityWeaponItem).vessel == v && !isRitualMade(carried)) {
                player.containerMenu.carried = ItemStack.EMPTY; found = true
            }
            if (found) {
                it.remove()
                player.containerMenu.broadcastChanges()
                player.inventoryMenu.broadcastChanges()
                start(server, player, v)
            } else if (server.tickCount > expires) {
                it.remove()
            }
        }
    }

    // ---- the ritual ----------------------------------------------------------------------------------------------

    private fun broadcast(server: MinecraftServer, msg: Component, sound: Boolean = true) {
        server.playerList.broadcastSystemMessage(msg, false)
        if (sound) for (p in server.playerList.players) p.playNotifySound(SoundEvents.BEACON_ACTIVATE, SoundSource.MASTER, 0.7f, 0.6f)
    }

    private fun where(s: State): Component = Component.literal("${s.x}, ${s.y}, ${s.z} (${s.dim})").withStyle(ChatFormatting.YELLOW)

    private fun start(server: MinecraftServer, player: ServerPlayer, v: VesselType) {
        val s = state(v)
        val pos = player.blockPosition()
        s.status = Status.RITUAL.name
        s.dim = player.level().dimension().location().toString()
        s.x = pos.x; s.y = pos.y; s.z = pos.z
        s.ticks = RITUAL_TICKS
        s.starter = player.name.string
        save(server)
        broadcast(
            server,
            Component.literal("✦ ").withStyle(ChatFormatting.GOLD)
                .append(colored(v, Component.translatable("vessels.ritual.begun", player.name, weaponName(v))))
                .append(Component.literal(" "))
                .append(Component.translatable("vessels.ritual.at")).append(where(s))
                .append(Component.literal(" "))
                .append(Component.translatable("vessels.ritual.minutes", RITUAL_TICKS / 1200))
        )
    }

    private fun levelOf(server: MinecraftServer, s: State): ServerLevel =
        server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.tryParse(s.dim) ?: ResourceLocation.parse("minecraft:overworld")))
            ?: server.overworld()

    private fun complete(server: MinecraftServer, v: VesselType) {
        val s = state(v)
        val level = levelOf(server, s)
        level.getChunk(s.x shr 4, s.z shr 4) // make sure the chunk is loaded before dropping
        val stack = ItemStack(weaponItem(v))
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, stack) { it.putBoolean(TAG, true) }
        val drop = ItemEntity(level, s.x + 0.5, s.y + 1.0, s.z + 0.5, stack)
        drop.setUnlimitedLifetime()
        drop.setGlowingTag(true)
        drop.isInvulnerable = true
        drop.setDefaultPickUpDelay()
        level.addFreshEntity(drop)
        EntityType.LIGHTNING_BOLT.create(level)?.let { bolt ->
            bolt.moveTo(s.x + 0.5, s.y.toDouble(), s.z + 0.5)
            bolt.setVisualOnly(true)
            level.addFreshEntity(bolt)
        }
        removeFloatingItem(server, v, s)
        ModNetwork.toNear(level, Vec3(s.x + 0.5, s.y.toDouble(), s.z + 0.5), FxPayload(FxKind.RITUAL_END, -1, Vec3(s.x + 0.5, s.y.toDouble(), s.z + 0.5), Vec3.ZERO, 1f, v.id), 160.0)
        level.playSound(null, s.x + 0.5, s.y + 1.0, s.z + 0.5, SoundEvents.END_PORTAL_SPAWN, SoundSource.AMBIENT, 4f, 1.2f)
        s.status = Status.EXISTS.name
        s.ticks = 0
        save(server)
        broadcast(
            server,
            Component.literal("✦ ").withStyle(ChatFormatting.GOLD)
                .append(colored(v, Component.translatable("vessels.ritual.done", weaponName(v))))
                .append(Component.literal(" "))
                .append(Component.translatable("vessels.ritual.at")).append(where(s))
        )
    }

    private fun milestone(server: MinecraftServer, v: VesselType, s: State, minutes: Int) {
        broadcast(
            server,
            Component.literal("✦ ").withStyle(ChatFormatting.GOLD)
                .append(colored(v, Component.translatable("vessels.ritual.remaining", weaponName(v), minutes)))
                .append(Component.literal(" ")).append(where(s)),
            sound = false
        )
    }

    private fun particles(server: MinecraftServer, v: VesselType, s: State) {
        val level = levelOf(server, s)
        val pos = BlockPos(s.x, s.y, s.z)
        if (!level.isLoaded(pos)) return
        val progress = (1.0 - s.ticks.toDouble() / RITUAL_TICKS).coerceIn(0.0, 1.0).toFloat()
        // The Veil visuals (light, beam, spiral, screen shader) are played by the clients.
        ModNetwork.toNear(level, Vec3(s.x + 0.5, s.y.toDouble(), s.z + 0.5), FxPayload(FxKind.RITUAL, -1, Vec3(s.x + 0.5, s.y.toDouble(), s.z + 0.5), Vec3.ZERO, progress, v.id), 128.0)
        ambientSounds(level, v, s)
        floatingItem(server, v, s)
    }

    /** Quiet ambient sounds around the ritual site. */
    private fun ambientSounds(level: ServerLevel, v: VesselType, s: State) {
        val sec = s.ticks / 20
        val x = s.x + 0.5; val y = s.y + 1.0; val z = s.z + 0.5
        fun snd(e: net.minecraft.sounds.SoundEvent, vol: Float, pitch: Float) = level.playSound(null, x, y, z, e, SoundSource.AMBIENT, vol, pitch)
        val r = level.random
        if (sec % 4 == 0) snd(SoundEvents.BEACON_AMBIENT, 3f, 0.7f)
        if (sec % 3 == 1) snd(SoundEvents.AMETHYST_BLOCK_CHIME, 2f, 0.6f + r.nextFloat() * 0.8f)
        if (sec % 5 == 2) snd(SoundEvents.ENCHANTMENT_TABLE_USE, 2f, 0.5f)
        when (v) {
            VesselType.LIGHT -> if (sec % 6 == 3) snd(SoundEvents.BELL_RESONATE, 2f, 0.6f)
            VesselType.BLOOD -> if (sec % 2 == 0) snd(SoundEvents.WARDEN_HEARTBEAT, 2.5f, 0.9f)
            VesselType.FLAME -> { snd(SoundEvents.FIRE_AMBIENT, 2f, 0.8f + r.nextFloat() * 0.4f); if (sec % 3 == 0) snd(SoundEvents.LAVA_POP, 1.5f, 0.8f) }
            VesselType.OCEANS -> if (sec % 2 == 1) snd(SoundEvents.WATER_AMBIENT, 2f, 0.9f)
            VesselType.SPACE -> if (sec % 4 == 1) snd(SoundEvents.PORTAL_AMBIENT, 2f, 0.7f)
            else -> if (sec % 3 == 0) snd(SoundEvents.STONE_PLACE, 1.5f, 0.5f)
        }
    }

    // ---- floating weapon model (an item_display entity, summoned with a command so it needs no extra APIs) -------

    private var animStep = 0

    private fun tagOf(v: VesselType) = "vessels_ritual_${v.key}"

    private fun runCommand(server: MinecraftServer, command: String) {
        runCatching {
            server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput().withPermission(4), command)
        }.onFailure { Vessels.LOGGER.warn("Ritual command failed: $command", it) }
    }

    private fun f(d: Double) = String.format(java.util.Locale.ROOT, "%.3f", d)

    /** Makes sure the floating weapon exists (once a second) and glides it up/down while it slowly spins. */
    private fun floatingItem(server: MinecraftServer, v: VesselType, s: State) {
        val id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(weaponItem(v)).toString()
        val at = "execute in ${s.dim} positioned ${f(s.x + 0.5)} ${f(s.y + 1.6)} ${f(s.z + 0.5)}"
        val tag = tagOf(v)
        runCommand(
            server,
            "$at unless entity @e[type=minecraft:item_display,tag=$tag,distance=..8] run summon minecraft:item_display ~ ~ ~ " +
                "{Tags:[\"vessels_ritual\",\"$tag\"],item:{id:\"$id\",count:1},item_display:\"fixed\",billboard:\"fixed\"," +
                "brightness:{sky:15,block:15},view_range:2.0f,transformation:{translation:[0f,0f,0f],left_rotation:{axis:[0f,1f,0f],angle:0f},scale:[1.7f,1.7f,1.7f],right_rotation:{axis:[0f,1f,0f],angle:0f}}}"
        )
        animStep++
        val bob = Math.sin(animStep * Math.PI / 2) * 0.18
        val angle = animStep * (Math.PI / 2)
        runCommand(
            server,
            "$at as @e[type=minecraft:item_display,tag=$tag,distance=..8] run data merge entity @s " +
                "{start_interpolation:0,interpolation_duration:20,transformation:{translation:[0f,${f(bob)}f,0f],left_rotation:{axis:[0f,1f,0f],angle:${f(angle)}f},scale:[1.7f,1.7f,1.7f],right_rotation:{axis:[0f,1f,0f],angle:0f}}}"
        )
    }

    private fun removeFloatingItem(server: MinecraftServer, v: VesselType, s: State) {
        runCommand(server, "execute in ${s.dim} run kill @e[type=minecraft:item_display,tag=${tagOf(v)}]")
    }

    // ---- admin ---------------------------------------------------------------------------------------------------

    /** `/vessel ritual <v> set time <minutes>`; 0 finishes it on the next tick. Returns false if no ritual is running. */
    fun setTime(server: MinecraftServer, v: VesselType, minutes: Double): Boolean {
        val s = state(v)
        if (s.status() != Status.RITUAL) return false
        s.ticks = (minutes * 1200).toInt().coerceAtLeast(1)
        save(server)
        return true
    }

    /** `/vessel ritual <v> end`: cancels a running ritual, or clears the "already exists" mark. Returns what it did (null = nothing to do). */
    fun end(server: MinecraftServer, v: VesselType): Status? {
        val s = state(v)
        val was = s.status()
        if (was == Status.NONE) return null
        removeFloatingItem(server, v, s)
        s.status = Status.NONE.name
        s.ticks = 0
        save(server)
        broadcast(
            server,
            Component.literal("✦ ").withStyle(ChatFormatting.GOLD)
                .append(colored(v, Component.translatable(if (was == Status.RITUAL) "vessels.ritual.cancelled" else "vessels.ritual.cleared", weaponName(v)))),
            sound = false
        )
        return was
    }

    fun describe(v: VesselType): Component {
        val s = state(v)
        return when (s.status()) {
            Status.NONE -> Component.translatable("vessels.ritual.status_none", weaponName(v))
            Status.RITUAL -> Component.translatable("vessels.ritual.status_ritual", weaponName(v), "%.1f".format(s.ticks / 1200.0)).append(" ").append(where(s))
            Status.EXISTS -> Component.translatable("vessels.ritual.status_exists", weaponName(v))
        }
    }

    // ---- upkeep --------------------------------------------------------------------------------------------------

    private fun tick(server: MinecraftServer) {
        if (crafting.isNotEmpty()) processCrafting(server)
        for ((v, s) in states) {
            if (s.status() != Status.RITUAL) continue
            s.ticks--
            if (s.ticks <= 0) { complete(server, v); continue }
            if (s.ticks % 20 == 0) particles(server, v, s)
            when (s.ticks) {
                20 * 60 * 20, 10 * 60 * 20, 5 * 60 * 20, 60 * 20 -> milestone(server, v, s, s.ticks / 1200)
            }
        }
        if (server.tickCount % 20 == 0) dropForeign(server)
        if (server.tickCount % 1200 == 0) save(server)
    }

    /** A deity weapon in the hands of someone who isn't that deity's vessel (they changed vessel, were handed it, ...) falls to the ground. */
    private fun dropForeign(server: MinecraftServer) {
        for (p in server.playerList.players) {
            val inv = p.inventory
            for (i in 0 until inv.containerSize) {
                val st = inv.getItem(i)
                val w = st.item as? DeityWeaponItem ?: continue
                if (VesselManager.typeOf(p) == w.vessel) continue
                inv.setItem(i, ItemStack.EMPTY)
                val e = p.drop(st, false) ?: continue
                e.setUnlimitedLifetime()
                e.setPickUpDelay(60)
            }
        }
    }

    /** After a weapon item entity was destroyed: if nobody has the weapon any more, it may be forged again. */
    private fun verifyStillExists(server: MinecraftServer, v: VesselType) {
        val s = state(v)
        if (s.status() != Status.EXISTS) return
        for (p in server.playerList.players) {
            val inv = p.inventory
            for (i in 0 until inv.containerSize) if (isWeapon(inv.getItem(i), v)) return
            if (isWeapon(p.containerMenu.carried, v)) return
            val ender = p.enderChestInventory
            for (i in 0 until ender.containerSize) if (isWeapon(ender.getItem(i), v)) return
        }
        for (level in server.allLevels) for (e in level.allEntities) if (e is ItemEntity && !e.isRemoved && isWeapon(e.item, v)) return
        s.status = Status.NONE.name
        save(server)
        broadcast(
            server,
            Component.literal("✦ ").withStyle(ChatFormatting.GOLD)
                .append(colored(v, Component.translatable("vessels.ritual.destroyed", weaponName(v)))),
            sound = false
        )
    }

    private fun isWeapon(stack: ItemStack, v: VesselType): Boolean = (stack.item as? DeityWeaponItem)?.vessel == v && !stack.isEmpty
}
