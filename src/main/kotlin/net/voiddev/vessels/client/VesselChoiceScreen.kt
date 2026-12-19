package net.voiddev.vessels.client

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.ChoosePayload

/** Shown once to a new player: pick which deity's vessel you will be. Cannot be closed without choosing. */
class VesselChoiceScreen : Screen(Component.literal("Choose your Vessel")) {
    private val blurbs = mapOf(
        VesselType.OCEANS to "Water dashes, deep breath and healing tides.",
        VesselType.FLAME to "Fire breath, fireballs and a burning aura.",
        VesselType.EARTH to "Stone walls, ore fortune and spikes.",
        VesselType.SPACE to "Hover, bend gravity and blink.",
        VesselType.BLOOD to "Brimstone, lifesteal and the hunt.",
        VesselType.LIGHT to "Divine beams, wings and sunlight.",
    )
    private var picked: VesselType? = null

    override fun isPauseScreen(): Boolean = false
    override fun shouldCloseOnEsc(): Boolean = false

    override fun init() {
        val bw = 150
        val bh = 20
        val gap = 6
        val cols = 2
        val startX = width / 2 - (bw * cols + gap) / 2
        val startY = height / 2 - 52
        for ((i, t) in VesselType.entries.withIndex()) {
            val x = startX + (i % cols) * (bw + gap)
            val y = startY + (i / cols) * (bh + 28)
            addRenderableWidget(
                Button.builder(Component.translatable(t.translationKey).withStyle { it.withColor(t.rgb).withBold(true) }) { choose(t) }
                    .bounds(x, y, bw, bh).build()
            )
        }
    }

    private fun choose(t: VesselType) {
        if (picked != null) return
        picked = t
        ClientPlayNetworking.send(ChoosePayload(t.id))
        onClose()
    }

    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, partial: Float) {
        g.fill(0, 0, width, height, 0xD0101018.toInt())
    }

    override fun render(g: GuiGraphics, mx: Int, my: Int, partial: Float) {
        super.render(g, mx, my, partial)
        g.drawCenteredString(font, "Choose your Vessel", width / 2, height / 2 - 92, 0xFFFFFFFF.toInt())
        g.drawCenteredString(font, "This is your deity's power for now. Pick carefully.", width / 2, height / 2 - 78, 0xFFAAAAAA.toInt())
        val bw = 150
        val startX = width / 2 - (bw * 2 + 6) / 2
        for ((i, t) in VesselType.entries.withIndex()) {
            val x = startX + (i % 2) * (bw + 6)
            val y = height / 2 - 52 + (i / 2) * 48 + 23
            val text = blurbs[t] ?: ""
            g.drawString(font, font.plainSubstrByWidth(text, bw), x, y, 0xFF999999.toInt(), false)
        }
    }
}
