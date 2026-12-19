package net.voiddev.vessels.skills

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.gson.GsonBuilder
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.voiddev.vessels.Vessels
import net.voiddev.vessels.core.VesselType
import java.nio.file.Files

/** One extra effect a skill gives (a key from [SkillEffects.defs] and how much). */
class EffectEntry(var key: String = "", var value: Double = 0.0)

/** One skill in a tree. [parent] is the id of the skill that must be unlocked first (null = a root). */
class SkillNode(
    var id: String,
    var x: Int,
    var y: Int,
    var name: String,
    var desc: String,
    var cost: Int,
    var parent: String?,
    /** Registry id of the item this skill costs (cost = how many). */
    var item: String = SkillTrees.DEFAULT_ITEM,
    /** Extra skills that must ALL be unlocked first (in addition to [parent]). */
    var requires: List<String> = emptyList(),
    /** Skills that lock this one out: if any of these is unlocked, this can't be unlocked (pick-one-of branches). */
    var excludes: List<String> = emptyList(),
    /** What this skill does when unlocked (a key from [SkillEffects.defs], or "" for nothing yet) and how much. */
    var effect: String = "",
    var value: Double = 0.0,
    /** More effects this same skill gives, on top of [effect] / [value]. */
    var extra: List<EffectEntry> = emptyList(),
    /** Items handed to the player when it is unlocked, written "namespace:item*count" (count optional). */
    var gives: List<String> = emptyList(),
)

/**
 * The skill trees: one per vessel, editable in game by opped players and saved in the world folder
 * (`vessels_skill_trees.json`). Used by the server as the source of truth; the client keeps its own parsed copy.
 */
object SkillTrees {
    const val MAX_NODES = 250
    const val MAX_COST = 64
    const val DEFAULT_ITEM = "vessels:vessel"
    const val FILE_NAME = "vessels_skill_trees.json"

    private val gson = Gson()
    private val pretty = GsonBuilder().setPrettyPrinting().create()
    private val mapType = object : TypeToken<Map<String, List<SkillNode>>>() {}.type
    private val listType = object : TypeToken<List<SkillNode>>() {}.type

    /** Server-side trees by vessel id. */
    val trees = HashMap<Int, MutableList<SkillNode>>()

    fun defaults(v: VesselType): MutableList<SkillNode> {
        val k = v.key
        return mutableListOf(
            SkillNode("${k}_root", 0, 0, "Awakening", "The first spark of your power.", 1, null),
            SkillNode("${k}_a", -70, 60, "Skill A", "Edit me in game.", 2, "${k}_root"),
            SkillNode("${k}_b", 0, 60, "Skill B", "Edit me in game.", 2, "${k}_root"),
            SkillNode("${k}_c", 70, 60, "Skill C", "Edit me in game.", 2, "${k}_root"),
            SkillNode("${k}_d", 0, 120, "Mastery", "Edit me in game.", 4, "${k}_b"),
        )
    }

    /** Every effect a skill gives: the main one plus the extras. */
    fun effectsOf(n: SkillNode): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        if (n.effect.isNotEmpty()) out.add(n.effect to n.value)
        for (e in n.extra) if (e.key.isNotEmpty()) out.add(e.key to e.value)
        return out
    }

    /** "minecraft:diamond*3" -> ("minecraft:diamond", 3). Null if it is not shaped like that. */
    fun parseGive(spec: String): Pair<String, Int>? {
        val parts = spec.trim().split("*", limit = 2)
        val id = parts[0].trim()
        if (ResourceLocation.tryParse(id) == null) return null
        val count = if (parts.size > 1) (parts[1].trim().toIntOrNull() ?: return null) else 1
        return id to count.coerceIn(1, 64)
    }

    private fun <T> nn(l: List<T>?): List<T> = l ?: emptyList()

    enum class Gate { OPEN, MISSING, BLOCKED }

    /** Everything that must be unlocked first: the parent plus [SkillNode.requires]. */
    fun prereqs(n: SkillNode): List<String> = listOfNotNull(n.parent) + n.requires

    fun gate(n: SkillNode, unlocked: Collection<String>): Gate = when {
        n.excludes.any { it in unlocked } -> Gate.BLOCKED
        prereqs(n).any { it !in unlocked } -> Gate.MISSING
        else -> Gate.OPEN
    }

    fun ensureDefaults() {
        for (v in VesselType.entries) if (trees[v.id] == null) trees[v.id] = defaults(v)
    }

    fun tree(v: VesselType): List<SkillNode> {
        ensureDefaults()
        return trees[v.id]!!
    }

    /** The item a skill costs; falls back to the Vessel item if the id is unknown (e.g. a mod that isn't installed). */
    fun itemOf(node: SkillNode): Item {
        val id = ResourceLocation.tryParse(node.item) ?: return Items.AIR
        val item = BuiltInRegistries.ITEM.getOptional(id).orElse(null)
        return if (item == null || item == Items.AIR) fallbackItem() else item
    }

    private fun fallbackItem(): Item =
        BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(DEFAULT_ITEM)).orElse(Items.AIR)

    // ---- JSON ------------------------------------------------------------------------------------------------------

    fun toJson(nodes: List<SkillNode>): String = gson.toJson(nodes)

    /** All trees in one object keyed by vessel name ("flame", "oceans", ...). */
    private fun byName(all: Map<Int, List<SkillNode>>): Map<String, List<SkillNode>> {
        val out = LinkedHashMap<String, List<SkillNode>>()
        for (v in VesselType.entries) all[v.id]?.let { out[v.key] = it }
        return out
    }

    fun toJson(all: Map<Int, List<SkillNode>>): String = gson.toJson(byName(all))

    fun toPrettyJson(all: Map<Int, List<SkillNode>>): String = pretty.toJson(byName(all))

    /** Parse a list of nodes (null if malformed). Always sanitized. */
    fun parseList(json: String): MutableList<SkillNode>? =
        runCatching { sanitize(gson.fromJson<List<SkillNode>>(json, listType) ?: return null) }.getOrNull()

    fun parseAll(json: String): MutableMap<Int, MutableList<SkillNode>> {
        val out = HashMap<Int, MutableList<SkillNode>>()
        runCatching {
            val raw: Map<String, List<SkillNode>> = gson.fromJson(json, mapType) ?: return out
            for ((k, v) in raw) {
                val id = VesselType.entries.firstOrNull { it.key.equals(k, ignoreCase = true) }?.id ?: k.toIntOrNull() ?: continue
                out[id] = sanitize(v)
            }
        }
        return out
    }

    /** Clamp everything so a hostile or broken client can't store junk: sizes, lengths, unique ids, valid parents. */
    fun sanitize(input: List<SkillNode?>): MutableList<SkillNode> {
        val out = ArrayList<SkillNode>()
        val seen = HashSet<String>()
        for (n in input) {
            if (n == null || out.size >= MAX_NODES) continue
            @Suppress("SENSELESS_COMPARISON")
            val id = (if (n.id == null) "" else n.id).trim().take(32)
            if (id.isEmpty() || !seen.add(id)) continue
            @Suppress("SENSELESS_COMPARISON")
            out.add(
                SkillNode(
                    id, n.x.coerceIn(-2000, 2000), n.y.coerceIn(-2000, 2000),
                    (if (n.name == null) "" else n.name).take(32),
                    (if (n.desc == null) "" else n.desc).take(120),
                    n.cost.coerceIn(0, MAX_COST), n.parent,
                    (if (n.item == null) DEFAULT_ITEM else n.item).trim().take(100).let { if (ResourceLocation.tryParse(it) == null) DEFAULT_ITEM else it },
                    emptyList(), emptyList(),
                    (if (n.effect == null) "" else n.effect).trim().take(48),
                    if (n.value.isNaN()) 0.0 else n.value.coerceIn(-1000.0, 1000.0),
                    (nn(n.extra) as List<EffectEntry?>).filterNotNull().take(8).mapNotNull { e ->
                        val k = ((e.key as String?) ?: "").trim().take(48)
                        if (k.isEmpty()) null else EffectEntry(k, if (e.value.isNaN()) 0.0 else e.value.coerceIn(-1000.0, 1000.0))
                    },
                    (nn(n.gives) as List<String?>).filterNotNull().map { it.trim().take(120) }
                        .mapNotNull { s -> parseGive(s)?.let { "${it.first}*${it.second}" } }.take(8),
                )
            )
        }
        for (n in out) if (n.parent != null && (n.parent == n.id || out.none { it.id == n.parent })) n.parent = null
        // Requirements / exclusions: only real, distinct ids, never itself, at most 8 of each.
        val ids = out.map { it.id }.toSet()
        for (n in out) {
            val oldReq: List<String>? = input.firstOrNull { it?.id?.trim()?.take(32) == n.id }?.requires
            val oldExc: List<String>? = input.firstOrNull { it?.id?.trim()?.take(32) == n.id }?.excludes
            n.requires = (oldReq ?: emptyList()).filter { it in ids && it != n.id && it != n.parent }.distinct().take(8)
            n.excludes = (oldExc ?: emptyList()).filter { it in ids && it != n.id && it != n.parent && it !in n.requires }.distinct().take(8)
        }
        // Lock-outs work both ways: if A locks out B, B locks out A. (A pair where one needs the other is dropped,
        // since it could never be unlocked.)
        val byId = out.associateBy { it.id }
        for (n in out) n.excludes = n.excludes.filter { id -> val o = byId[id]!!; n.id !in prereqs(o) && id !in prereqs(n) }
        for (n in out) for (id in n.excludes) {
            val o = byId[id]!!
            if (n.id !in o.excludes) o.excludes = o.excludes + n.id
        }
        // A skill that can never be reached (its requirements form a loop) loses its requirements.
        val reachable = HashSet<String>()
        var changed = true
        while (changed) {
            changed = false
            for (n in out) if (n.id !in reachable && prereqs(n).all { it in reachable }) { reachable.add(n.id); changed = true }
        }
        for (n in out) if (n.id !in reachable) { n.parent = null; n.requires = emptyList() }
        return out
    }

    // ---- saving ----------------------------------------------------------------------------------------------------

    /** One file with every vessel's tree. Copy it to the server's `config/` folder to import your trees. */
    fun file() = FabricLoader.getInstance().configDir.resolve(FILE_NAME)

    /** Read the file (creating it with defaults if it doesn't exist). Returns false if it was unreadable. */
    fun load(): Boolean {
        trees.clear()
        val file = file()
        var ok = true
        if (Files.exists(file)) {
            runCatching { trees.putAll(parseAll(Files.readString(file))) }
                .onFailure { ok = false; Vessels.LOGGER.warn("Could not read $FILE_NAME, using defaults", it) }
        }
        ensureDefaults()
        if (!Files.exists(file)) save()
        return ok
    }

    fun save() {
        runCatching {
            Files.createDirectories(file().parent)
            Files.writeString(file(), toPrettyJson(trees))
        }.onFailure { Vessels.LOGGER.warn("Could not save $FILE_NAME", it) }
    }
}
