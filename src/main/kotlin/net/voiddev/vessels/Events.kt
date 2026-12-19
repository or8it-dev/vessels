package net.voiddev.vessels

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.entity.event.v1.EntityElytraEvents
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.player.AttackEntityCallback
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.fabricmc.fabric.api.event.player.UseItemCallback
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.ThrownEnderpearl
import net.minecraft.world.entity.projectile.ThrownPotion
import net.minecraft.world.item.CreativeModeTabs
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.state.BlockState
import net.voiddev.vessels.core.Scheduler
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.power.BloodVessel
import net.voiddev.vessels.power.EarthVessel
import net.voiddev.vessels.power.FlameVessel
import net.voiddev.vessels.power.LightVessel
import net.voiddev.vessels.power.MaceCooldown
import net.voiddev.vessels.power.SpaceVessel
import net.voiddev.vessels.registry.ModItems
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.skills.SkillManager
import net.voiddev.vessels.skills.SkillTrees
import net.voiddev.vessels.world.EarthWalls

/**
 * Every event hook in one place: Fabric API callbacks here, and the static entry points the mixins call
 * (marked @JvmStatic) for things Fabric API has no event for.
 */
object Events {
    fun register() {
        // ---- server lifecycle / join / leave --------------------------------------------------------------------
        ServerTickEvents.END_SERVER_TICK.register { server ->
            Scheduler.tick()
            VesselManager.tick(server)
            if (server.tickCount % 5 == 0) EarthWalls.tick(server)
        }
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ ->
            VesselManager.onLogin(handler.player)
            net.voiddev.vessels.oracle.OracleServer.syncTo(handler.player)
            SkillManager.sync(handler.player)
        }
        ServerLifecycleEvents.SERVER_STARTED.register { SkillTrees.load(); net.voiddev.vessels.oracle.OracleServer.load(it) }
        ServerLifecycleEvents.SERVER_STOPPING.register { net.voiddev.vessels.oracle.OracleServer.onStopping(it) }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ ->
            net.voiddev.vessels.oracle.OracleServer.onLogout(handler.player)
            VesselManager.onLogout(handler.player)
        }
        ServerPlayerEvents.AFTER_RESPAWN.register { _, newPlayer, _ -> VesselManager.reapply(newPlayer) }
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register { player, _, _ -> VesselManager.reapply(player) }
        ServerLifecycleEvents.SERVER_STOPPING.register { Scheduler.clear() } // walls are saved data, nothing to undo

        // A player started seeing another player: tell them which vessel it is (for client-side effects).
        EntityTrackingEvents.START_TRACKING.register { tracked, player ->
            if (tracked is ServerPlayer) ModNetwork.sendTag(tracked, player)
        }

        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            VesselCommand.register(dispatcher)
            net.voiddev.vessels.oracle.OracleServer.register(dispatcher)
        }
        net.voiddev.vessels.oracle.OracleServer.registerEvents()

        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.COMBAT).register { tab -> ModItems.WEAPONS.forEach { tab.accept(it.get()) } }
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS).register { it.accept(ModItems.VESSEL.get()); it.accept(ModItems.DEITY_SOUL.get()); it.accept(ModItems.DEITY_REROLL.get()) }

        // Light's innate wings (skill): gliding works without an elytra item in the chest slot. Runs on both sides.
        EntityElytraEvents.CUSTOM.register { entity, _ -> entity is Player && LightVessel.hasVirtualWings(entity) }

        // ---- interaction ----------------------------------------------------------------------------------------
        UseItemCallback.EVENT.register { player, level, hand ->
            val stack = player.getItemInHand(hand)
            if (EarthVessel.deniesWindCharge(player, stack)) return@register InteractionResultHolder.fail(stack)
            FlameVessel.onUse(player, level, hand) ?: InteractionResultHolder.pass(stack)
        }
        UseBlockCallback.EVENT.register { player, _, hand, _ ->
            if (EarthVessel.deniesWindCharge(player, player.getItemInHand(hand))) InteractionResult.FAIL else InteractionResult.PASS
        }
        AttackEntityCallback.EVENT.register { player, _, _, _, _ -> MaceCooldown.onAttack(player) }

        // ---- damage and death -----------------------------------------------------------------------------------
        ServerLivingEntityEvents.ALLOW_DAMAGE.register { entity, source, amount ->
            FlameVessel.allowDamage(entity, source, amount) && SkillEffects.allowDamage(entity, source)
        }
        ServerLivingEntityEvents.AFTER_DAMAGE.register { entity, source, _, damageTaken, _ ->
            BloodVessel.onDealDamage(entity, source, damageTaken)
            net.voiddev.vessels.power.WeaponAbilities.onHit(entity, source, damageTaken)
            SkillEffects.afterDamage(entity, source, damageTaken)
        }
        ServerLivingEntityEvents.ALLOW_DEATH.register { entity, _, _ ->
            // The Blood Gem and Light wings are never dropped as loot; reapply() hands them back on respawn.
            if (entity is ServerPlayer) {
                BloodVessel.beforeDeath(entity)
                LightVessel.removeWingsBeforeDeath(entity)
            }
            true
        }
        // A player killed by another player drops a Vessel (an ingredient of the Deity's Reroll).
        ServerLivingEntityEvents.AFTER_DEATH.register { entity, source ->
            SkillEffects.afterDeath(entity, source)
            if (entity is ServerPlayer && source.entity is ServerPlayer && source.entity !== entity) {
                entity.spawnAtLocation(ItemStack(ModItems.VESSEL.get()))
            }
        }
    }

    // ---- entry points for the mixins ----------------------------------------------------------------------------

    /** LivingEntityMixin: an effect was just added. */
    @JvmStatic
    fun onEffectAdded(entity: LivingEntity, inst: MobEffectInstance, source: Entity?) {
        SpaceVessel.onEffectAdded(entity, inst, source)
        LightVessel.onEffectAdded(entity, inst, source)
    }

    /** BlockMixin: the drops of a block about to be broken (auto smelting). Always returns a fresh list. */
    @JvmStatic
    fun onBlockDrops(drops: List<ItemStack>, state: BlockState, breaker: Entity?): List<ItemStack> =
        EarthVessel.smelt(drops, state, breaker)

    /** ThrownEnderpearlMixin */
    @JvmStatic
    fun onPearlHit(pearl: ThrownEnderpearl) = SpaceVessel.onPearlHit(pearl)

    /** ThrownPotionMixin */
    @JvmStatic
    fun onPotionHit(potion: ThrownPotion) = FlameVessel.onPotionImpact(potion)

    /** MaceItemMixin: a Light player with the right skill may mace-smash while gliding (vanilla forbids it). */
    @JvmStatic
    fun canGlideSmash(entity: LivingEntity): Boolean =
        entity is Player && entity.isFallFlying && SkillEffects.has(entity, "light.mace_glide")

    /** True unless [stack] is a deity weapon of a deity [player] does not serve. Client side and creative always pass. */
    @JvmStatic
    fun canHandle(player: net.minecraft.world.entity.player.Player, stack: ItemStack): Boolean {
        val weapon = stack.item as? net.voiddev.vessels.item.DeityWeaponItem ?: return true
        if (player.level().isClientSide) return true
        return VesselManager.typeOf(player) == weapon.vessel
    }

    /** Crafting a deity weapon: right vessel AND (if the config says so) the "Unlock crafting" skill. */
    @JvmStatic
    fun canCraft(player: net.minecraft.world.entity.player.Player, stack: ItemStack): Boolean {
        val weapon = stack.item as? net.voiddev.vessels.item.DeityWeaponItem ?: return true
        if (player.level().isClientSide) return true
        if (!canTake(player, stack)) return false
        if (!net.voiddev.vessels.core.Rituals.mayCraft(player, weapon.vessel)) return false
        // Allowed: the weapon is turned into a ritual a tick later instead of being kept.
        net.voiddev.vessels.core.Rituals.markCrafting(player, weapon.vessel)
        return true
    }

    /** Same as [canHandle], and tells the player why when it says no. */
    @JvmStatic
    fun canTake(player: net.minecraft.world.entity.player.Player, stack: ItemStack): Boolean {
        if (canHandle(player, stack)) return true
        val weapon = stack.item as? net.voiddev.vessels.item.DeityWeaponItem ?: return true
        player.displayClientMessage(
            net.minecraft.network.chat.Component.translatable("vessels.weapon.denied", net.minecraft.network.chat.Component.translatable(weapon.vessel.translationKey)), true
        )
        return false
    }

    /** The Blood Gem and the Blessed Wings are bound to their owner: they can never leave the player's own inventory. */
    @JvmStatic
    fun isBound(stack: ItemStack): Boolean = stack.item is net.voiddev.vessels.item.BloodGemItem || LightVessel.isWings(stack)

    /**
     * PlayerMixin: [player] is trying to throw [stack]. Returns true if that must be cancelled; the item
     * (already taken out of its slot by vanilla at this point) goes straight back to the inventory.
     */
    @JvmStatic
    fun blockDrop(player: net.minecraft.world.entity.player.Player, stack: ItemStack): Boolean {
        if (!isBound(stack)) return false
        if (!player.level().isClientSide) player.inventory.add(stack)
        return true
    }
}
