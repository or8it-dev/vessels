package net.voiddev.vessels.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback
import net.minecraft.core.particles.SimpleParticleType
import net.voiddev.vessels.client.fx.BeamRenderer
import net.voiddev.vessels.client.fx.FxManager
import net.voiddev.vessels.client.fx.GlowProvider
import net.voiddev.vessels.client.fx.VeilFx
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.FxPayload
import net.voiddev.vessels.network.SyncPayload
import net.voiddev.vessels.network.TagPayload
import net.voiddev.vessels.registry.ModParticles

/** Client-only setup (Fabric client entrypoint). */
object VesselsClient : ClientModInitializer {
    override fun onInitializeClient() {
        Keybinds.register()
        ClientHover.register()
        FxManager.register()
        BeamRenderer.register()

        HudRenderCallback.EVENT.register { g, delta -> VesselHud.render(g, delta); WeaponHud.render(g) }
        // Returning true cancels the left click (Blood Gem fires banked Brimstone instead).
        ClientPreAttackCallback.EVENT.register { _, _, _ -> Keybinds.onAttackClick() }

        registerParticles()
        registerCrossbowModels()
        OracleClient.register()

        ClientPlayNetworking.registerGlobalReceiver(SyncPayload.TYPE) { p, _ -> ClientPayloads.sync(p) }
        ClientPlayNetworking.registerGlobalReceiver(net.voiddev.vessels.network.WeaponCdPayload.TYPE) { p, _ -> ClientState.weaponCooldown(p.index, p.ticks) }
        ClientPlayNetworking.registerGlobalReceiver(net.voiddev.vessels.network.OpenChoicePayload.TYPE) { _, _ ->
            val mc = net.minecraft.client.Minecraft.getInstance()
            mc.execute { mc.setScreen(VesselChoiceScreen()) }
        }
        ClientPlayNetworking.registerGlobalReceiver(TagPayload.TYPE) { p, _ -> ClientPayloads.tag(p) }
        ClientPlayNetworking.registerGlobalReceiver(FxPayload.TYPE) { p, _ -> ClientPayloads.fx(p) }
        ClientPlayNetworking.registerGlobalReceiver(net.voiddev.vessels.network.SkillSyncPayload.TYPE) { p, _ -> ClientPayloads.skills(p) }

        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            ClientState.clear()
            SkillClient.clear()
            FxManager.clear()
        }

        net.voiddev.vessels.skills.SkillEffects.clientSource = { SkillClient.value(it) }
        VeilFx.init()
    }

    private fun glow(type: SimpleParticleType, tint: Int, size: Float, life: Int, gravity: Float, drag: Float) {
        ParticleFactoryRegistry.getInstance().register(type, ParticleFactoryRegistry.PendingParticleFactory<SimpleParticleType> { sprites ->
            GlowProvider(sprites, tint, size, life, gravity, drag)
        })
    }

    /** Vanilla registers the crossbow's "pull / pulling / charged / firework" model predicates per item, so ours needs them too. */
    private fun registerCrossbowModels() {
        val item = net.voiddev.vessels.registry.ModItems.OCEANS_CROSSBOW.get()
        fun id(s: String) = net.minecraft.resources.ResourceLocation.withDefaultNamespace(s)
        net.minecraft.client.renderer.item.ItemProperties.register(item, id("pull")) { stack, _, entity, _ ->
            if (entity == null || net.minecraft.world.item.CrossbowItem.isCharged(stack)) 0f
            else (stack.getUseDuration(entity) - entity.useItemRemainingTicks).toFloat() / 25f
        }
        net.minecraft.client.renderer.item.ItemProperties.register(item, id("pulling")) { stack, _, entity, _ ->
            if (entity != null && entity.isUsingItem && entity.useItem == stack && !net.minecraft.world.item.CrossbowItem.isCharged(stack)) 1f else 0f
        }
        net.minecraft.client.renderer.item.ItemProperties.register(item, id("charged")) { stack, _, _, _ ->
            if (net.minecraft.world.item.CrossbowItem.isCharged(stack)) 1f else 0f
        }
        net.minecraft.client.renderer.item.ItemProperties.register(item, id("firework")) { stack, _, _, _ ->
            val c = stack.get(net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES)
            if (c != null && c.contains(net.minecraft.world.item.Items.FIREWORK_ROCKET)) 1f else 0f
        }
    }

    private fun registerParticles() {
        // type, tint, size, lifetime(ticks), gravity, drag
        glow(ModParticles.EMBER, 0xFF7A1A, 0.09f, 22, -0.01f, 0.94f)
        glow(ModParticles.BLOOD_MOTE, VesselType.BLOOD.rgb, 0.07f, 30, 0.0f, 0.92f)
        glow(ModParticles.RADIANCE, 0xFFF1A8, 0.11f, 34, -0.02f, 0.98f)
        glow(ModParticles.VOID_SPARK, 0xB36BFF, 0.08f, 26, 0.0f, 0.9f)
        glow(ModParticles.TIDE, 0x4FA8FF, 0.07f, 20, 0.0f, 0.88f)
        glow(ModParticles.GLOW, 0xFFFFFF, 0.07f, 24, 0.0f, 0.95f)
    }
}
