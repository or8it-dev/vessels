package net.voiddev.vessels

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files

/**
 * Balance knobs, stored in `config/vessels.json` (created on first start, edit and restart to apply).
 * Values are clamped to sane ranges when loaded, so a typo can't break the game.
 */
object VesselsConfig {
    class DoubleValue(val path: String, val def: Double, val min: Double, val max: Double, val comment: String) {
        @Volatile private var value = def
        fun get(): Double = value
        internal fun load(v: Double) { value = v.coerceIn(min, max) }
    }

    class IntValue(val path: String, val def: Int, val min: Int, val max: Int, val comment: String) {
        @Volatile private var value = def
        fun get(): Int = value
        internal fun load(v: Int) { value = v.coerceIn(min, max) }
    }

    class BoolValue(val path: String, val def: Boolean, val comment: String) {
        @Volatile private var value = def
        fun get(): Boolean = value
        internal fun load(v: Boolean) { value = v }
    }

    private val doubles = ArrayList<DoubleValue>()
    private val ints = ArrayList<IntValue>()
    private val bools = ArrayList<BoolValue>()
    private var section = ""

    private fun push(name: String) { section = name }
    private fun pop() { section = "" }

    private fun seconds(name: String, def: Double, comment: String) = dbl(name, def, 0.0, 3600.0, comment)

    private fun dbl(name: String, def: Double, min: Double, max: Double, comment: String) =
        DoubleValue("$section.$name", def, min, max, comment).also { doubles.add(it) }

    private fun int(name: String, def: Int, min: Int, max: Int, comment: String) =
        IntValue("$section.$name", def, min, max, comment).also { ints.add(it) }

    private fun bool(name: String, def: Boolean, comment: String) =
        BoolValue("$section.$name", def, comment).also { bools.add(it) }

    init { push("cooldowns") }
    val OCEANS_COOLDOWN = seconds("oceans", 2.0, "Water Dash cooldown (seconds)")
    val FLAME_COOLDOWN = seconds("flame", 15.0, "Fire Breath cooldown (seconds)")
    val EARTH_COOLDOWN = seconds("earth", 5.0, "Earth Wall cooldown (seconds)")
    val SPACE_COOLDOWN = seconds("space", 10.0, "Ender Teleport cooldown (seconds)")
    val BLOOD_COOLDOWN = seconds("blood", 2.0, "Blood Hunt cooldown (seconds)")
    val LIGHT_COOLDOWN = seconds("light", 15.0, "Divine Light cooldown (seconds)")
    val MACE_COOLDOWN = seconds("mace", 45.0, "Cooldown applied to every player's mace after a swing (seconds)")
    init { pop() }

    init { push("oceans") }
    val DASH_SPEED = dbl("dashSpeed", 3.0, 0.5, 6.0, "Dash velocity in blocks per tick (3.0 = riptide III)")
    val CONDUIT_SECONDS = int("conduitSeconds", 60, 1, 3600, "Seconds of Conduit Power in water before you start glowing")
    init { pop() }

    init { push("flame") }
    val BREATH_DAMAGE = dbl("breathDamage", 4.0, 0.0, 100.0, "Damage per breath tick (2.0 = one heart)")
    val BREATH_RANGE = dbl("breathRange", 6.0, 1.0, 24.0, "Fire Breath range in blocks")
    val BREATH_ANGLE = dbl("breathAngle", 25.0, 5.0, 90.0, "Fire Breath cone half-angle in degrees")
    val FIREBALL_DAMAGE = dbl("fireballDamage", 14.0, 0.0, 200.0, "Direct damage of a Flame fireball")
    val FIREBALL_POWER = int("fireballPower", 3, 0, 10, "Explosion power of a Flame fireball (ghast = 1, TNT = 4)")
    val WATER_DEATH_SECONDS = int("waterSeconds", 15, 1, 600, "Seconds in water before the Wither damage starts")
    init { pop() }

    init { push("earth") }
    val WALL_SECONDS = int("wallSeconds", 30, 1, 600, "How long a wall stands (seconds)")
    val MAX_WALLS = int("maxWalls", 2, 1, 10, "Walls one player can have up at once")
    val PUSH_STRENGTH = dbl("pushStrength", 1.5, 0.0, 5.0, "How hard the wall shoves people away")
    init { pop() }

    init { push("space") }
    val PEARL_DAMAGE = dbl("pearlLandingDamage", 5.0, 0.0, 40.0, "Damage taken when the Ender Teleport lands (vanilla pearls deal 5)")
    init { pop() }

    init { push("items") }
    val CHOOSE_VESSEL = bool("chooseVessel", true, "New players pick their own vessel on first join (false = a random one is assigned)")
    val WEAPONS_NEED_SKILL = bool("weaponsNeedSkill", true, "Deity weapons can only be crafted after unlocking the matching 'Unlock crafting' skill effect (false = every vessel can craft its weapon right away)")
    init { pop() }

    init { push("blood") }
    val MAX_METER = dbl("maxMeter", 100.0, 1.0, 10000.0, "Damage you must deal to fill the blood meter")
    val HUNT_DRAIN = dbl("huntDrainPerSecond", 2.5, 0.1, 100.0, "Blood lost per second during Blood Hunt")
    val MAX_CHARGE = int("maxCharge", 8, 1, 40, "Maximum Brimstone charge in health points (2 = one heart)")
    val CHARGE_TICKS_PER_HP = int("chargeTicksPerHp", 20, 1, 200, "Ticks of holding the gem per health point of charge (20 = 1 HP per second)")
    val LIFESTEAL = dbl("lifesteal", 0.40, 0.0, 2.0, "Fraction of damage dealt that heals you")
    val MAX_SPEED_BONUS = dbl("maxSpeedBonus", 0.40, 0.0, 2.0, "Speed bonus at a full blood meter (0.4 = +40%)")
    val BRIMSTONE_RANGE = dbl("brimstoneRange", 60.0, 5.0, 200.0, "Brimstone beam range in blocks")
    init { pop() }

    init { push("light") }
    val BEAM_DAMAGE = dbl("beamDamage", 3.0, 0.0, 100.0, "Divine Light damage every half second")
    val BEAM_RADIUS = dbl("beamRadius", 3.0, 1.0, 12.0, "Divine Light radius in blocks")
    init { pop() }

    init { push("world") }
    init { pop() }


    fun ticks(seconds: DoubleValue): Int = (seconds.get() * 20).toInt()

    // ---- file handling ------------------------------------------------------------------------------------------

    private val gson = GsonBuilder().setPrettyPrinting().create()

    /** Read the file (writing defaults for anything missing). Called once from the mod initializer. */
    fun load() {
        val file = FabricLoader.getInstance().configDir.resolve("vessels.json")
        val root = try {
            if (Files.exists(file)) gson.fromJson(Files.readString(file), JsonObject::class.java) ?: JsonObject() else JsonObject()
        } catch (e: Exception) {
            Vessels.LOGGER.warn("Could not read {} ({}); using defaults", file, e.toString())
            JsonObject()
        }
        fun section(path: String): JsonObject {
            val (sec) = path.split(".")
            return root.getAsJsonObject(sec) ?: JsonObject().also { root.add(sec, it) }
        }
        for (v in doubles) {
            val key = v.path.substringAfter(".")
            val sec = section(v.path)
            if (sec.has(key)) v.load(runCatching { sec.get(key).asDouble }.getOrDefault(v.def)) else sec.addProperty(key, v.def)
        }
        for (v in ints) {
            val key = v.path.substringAfter(".")
            val sec = section(v.path)
            if (sec.has(key)) v.load(runCatching { sec.get(key).asInt }.getOrDefault(v.def)) else sec.addProperty(key, v.def)
        }
        for (v in bools) {
            val key = v.path.substringAfter(".")
            val sec = section(v.path)
            if (sec.has(key)) v.load(runCatching { sec.get(key).asBoolean }.getOrDefault(v.def)) else sec.addProperty(key, v.def)
        }
        runCatching { Files.writeString(file, gson.toJson(root)) }
    }
}
