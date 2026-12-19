package net.voiddev.vessels.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.voiddev.vessels.item.DeityWeaponItem
import net.voiddev.vessels.power.WeaponAbilities

/** Bottom-left panel (the mirror of the vessel HUD): shown while you hold a deity weapon. */
object WeaponHud {
    private const val W = 132

    fun render(g: GuiGraphics) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        if (mc.options.hideGui) return
        val weapon = player.mainHandItem.item as? DeityWeaponItem ?: return
        val type = weapon.vessel
        val list = WeaponAbilities.forVessel(type)
        val passive = WeaponAbilities.passives[type]
        val rows = list.size
        val h = 18 + 12 + rows * 17 + 4
        val x = 8
        val y = g.guiHeight() - h - 8
        val color = 0xFF000000.toInt() or type.rgb

        g.fill(x, y, x + W, y + h, 0x90000000.toInt())
        g.fill(x + W - 2, y, x + W, y + h, color)
        g.drawString(mc.font, player.mainHandItem.hoverName, x + 6, y + 4, color, true)
        if (passive != null) g.drawString(mc.font, passive.name, x + 6, y + 15, 0xFFAAAAAA.toInt(), false)

        for ((i, a) in list.withIndex()) {
            val ry = y + 28 + i * 17
            val index = WeaponAbilities.all.indexOf(a)
            val left = ClientState.weaponLeft(index)
            val total = ClientState.weaponTotal(index).coerceAtLeast(1)
            val key = Keybinds.WEAPON[i].translatedKeyMessage
            g.drawString(mc.font, a.name, x + 6, ry, if (left > 0) 0xFF888888.toInt() else 0xFFFFFFFF.toInt(), false)
            val kw = mc.font.width(key)
            g.drawString(mc.font, key, x + W - 8 - kw, ry, 0xFFFFD27A.toInt(), false)
            val bx = x + 6
            val bw = W - 14
            g.fill(bx, ry + 10, bx + bw, ry + 12, 0xFF222222.toInt())
            val frac = if (left > 0) 1f - left.toFloat() / total else 1f
            g.fill(bx, ry + 10, bx + (bw * frac).toInt(), ry + 12, if (left > 0) 0xFF666666.toInt() else color)
        }
    }
}