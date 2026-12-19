package net.voiddev.vessels.client

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.voiddev.vessels.network.AbilityPayload
import net.voiddev.vessels.power.SecondaryAbilities
import org.lwjgl.glfw.GLFW
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Hold the wheel key, move the mouse towards an ability, release the key to pick it.
 * Escape cancels. The pick is stored on the server (index into the unlocked list).
 */
class SecondaryWheelScreen(private val list: List<SecondaryAbilities.Ability>) : Screen(Component.empty()) {
    private var hovered: Int =
        list.indexOfFirst { it.id == ClientState.selectedSec }.coerceAtLeast(0)
    private var age = 0

    override fun isPauseScreen(): Boolean = false

    // No blur, just a light dim.
    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(0, 0, width, height, 0x66000000)
    }

    private fun keyDown(): Boolean {
        val key = KeyBindingHelper.getBoundKeyOf(Keybinds.CYCLE)
        val win = Minecraft.getInstance().window.window
        return if (key.type == InputConstants.Type.MOUSE) GLFW.glfwGetMouseButton(win, key.value) == GLFW.GLFW_PRESS
        else InputConstants.isKeyDown(win, key.value)
    }

    override fun tick() {
        age++
        if (age > 1 && !keyDown()) {
            val a = list.getOrNull(hovered)
            if (a != null) {
                ClientState.selectedSec = a.id
                ClientPlayNetworking.send(AbilityPayload(10 + hovered))
            }
            onClose()
        }
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(g, mouseX, mouseY, partialTick)
        val cx = width / 2
        val cy = height / 2
        val n = list.size
        val dx = (mouseX - cx).toDouble()
        val dy = (mouseY - cy).toDouble()
        if (sqrt(dx * dx + dy * dy) > 14.0) {
            // Segment 0 is at the top, then clockwise.
            val ang = (atan2(dy, dx) + PI / 2 + 2 * PI) % (2 * PI)
            hovered = (Math.round(ang / (2 * PI) * n).toInt()) % n
        }
        val color = 0xFF000000.toInt() or (ClientState.vessel?.rgb ?: 0xFFFFFF)
        val radius = if (n <= 2) 50 else 70
        for ((i, a) in list.withIndex()) {
            val ang = -PI / 2 + i * 2 * PI / n
            val px = cx + (cos(ang) * radius).toInt()
            val py = cy + (sin(ang) * radius).toInt()
            val w = font.width(a.name) / 2 + 8
            val on = i == hovered
            g.fill(px - w, py - 11, px + w, py + 11, if (on) 0xE0000000.toInt() else 0x90000000.toInt())
            g.renderOutline(px - w, py - 11, w * 2, 22, if (on) color else 0xFF555555.toInt())
            g.drawCenteredString(font, a.name, px, py - 4, if (on) 0xFFFFFFFF.toInt() else 0xFFAAAAAA.toInt())
        }
        // Pointer from the centre towards the hovered entry; it stops short of the entry's box instead of drawing into it.
        val ha = -PI / 2 + hovered * 2 * PI / n
        val hw = font.width(list[hovered].name) / 2 + 8
        val hx = cx + (cos(ha) * radius).toInt()
        val hy = cy + (sin(ha) * radius).toInt()
        var d = 14
        while (d < radius + 14) {
            val dx2 = cx + (cos(ha) * d).toInt()
            val dy2 = cy + (sin(ha) * d).toInt()
            val inside = dx2 >= hx - hw - 4 && dx2 <= hx + hw + 4 && dy2 >= hy - 15 && dy2 <= hy + 15
            if (inside) break
            g.fill(dx2 - 1, dy2 - 1, dx2 + 1, dy2 + 1, color)
            d += 4
        }
        list.getOrNull(hovered)?.let {
            g.drawCenteredString(font, it.name, cx, cy + radius + 26, color)
            g.drawCenteredString(font, it.desc, cx, cy + radius + 38, 0xFFCCCCCC.toInt())
        }
    }
}
