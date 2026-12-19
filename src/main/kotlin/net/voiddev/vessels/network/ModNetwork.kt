package net.voiddev.vessels.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.voiddev.vessels.core.VesselManager
import net.voiddev.vessels.registry.rl
import net.voiddev.vessels.skills.SkillManager

/** Client -> server: a keybind was pressed. action 0 = ability key, 1 = secondary key, 30..32 = weapon ability 1..3. */
data class AbilityPayload(val action: Int) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<AbilityPayload>(rl("ability"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, AbilityPayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.action) },
            { buf -> AbilityPayload(buf.readVarInt()) }
        )
    }
}

/** Server -> client: a weapon ability went on cooldown (index into WeaponAbilities.all, length in ticks). */
data class WeaponCdPayload(val index: Int, val ticks: Int) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<WeaponCdPayload>(rl("weapon_cd"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, WeaponCdPayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.index); buf.writeVarInt(p.ticks) },
            { buf -> WeaponCdPayload(buf.readVarInt(), buf.readVarInt()) }
        )
    }
}

/** Server -> client: a player with no vessel yet joined; open the pick-your-vessel screen. */
data class OpenChoicePayload(val unused: Boolean = true) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<OpenChoicePayload>(rl("open_choice"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, OpenChoicePayload> = StreamCodec.of(
            { buf, p -> buf.writeBoolean(p.unused) },
            { buf -> OpenChoicePayload(buf.readBoolean()) }
        )
    }
}

/** Client -> server: the vessel id the player picked on the choice screen (only honoured while they have none). */
data class ChoosePayload(val vessel: Int) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<ChoosePayload>(rl("choose"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, ChoosePayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.vessel) },
            { buf -> ChoosePayload(buf.readVarInt()) }
        )
    }
}

/** Server -> client: the Oracle name, skin model and who is currently in Oracle mode. */
data class OracleSyncPayload(val name: String, val slim: Boolean, val active: List<java.util.UUID>) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<OracleSyncPayload>(rl("oracle_sync"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, OracleSyncPayload> = StreamCodec.of(
            { buf, p -> buf.writeUtf(p.name, 256); buf.writeBoolean(p.slim); buf.writeCollection(p.active) { b, u -> b.writeUUID(u) } },
            { buf -> OracleSyncPayload(buf.readUtf(256), buf.readBoolean(), buf.readList { it.readUUID() }) }
        )
    }
}

/** Server -> client: the PNG file of the Oracle skin (empty = none). */
class OracleSkinPayload(val png: ByteArray) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<OracleSkinPayload>(rl("oracle_skin"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, OracleSkinPayload> = StreamCodec.of(
            { buf, p -> buf.writeByteArray(p.png) },
            { buf -> OracleSkinPayload(buf.readByteArray(500_000)) }
        )
    }
}

/** Client -> server: the Space vessel started/stopped hovering (movement is client-authoritative in vanilla). */
data class HoverPayload(val active: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<HoverPayload>(rl("hover"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, HoverPayload> = StreamCodec.of(
            { buf, p -> buf.writeBoolean(p.active) },
            { buf -> HoverPayload(buf.readBoolean()) }
        )
    }
}

/** Server -> client: everything the HUD needs about the local player's vessel. */
data class SyncPayload(
    val vessel: Int,
    val cooldownLeft: Int,
    val cooldownTotal: Int,
    val meter: Float,
    val active: Boolean,
    val secLeft: Int = 0,
    val secTotal: Int = 0,
) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SyncPayload>(rl("sync"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SyncPayload> = StreamCodec.of(
            { buf, p ->
                buf.writeVarInt(p.vessel); buf.writeVarInt(p.cooldownLeft); buf.writeVarInt(p.cooldownTotal)
                buf.writeFloat(p.meter); buf.writeBoolean(p.active)
                buf.writeVarInt(p.secLeft); buf.writeVarInt(p.secTotal)
            },
            { buf -> SyncPayload(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readFloat(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt()) }
        )
    }
}

/** Server -> client: which vessel a player (by entity id) has, so clients can draw other players' effects (Light halo). */
data class TagPayload(val entityId: Int, val vessel: Int) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<TagPayload>(rl("tag"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, TagPayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.entityId); buf.writeVarInt(p.vessel) },
            { buf -> TagPayload(buf.readVarInt(), buf.readVarInt()) }
        )
    }
}

object FxKind {
    const val FLAME_BREATH = 0   // entityId, ticks
    const val BLOOD_HUNT = 1     // entityId
    const val DIVINE_LIGHT = 2   // pos, a = radius, ticks
    const val BRIMSTONE = 3      // pos -> pos2, a = charge
    const val BLINK = 4          // pos -> pos2
    const val OCEAN_DASH = 5     // entityId, ticks
    const val RITUAL = 7         // pos = ritual site, a = progress 0..1, ticks = vessel id
    const val RITUAL_END = 8     // pos = ritual site, ticks = vessel id
    const val WEAPON = 9         // entityId, pos = caster, pos2 = aim point, ticks = index into WeaponAbilities.all
    const val SECONDARY = 6      // entityId, pos = caster, pos2 = aim point, ticks = index into SecondaryAbilities.all
}

/**
 * Server -> client: "play this effect". One tiny packet replaces the thousands of particle packets the
 * plugin used to send; the client spawns particles, beams, lights and screen shaders locally.
 */
data class FxPayload(
    val kind: Int,
    val entityId: Int = -1,
    val pos: Vec3 = Vec3.ZERO,
    val pos2: Vec3 = Vec3.ZERO,
    val a: Float = 0f,
    val ticks: Int = 0,
) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<FxPayload>(rl("fx"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, FxPayload> = StreamCodec.of(
            { buf, p ->
                buf.writeVarInt(p.kind); buf.writeVarInt(p.entityId + 1)
                buf.writeDouble(p.pos.x); buf.writeDouble(p.pos.y); buf.writeDouble(p.pos.z)
                buf.writeDouble(p.pos2.x); buf.writeDouble(p.pos2.y); buf.writeDouble(p.pos2.z)
                buf.writeFloat(p.a); buf.writeVarInt(p.ticks)
            },
            { buf ->
                FxPayload(
                    buf.readVarInt(), buf.readVarInt() - 1,
                    Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    buf.readFloat(), buf.readVarInt()
                )
            }
        )
    }
}

object ModNetwork {
    /** Common side: declares every payload type and the server-bound receivers. Client receivers live in VesselsClient. */
    fun registerPayloads() {
        PayloadTypeRegistry.playC2S().register(AbilityPayload.TYPE, AbilityPayload.CODEC)
        PayloadTypeRegistry.playC2S().register(HoverPayload.TYPE, HoverPayload.CODEC)
        PayloadTypeRegistry.playS2C().register(SyncPayload.TYPE, SyncPayload.CODEC)
        PayloadTypeRegistry.playS2C().register(WeaponCdPayload.TYPE, WeaponCdPayload.CODEC)
        PayloadTypeRegistry.playS2C().register(OpenChoicePayload.TYPE, OpenChoicePayload.CODEC)
        PayloadTypeRegistry.playC2S().register(ChoosePayload.TYPE, ChoosePayload.CODEC)
        PayloadTypeRegistry.playS2C().register(OracleSyncPayload.TYPE, OracleSyncPayload.CODEC)
        PayloadTypeRegistry.playS2C().register(OracleSkinPayload.TYPE, OracleSkinPayload.CODEC)
        PayloadTypeRegistry.playS2C().register(TagPayload.TYPE, TagPayload.CODEC)
        PayloadTypeRegistry.playS2C().register(FxPayload.TYPE, FxPayload.CODEC)
        PayloadTypeRegistry.playS2C().register(SkillSyncPayload.TYPE, SkillSyncPayload.CODEC)
        PayloadTypeRegistry.playC2S().register(SkillUnlockPayload.TYPE, SkillUnlockPayload.CODEC)
        PayloadTypeRegistry.playC2S().register(SkillEditPayload.TYPE, SkillEditPayload.CODEC)
        PayloadTypeRegistry.playC2S().register(SkillRefundPayload.TYPE, SkillRefundPayload.CODEC)

        // Fabric runs these handlers on the server thread already.
        ServerPlayNetworking.registerGlobalReceiver(AbilityPayload.TYPE) { payload, ctx ->
            VesselManager.onKey(ctx.player(), payload.action)
        }
        ServerPlayNetworking.registerGlobalReceiver(ChoosePayload.TYPE) { payload, ctx ->
            VesselManager.choose(ctx.player(), payload.vessel)
        }
        ServerPlayNetworking.registerGlobalReceiver(HoverPayload.TYPE) { payload, ctx ->
            VesselManager.onHover(ctx.player(), payload.active)
        }
        ServerPlayNetworking.registerGlobalReceiver(SkillUnlockPayload.TYPE) { payload, ctx ->
            SkillManager.unlock(ctx.player(), payload.id)
        }
        ServerPlayNetworking.registerGlobalReceiver(SkillRefundPayload.TYPE) { _, ctx ->
            SkillManager.refundAll(ctx.player())
        }
        ServerPlayNetworking.registerGlobalReceiver(SkillEditPayload.TYPE) { payload, ctx ->
            SkillManager.edit(ctx.player(), payload.vessel, payload.tree)
        }
    }

    /** Tell everyone (or just [to]) which vessel [target] has. */
    fun sendTag(target: ServerPlayer, to: ServerPlayer? = null) {
        val payload = TagPayload(target.id, VesselManager.typeOf(target)?.id ?: 0)
        if (to != null) {
            ServerPlayNetworking.send(to, payload)
        } else {
            for (p in PlayerLookup.all(target.serverLevel().server)) ServerPlayNetworking.send(p, payload)
        }
    }

    fun toPlayer(player: ServerPlayer, payload: CustomPacketPayload) = ServerPlayNetworking.send(player, payload)

    /** Everyone within [range] blocks of [center] (the caster included). */
    fun toNear(level: ServerLevel, center: Vec3, payload: CustomPacketPayload, range: Double = 96.0) {
        for (p in PlayerLookup.around(level, center, range)) ServerPlayNetworking.send(p, payload)
    }
}
