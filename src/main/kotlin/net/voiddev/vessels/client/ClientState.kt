package net.voiddev.vessels.client

import net.minecraft.client.Minecraft
import net.voiddev.vessels.core.VesselType

/** What the server last told us about the local player's vessel. Read by the HUD, hover and screen fx. */
object ClientState {
    var vessel: VesselType? = null
        private set
    var cooldownTotal = 0
        private set
    var meter = 0f
        private set
    var active = false
        private set

    /** Other players' vessel ids by entity id (for halos etc.). */
    val tags = HashMap<Int, Int>()

    var secTotal = 0
        private set
    private val weaponEnd = HashMap<Int, Long>()
    private val weaponLen = HashMap<Int, Int>()

    fun weaponCooldown(index: Int, ticks: Int) {
        weaponEnd[index] = (Minecraft.getInstance().level?.gameTime ?: 0L) + ticks
        weaponLen[index] = ticks
    }

    fun weaponLeft(index: Int): Int {
        val now = Minecraft.getInstance().level?.gameTime ?: return 0
        return ((weaponEnd[index] ?: 0L) - now).toInt().coerceAtLeast(0)
    }

    fun weaponTotal(index: Int): Int = weaponLen[index] ?: 1

    /** The secondary ability picked on the wheel (null = first unlocked). */
    var selectedSec: String? = null

    private var secLeftAtSync = 0
    private var cooldownLeftAtSync = 0
    private var syncedAt = 0L

    fun update(vesselId: Int, cooldownLeft: Int, cooldownTotal: Int, meter: Float, active: Boolean, secLeft: Int = 0, secTotal: Int = 0) {
        this.secLeftAtSync = secLeft
        this.secTotal = secTotal
        this.vessel = VesselType.byId(vesselId)
        this.cooldownLeftAtSync = cooldownLeft
        this.cooldownTotal = cooldownTotal
        this.meter = meter
        this.active = active
        this.syncedAt = Minecraft.getInstance().level?.gameTime ?: 0L
    }

    /** Remaining cooldown in ticks, counted down locally between syncs so the HUD bar is smooth. */
    fun cooldownLeft(): Int {
        if (cooldownLeftAtSync <= 0) return 0
        val now = Minecraft.getInstance().level?.gameTime ?: return 0
        return (cooldownLeftAtSync - (now - syncedAt).toInt()).coerceAtLeast(0)
    }

    fun secLeft(): Int {
        if (secLeftAtSync <= 0) return 0
        val now = Minecraft.getInstance().level?.gameTime ?: return 0
        return (secLeftAtSync - (now - syncedAt).toInt()).coerceAtLeast(0)
    }

    fun clear() {
        weaponEnd.clear(); weaponLen.clear()
        selectedSec = null; secLeftAtSync = 0; secTotal = 0
        tags.clear(); vessel = null; cooldownTotal = 0; meter = 0f; active = false; cooldownLeftAtSync = 0
    }
}
