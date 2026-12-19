package net.voiddev.vessels.power

import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.projectile.ThrownEnderpearl
import net.minecraft.world.item.PotionItem
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.effect.MobEffectInstance
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.VesselsConfig
import net.voiddev.vessels.core.Balance
import net.voiddev.vessels.core.Mods
import net.voiddev.vessels.core.EffectRetimer
import net.voiddev.vessels.core.Vessel
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxKind
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.ModNetwork
import net.voiddev.vessels.registry.ModParticles

object SpaceVessel : Vessel(VesselType.SPACE) {
    override val pros = listOf(
        "Ender Teleport (Ability)",
        "Permanent low gravity",
        "After walking off a ledge you hover on the same height for a few seconds (jump to leave, hold sneak to sink)",
    )
    override val cons = listOf(
        "Good potions have half the effect time",
        "Low aura",
        "9 hearts",
    )
    override val cooldownTicks get() = VesselsConfig.ticks(VesselsConfig.SPACE_COOLDOWN)

    override fun onApply(player: ServerPlayer) {
        Mods.set(player, Attributes.MAX_HEALTH, "space_health", -2.0, Operation.ADD_VALUE)
        // Half gravity, and a safe-fall distance that doubles to match (0.04 / 6 blocks, as in the plugin).
        Mods.set(player, Attributes.GRAVITY, "space_gravity", -0.5, Operation.ADD_MULTIPLIED_TOTAL)
        Mods.set(player, Attributes.SAFE_FALL_DISTANCE, "space_fall", 1.0, Operation.ADD_MULTIPLIED_TOTAL)
    }

    override fun onRemove(player: ServerPlayer) {
        VesselManager.hovering.remove(player.uuid)
    }

    override fun onAbility(player: ServerPlayer): Boolean {
        val level = player.serverLevel()
        val pearl = ThrownEnderpearl(level, player)
        pearl.shootFromRotation(player, player.xRot, player.yRot, 0f, 1.5f, 0f)
        level.addFreshEntity(pearl)
        level.playSound(null, player.blockPosition(), SoundEvents.ENDER_PEARL_THROW, SoundSource.PLAYERS, 0.6f, 0.7f)
        return true
    }

    override fun tick(player: ServerPlayer, tickCount: Int) {
        val started = VesselManager.hovering[player.uuid]
        if (started != null) {
            // The client drives hovering; the server only validates and shows it to other players.
            if (player.level().gameTime - started > SkillEffects.hoverTicks(player) + Balance.HOVER_SERVER_GRACE) {
                VesselManager.hovering.remove(player.uuid)
                return
            }
            player.resetFallDistance()
            if (tickCount % 2 == 0) {
                player.serverLevel().sendParticles(
                    ModParticles.VOID_SPARK, player.x, player.y + 0.1, player.z, 2, 0.25, 0.02, 0.25, 0.0
                )
            }
        }
        // No ambient particles for Space: sparks only show while hovering after walking off an edge.
    }

    // ---- events (wired up in Events.kt) ------------------------------------------------------------------------

    /** Halves the duration of good potion effects. Called from the LivingEntity.onEffectAdded mixin. */
    fun onEffectAdded(entity: LivingEntity, inst: MobEffectInstance, source: Entity?) {
        val player = entity as? ServerPlayer ?: return
        if (EffectRetimer.busy || !VesselManager.isVessel(player, VesselType.SPACE)) return
        val effect = inst.effect.value()
        if (inst.isAmbient || inst.isInfiniteDuration || !effect.isBeneficial || effect.isInstantenous) return
        // Potions: drunk (use item is a potion), splashed / lingering / tipped arrows (an effect source exists).
        if (source == null && player.useItem.item !is PotionItem) return
        EffectRetimer.retime(player, inst) { it / 2 }
    }

    /** The Ender Teleport pearl (or any pearl a Space vessel throws) is about to land: show the blink effect. */
    fun onPearlHit(pearl: ThrownEnderpearl) {
        val player = pearl.owner as? ServerPlayer ?: return
        if (!VesselManager.isVessel(player, VesselType.SPACE)) return
        ModNetwork.toNear(player.serverLevel(), player.position(), FxPayload(FxKind.BLINK, player.id, player.position(), pearl.position()))
    }
}
