package net.voiddev.vessels.network

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.voiddev.vessels.registry.rl

private const val MAX_JSON = 4_000_000   // size of the JSON once unpacked
private const val MAX_PACKED = 900_000     // size on the wire (a packet may not be bigger than 1 MiB; client -> server is far smaller in practice)

/** Skill tree JSON is gzipped on the wire: big trees would otherwise go over the packet size limits. */
private fun pack(s: String): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    java.util.zip.GZIPOutputStream(out).use { it.write(s.toByteArray(Charsets.UTF_8)) }
    return out.toByteArray()
}

private fun unpack(b: ByteArray): String {
    java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(b)).use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_JSON) throw java.io.IOException("skill tree JSON too large")
        }
        return out.toString(Charsets.UTF_8)
    }
}

/** Server -> client: every skill tree (JSON), this player's unlocked skill ids, and whether they may edit trees. */
data class SkillSyncPayload(val trees: String, val unlocked: List<String>, val canEdit: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SkillSyncPayload>(rl("skill_sync"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SkillSyncPayload> = StreamCodec.of(
            { buf, p ->
                buf.writeByteArray(pack(p.trees))
                buf.writeVarInt(p.unlocked.size)
                for (s in p.unlocked) buf.writeUtf(s, 64)
                buf.writeBoolean(p.canEdit)
            },
            { buf ->
                val trees = unpack(buf.readByteArray(MAX_PACKED))
                val n = buf.readVarInt()
                val list = ArrayList<String>(n)
                repeat(n) { list.add(buf.readUtf(64)) }
                SkillSyncPayload(trees, list, buf.readBoolean())
            }
        )
    }
}

/** Client -> server: spend Vessels to unlock a skill in my own vessel's tree. */
data class SkillUnlockPayload(val id: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SkillUnlockPayload>(rl("skill_unlock"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SkillUnlockPayload> = StreamCodec.of(
            { buf, p -> buf.writeUtf(p.id, 64) },
            { buf -> SkillUnlockPayload(buf.readUtf(64)) }
        )
    }
}

/** Client -> server: an opped player's edited tree for one vessel (the server re-checks permission and sanitizes). */
data class SkillEditPayload(val vessel: Int, val tree: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SkillEditPayload>(rl("skill_edit"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SkillEditPayload> = StreamCodec.of(
            { buf, p -> buf.writeVarInt(p.vessel); buf.writeByteArray(pack(p.tree)) },
            { buf -> SkillEditPayload(buf.readVarInt(), unpack(buf.readByteArray(32000))) }
        )
    }
}

/** Client -> server: give me back everything I spent on skills and lock them all again. */
class SkillRefundPayload : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SkillRefundPayload>(rl("skill_refund"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SkillRefundPayload> = StreamCodec.of(
            { _, _ -> },
            { _ -> SkillRefundPayload() }
        )
    }
}
