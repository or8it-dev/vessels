package net.voiddev.vessels.world

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.BlockParticleOption
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.VesselsConfig
import net.voiddev.vessels.core.Scheduler
import net.voiddev.vessels.registry.ModBlocks
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Casting, rising, pushing and removing Earth walls. Persistence lives in [EarthWallData]. */
object EarthWalls {
    // Each digit is a column height. First row is nearest the caster, left to right is the caster's left to right.
    private val SHAPE = listOf(
        "022000110",
        "223332221",
        "354333453",
        "234333342",
        "001100220",
    )
    private const val DISTANCE = 4
    private const val MAX_DROP = 40
    private const val LAYER_DELAY = 2 // ticks between each layer rising

    /** Levels we already know have no walls, so the 5-tick loop does not hit the disk for them. */
    private val knownEmpty = HashSet<ResourceKey<Level>>()

    fun cast(player: ServerPlayer): Boolean {
        val level = player.serverLevel()
        val data = EarthWallData.get(level)
        knownEmpty.remove(level.dimension())

        val maxWalls = VesselsConfig.MAX_WALLS.get() + SkillEffects.value(player, "earth.max_walls").toInt()
        if (data.walls.count { it.owner == player.uuid } >= maxWalls) {
            player.displayClientMessage(Component.translatable("vessels.walls_max", maxWalls), true)
            return false
        }

        val yaw = Math.toRadians(player.yRot.toDouble())
        val forward = Vec3(-sin(yaw), 0.0, cos(yaw))
        val right = Vec3(-forward.z, 0.0, forward.x)
        val middle = BlockPos.containing(player.x + forward.x * DISTANCE, player.y, player.z + forward.z * DISTANCE)

        val layers = Array(6) { ArrayList<BlockPos>() }
        var minY = Int.MAX_VALUE
        var maxY = Int.MIN_VALUE
        val cursor = BlockPos.MutableBlockPos()

        for (dx in -6..6) for (dz in -6..6) {
            val col = (dx * right.x + dz * right.z).roundToInt() + 4
            val row = (dx * forward.x + dz * forward.z).roundToInt() + 2
            val height = SHAPE.getOrNull(row)?.getOrNull(col)?.digitToIntOrNull() ?: continue
            if (height <= 0) continue

            cursor.set(middle.x + dx, middle.y, middle.z + dz)
            if (!level.isLoaded(cursor)) continue
            // Step up if this spot is inside a small hill.
            var up = 0
            while (!level.getBlockState(cursor).canBeReplaced() && up < 3) { cursor.move(0, 1, 0); up++ }
            // Drop down until something is underneath.
            var drop = 0
            while (level.getBlockState(cursor.below()).canBeReplaced() && drop < MAX_DROP && cursor.y > level.minBuildHeight) {
                cursor.move(0, -1, 0); drop++
            }
            if (level.getBlockState(cursor.below()).canBeReplaced()) continue // no ground, e.g. over the void

            for (h in 0 until height) {
                val pos = cursor.above(h)
                if (!level.getBlockState(pos).canBeReplaced()) continue
                layers[h].add(pos.immutable())
                minY = minOf(minY, pos.y); maxY = maxOf(maxY, pos.y)
            }
        }

        if (layers.all { it.isEmpty() }) {
            player.displayClientMessage(Component.translatable("vessels.no_room"), true)
            return false
        }

        val center = Vec3(middle.x + 0.5, minY.toDouble(), middle.z + 0.5)
        val wall = EarthWallData.Wall(
            player.uuid,
            level.gameTime + (VesselsConfig.WALL_SECONDS.get() + SkillEffects.value(player, "earth.wall_seconds").toInt()) * 20L,
            center, forward, (maxY + 1 - minY).toDouble()
        )
        data.walls.add(wall)
        data.setDirty()

        // The wall climbs out of the ground one layer at a time.
        for ((h, positions) in layers.withIndex()) {
            Scheduler.runLater(h * LAYER_DELAY) { raiseLayer(level, data, wall, positions) }
        }
        return true
    }

    private fun raiseLayer(level: ServerLevel, data: EarthWallData, wall: EarthWallData.Wall, positions: List<BlockPos>) {
        if (!data.walls.contains(wall) || positions.isEmpty()) return
        val state = ModBlocks.EARTH_WALL.get().defaultBlockState()
        var placedAny = false
        for (pos in positions) {
            val old = level.getBlockState(pos)
            if (!old.canBeReplaced()) continue
            wall.originals[pos] = old
            level.setBlock(pos, state, Block.UPDATE_CLIENTS or Block.UPDATE_NEIGHBORS)
            level.sendParticles(BlockParticleOption(ParticleTypes.BLOCK, state), pos.x + 0.5, pos.y + 0.9, pos.z + 0.5, 2, 0.3, 0.1, 0.3, 0.04)
            placedAny = true
        }
        if (placedAny) {
            val first = positions[0]
            level.playSound(null, first, state.soundType.placeSound, SoundSource.BLOCKS, 1.0f, 0.6f)
            data.setDirty()
        }
    }

    /** Called every 5 ticks from the server tick. */
    fun tick(server: MinecraftServer) {
        for (level in server.allLevels) {
            if (knownEmpty.contains(level.dimension())) continue
            val data = EarthWallData.peek(level)
            if (data == null || data.walls.isEmpty()) {
                knownEmpty.add(level.dimension())
                continue
            }
            val now = level.gameTime
            val iterator = data.walls.iterator()
            while (iterator.hasNext()) {
                val wall = iterator.next()
                if (now >= wall.expireTick) {
                    remove(level, wall)
                    iterator.remove()
                    data.setDirty()
                } else {
                    push(level, wall)
                }
            }
        }
    }

    private fun remove(level: ServerLevel, wall: EarthWallData.Wall) {
        val ours = ModBlocks.EARTH_WALL.get()
        for ((pos, original) in wall.originals) {
            if (!level.isLoaded(pos)) level.getChunk(pos) // load the chunk so the ground is always put back
            if (level.getBlockState(pos).`is`(ours)) {
                level.sendParticles(BlockParticleOption(ParticleTypes.BLOCK, level.getBlockState(pos)), pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, 3, 0.3, 0.3, 0.3, 0.05)
                level.setBlock(pos, original, Block.UPDATE_ALL)
            }
        }
    }

    private fun push(level: ServerLevel, wall: EarthWallData.Wall) {
        val c = wall.center
        val box = AABB(c.x - 7, c.y - 3, c.z - 7, c.x + 7, c.y + wall.top + 3, c.z + 7)
        val right = wall.right
        for (target in level.getEntitiesOfClass(LivingEntity::class.java, box)) {
            if (target.uuid == wall.owner) continue
            if (target is Player && (target.isCreative || target.isSpectator)) continue
            val offset = target.position().subtract(c)
            val depth = offset.dot(wall.forward)
            val across = offset.dot(right)
            if (abs(depth) > 3.5 || abs(across) > 5.5) continue
            if (offset.y < -2.0 || offset.y > wall.top) continue
            val side = if (depth >= 0) 1.0 else -1.0
            val push = VesselsConfig.PUSH_STRENGTH.get() * side
            target.deltaMovement = Vec3(wall.forward.x * push, 0.3, wall.forward.z * push)
            target.hurtMarked = true
        }
    }
}
