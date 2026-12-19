package net.voiddev.vessels.core

/** Values both the client and the server must agree on. (COMMON config is not synced to clients.) */
object Balance {
    /** Space hover length. Vanilla kicks "flying" players after 80 ticks above no blocks, so stay under that. */
    const val HOVER_TICKS = 60
    const val HOVER_SERVER_GRACE = 20
    const val NET_VERSION = "1"
}
