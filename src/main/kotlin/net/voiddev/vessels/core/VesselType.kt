package net.voiddev.vessels.core

/** The six deities. [id] matches the numbers the original Paper plugin stored, so worlds can be migrated by hand. */
enum class VesselType(val id: Int, val key: String, val rgb: Int) {
    OCEANS(1, "oceans", 0x3F8CFF),
    FLAME(2, "flame", 0xFF5A1F),
    EARTH(3, "earth", 0x4E9B3A),
    SPACE(4, "space", 0x9B4DFF),
    BLOOD(5, "blood", 0xB00020),
    LIGHT(6, "light", 0xFFE066);

    val translationKey: String get() = "vessel.vessels.$key"

    companion object {
        fun byId(id: Int): VesselType? = entries.firstOrNull { it.id == id }
        fun byKey(key: String): VesselType? = entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
    }
}
