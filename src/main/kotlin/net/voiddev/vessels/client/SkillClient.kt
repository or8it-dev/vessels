package net.voiddev.vessels.client

import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.SkillSyncPayload
import net.voiddev.vessels.skills.SkillNode
import net.voiddev.vessels.skills.SkillTrees

/** What the server last told us about skill trees. The screen edits [trees] in place and sends changes back. */
object SkillClient {
    var trees: MutableMap<Int, MutableList<SkillNode>> = HashMap()
        private set
    var unlocked: Set<String> = emptySet()
        private set
    var canEdit = false
        private set

    fun update(p: SkillSyncPayload) {
        trees = SkillTrees.parseAll(p.trees)
        unlocked = p.unlocked.toSet()
        canEdit = p.canEdit
    }

    fun tree(v: VesselType): MutableList<SkillNode> = trees.getOrPut(v.id) { SkillTrees.defaults(v) }

    /** Total of an effect from the unlocked skills of the local player's current vessel (see SkillEffects). */
    fun value(key: String): Double {
        val type = ClientState.vessel ?: return 0.0
        if (unlocked.isEmpty()) return 0.0
        var sum = 0.0
        for (n in trees[type.id] ?: return 0.0) if (n.id in unlocked) for ((k, v) in SkillTrees.effectsOf(n)) if (k == key) sum += v
        return sum
    }

    fun clear() {
        trees = HashMap(); unlocked = emptySet(); canEdit = false
    }
}
