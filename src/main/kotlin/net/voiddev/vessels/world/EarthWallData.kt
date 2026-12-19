package net.voiddev.vessels.world

import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.nbt.Tag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * Every live Earth wall, saved with the world. The plugin kept this in memory and put the old blocks back in
 * onDisable; a crash left permanent walls. Persisting it means walls survive restarts and always get cleaned up.
 */
class EarthWallData : SavedData() {
    class Wall(
        val owner: UUID,
        var expireTick: Long,
        val center: Vec3,
        val forward: Vec3,
        val top: Double,
    ) {
        val right: Vec3 get() = Vec3(-forward.z, 0.0, forward.x)

        /** Wall block position -> the block that was there before. Filled in as the wall rises. */
        val originals = LinkedHashMap<BlockPos, BlockState>()
    }

    val walls = ArrayList<Wall>()

    override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
        val list = ListTag()
        for (w in walls) {
            val t = CompoundTag()
            t.putUUID("owner", w.owner)
            t.putLong("expire", w.expireTick)
            t.putDouble("cx", w.center.x); t.putDouble("cy", w.center.y); t.putDouble("cz", w.center.z)
            t.putDouble("fx", w.forward.x); t.putDouble("fz", w.forward.z)
            t.putDouble("top", w.top)
            val blocks = ListTag()
            for ((pos, state) in w.originals) {
                val b = CompoundTag()
                b.putLong("p", pos.asLong())
                b.put("s", NbtUtils.writeBlockState(state))
                blocks.add(b)
            }
            t.put("blocks", blocks)
            list.add(t)
        }
        tag.put("walls", list)
        return tag
    }

    companion object {
        const val NAME = "vessels_earth_walls"

        val FACTORY = SavedData.Factory<EarthWallData>(
            { EarthWallData() },
            { tag: CompoundTag, registries: HolderLookup.Provider -> load(tag, registries) },
            null
        )

        private fun load(tag: CompoundTag, registries: HolderLookup.Provider): EarthWallData {
            val data = EarthWallData()
            val blockLookup = registries.lookupOrThrow(Registries.BLOCK)
            val list = tag.getList("walls", Tag.TAG_COMPOUND.toInt())
            for (i in 0 until list.size) {
                val t = list.getCompound(i)
                val wall = Wall(
                    t.getUUID("owner"), t.getLong("expire"),
                    Vec3(t.getDouble("cx"), t.getDouble("cy"), t.getDouble("cz")),
                    Vec3(t.getDouble("fx"), 0.0, t.getDouble("fz")),
                    t.getDouble("top")
                )
                val blocks = t.getList("blocks", Tag.TAG_COMPOUND.toInt())
                for (j in 0 until blocks.size) {
                    val b = blocks.getCompound(j)
                    wall.originals[BlockPos.of(b.getLong("p"))] = NbtUtils.readBlockState(blockLookup, b.getCompound("s"))
                }
                data.walls.add(wall)
            }
            return data
        }

        fun get(level: ServerLevel): EarthWallData = level.dataStorage.computeIfAbsent(FACTORY, NAME)

        /** Like [get] but never creates the file. */
        fun peek(level: ServerLevel): EarthWallData? = level.dataStorage.get(FACTORY, NAME)
    }
}
