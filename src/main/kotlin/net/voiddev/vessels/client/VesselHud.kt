package net.voiddev.vessels.client

import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.client.fx.ScreenFx
import net.voiddev.vessels.client.fx.VeilFx
import net.voiddev.vessels.VesselsConfig
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.power.BloodVessel
import net.voiddev.vessels.registry.ModItems

/** Bottom-right panel: vessel name + key hint, cooldown bar, and the Blood / Space meters. */
object VesselHud {
    private const val W = 104
    private const val H = 30

    fun render(g: GuiGraphics, delta: DeltaTracker) {
        val mc = Minecraft.getInstance()
        if (mc.options.hideGui || mc.player == null) return
        drawFallbackOverlay(g, mc, delta)
        val type = ClientState.vessel ?: return

        val x = g.guiWidth() - W - 8
        val h = (if (type == VesselType.BLOOD) H + 16 else H) + 14
        val y = g.guiHeight() - h - 8
        val color = 0xFF000000.toInt() or type.rgb

        g.fill(x, y, x + W, y + h, 0x90000000.toInt())
        g.fill(x, y, x + 2, y + h, color)

        g.drawString(mc.font, Component.translatable(type.translationKey), x + 6, y + 4, color, true)
        val key = Keybinds.ABILITY.translatedKeyMessage
        g.drawString(mc.font, key, x + W - 6 - mc.font.width(key), y + 4, 0xFFCCCCCC.toInt(), true)

        // Cooldown / ready bar.
        val left = ClientState.cooldownLeft()
        val total = ClientState.cooldownTotal.coerceAtLeast(1)
        val bx = x + 6
        val bw = W - 12
        g.fill(bx, y + 16, bx + bw, y + 20, 0xFF222222.toInt())
        if (left > 0) {
            val frac = 1f - left.toFloat() / total
            g.fill(bx, y + 16, bx + (bw * frac).toInt(), y + 20, dim(color))
            val secs = "%.1f".format(left / 20f)
            g.drawString(mc.font, secs, bx, y + 21, 0xFFAAAAAA.toInt(), false)
        } else {
            g.fill(bx, y + 16, bx + bw, y + 20, color)
        }

        // Secondary ability row (pick it with the wheel, use it with the Secondary key).
        run {
            val list = net.voiddev.vessels.power.SecondaryAbilities.unlockedFor(type) { SkillEffects.value(mc.player!!, it) }
            val sel = list.firstOrNull { it.id == ClientState.selectedSec } ?: list.firstOrNull()
            val ry = y + h - 13
            g.fill(bx, ry - 1, bx + bw, ry, 0x40FFFFFF)
            if (sel == null) {
                g.drawString(mc.font, "No secondary", bx, ry + 2, 0xFF777777.toInt(), false)
            } else {
                val sl = ClientState.secLeft()
                val st = ClientState.secTotal.coerceAtLeast(1)
                g.drawString(mc.font, sel.name, bx, ry + 2, if (sl > 0) 0xFF888888.toInt() else 0xFFFFFFFF.toInt(), false)
                val kt = Keybinds.SECONDARY.translatedKeyMessage
                g.drawString(mc.font, kt, bx + bw - mc.font.width(kt), ry + 2, 0xFFCCCCCC.toInt(), false)
                g.fill(bx, ry + 11, bx + bw, ry + 12, 0xFF222222.toInt())
                g.fill(bx, ry + 11, bx + (bw * (if (sl > 0) 1f - sl.toFloat() / st else 1f)).toInt(), ry + 12, if (sl > 0) dim(color) else color)
            }
        }

        // Second bar: Blood charge/hunt meter, or the Space hover budget.
        when (type) {
            VesselType.BLOOD -> {
                // Brimstone counter sits above the blood meter.
                val gem = brimstoneGem(mc)
                val banked = gem?.let { BloodVessel.storedCharge(it) } ?: 0
                // While right-click is held the pending charge counts up live (you pay for it on release).
                val pendingExact = if (gem != null && mc.player!!.isUsingItem && mc.player!!.useItem.`is`(ModItems.BLOOD_GEM.get()))
                    BloodVessel.chargeExact(mc.player!!, gem, mc.player!!.ticksUsingItem) else 0.0
                val pending = pendingExact.toInt()
                val charge = banked + pending
                val max = maxCharge()
                val label = Component.translatable("vessels.hud.brimstone_short", "%.1f".format(charge / 2.0))
                val labelColor = if (pending > 0) 0xFFFFD27A.toInt() else if (charge > 0) 0xFFFF9A3C.toInt() else 0xFF888888.toInt()
                g.drawString(mc.font, label, bx, y + 23, labelColor, true)
                bar(g, bx, y + 33, bw, ((banked + pendingExact).toFloat() / max).coerceIn(0f, 1f), if (pending > 0) 0xFFFFC04D.toInt() else 0xFFFF7A1A.toInt())
                bar(g, bx, y + 40, bw, ClientState.meter.coerceIn(0f, 1f), 0xFFE0243C.toInt())
            }
            VesselType.SPACE -> {
                if (ClientHover.isHovering() || ClientHover.remaining() < 1f) {
                    bar(g, bx, y + 24, bw, ClientHover.remaining(), 0xFFB98CFF.toInt())
                }
            }
            else -> {}
        }
    }

    /** The first Blood Gem in the inventory (the held one if it is in hand). */
    private fun brimstoneGem(mc: Minecraft): net.minecraft.world.item.ItemStack? {
        val player = mc.player ?: return null
        val held = player.mainHandItem
        if (held.`is`(ModItems.BLOOD_GEM.get())) return held
        val inv = player.inventory
        for (i in 0 until inv.containerSize) {
            val stack = inv.getItem(i)
            if (stack.`is`(ModItems.BLOOD_GEM.get())) return stack
        }
        return null
    }

    private fun maxCharge(): Int {
        val player = Minecraft.getInstance().player
        val extra = if (player != null) SkillEffects.value(player, "blood.max_charge").toInt() else 0
        return (runCatching { VesselsConfig.MAX_CHARGE.get() }.getOrDefault(8) + extra).coerceAtLeast(1)
    }

    private fun bar(g: GuiGraphics, x: Int, y: Int, w: Int, frac: Float, color: Int) {
        g.fill(x, y, x + w, y + 3, 0xFF222222.toInt())
        g.fill(x, y, x + (w * frac).toInt(), y + 3, color)
    }

    private fun dim(c: Int): Int {
        val r = (c shr 16 and 0xFF) * 6 / 10
        val gr = (c shr 8 and 0xFF) * 6 / 10
        val b = (c and 0xFF) * 6 / 10
        return 0xFF000000.toInt() or (r shl 16) or (gr shl 8) or b
    }

    /** Used only when the Veil post pipeline isn't running, so the effects are still visible. */
    private fun drawFallbackOverlay(g: GuiGraphics, mc: Minecraft, delta: DeltaTracker) {
        if (VeilFx.working) return
        val strength = ScreenFx.intensity(delta.getGameTimeDeltaPartialTick(false))
        if (strength <= 0.01f) return
        val a = (strength * 90).toInt().coerceIn(0, 140)
        val color = (a shl 24) or ScreenFx.rgb
        val w = g.guiWidth()
        val h = g.guiHeight()
        val e = (minOf(w, h) * 0.12f).toInt()
        g.fill(0, 0, w, e, color); g.fill(0, h - e, w, h, color)
        g.fill(0, e, e, h - e, color); g.fill(w - e, e, w, h - e, color)
    }
}
