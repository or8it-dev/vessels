package net.voiddev.vessels.client.fx

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderType
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import kotlin.math.cos
import kotlin.math.sin

/**
 * Glowing beams (Divine Light pillars, Brimstone bolts) drawn as layered translucent prisms with
 * the vanilla lightning render type, so they are additive-looking and fullbright with or without Veil.
 */
object BeamRenderer {
    class Beam(
        val from: Vec3, val to: Vec3, val radius: Float, val rgb: Int,
        val life: Int, var age: Int = 0, val pulse: Boolean = false,
    )

    private val beams = ArrayList<Beam>()

    fun add(beam: Beam) { beams.add(beam) }

    fun tick() {
        for (beam in beams) beam.age++
        beams.removeAll { it.age >= it.life }
    }

    fun clear() = beams.clear()

    fun register() {
        WorldRenderEvents.LAST.register { onRender(it) }
    }

    private fun onRender(ctx: WorldRenderContext) {
        if (beams.isEmpty()) return
        val mc = Minecraft.getInstance()
        val partial = ctx.tickCounter().getGameTimeDeltaPartialTick(false)
        val cam = ctx.camera().position
        val source = mc.renderBuffers().bufferSource()
        val consumer = source.getBuffer(RenderType.lightning())
        val pose = ctx.matrixStack() ?: return

        pose.pushPose()
        pose.translate(-cam.x, -cam.y, -cam.z)
        for (beam in beams) {
            val t = ((beam.age + partial) / beam.life).coerceIn(0f, 1f)
            // Quick rise, long fade; pulsing beams shimmer.
            var fade = if (t < 0.1f) t / 0.1f else 1f - (t - 0.1f) / 0.9f
            if (beam.pulse) fade *= 0.85f + 0.15f * sin((beam.age + partial) * 1.7f)
            drawBeam(pose, consumer, beam, fade.coerceIn(0f, 1f))
        }
        pose.popPose()
        source.endBatch(RenderType.lightning())
    }

    private fun drawBeam(pose: PoseStack, vc: VertexConsumer, beam: Beam, fade: Float) {
        val r = (beam.rgb shr 16 and 0xFF)
        val g = (beam.rgb shr 8 and 0xFF)
        val b = (beam.rgb and 0xFF)
        // Wide soft glow, then a hot white-ish core.
        prism(pose, vc, beam.from, beam.to, beam.radius * 1.9f, r, g, b, (70 * fade).toInt())
        prism(pose, vc, beam.from, beam.to, beam.radius * 1.25f, r, g, b, (110 * fade).toInt())
        prism(
            pose, vc, beam.from, beam.to, beam.radius * 0.55f,
            Mth.lerp(0.7f, r.toFloat(), 255f).toInt(), Mth.lerp(0.7f, g.toFloat(), 255f).toInt(), Mth.lerp(0.7f, b.toFloat(), 255f).toInt(),
            (235 * fade).toInt()
        )
    }

    private const val SIDES = 10

    /** A prism along from->to. Axis-agnostic, so the same code draws vertical pillars and angled bolts. */
    fun prism(pose: PoseStack, vc: VertexConsumer, from: Vec3, to: Vec3, radius: Float, r: Int, g: Int, b: Int, a: Int, endDiv: Int = 3) {
        if (a <= 0) return
        val axis = to.subtract(from)
        if (axis.lengthSqr() < 1.0e-6) return
        val dir = axis.normalize()
        val helper = if (kotlin.math.abs(dir.y) > 0.99) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)
        val u = dir.cross(helper).normalize()
        val v = dir.cross(u).normalize()
        val m = pose.last().pose()

        for (i in 0 until SIDES) {
            val a0 = Math.PI * 2 * i / SIDES
            val a1 = Math.PI * 2 * (i + 1) / SIDES
            val o0 = u.scale(cos(a0) * radius).add(v.scale(sin(a0) * radius))
            val o1 = u.scale(cos(a1) * radius).add(v.scale(sin(a1) * radius))
            // Alpha is full at the base and fades toward the far end for a light-shaft look.
            quadVertex(vc, m, from.add(o0), r, g, b, a)
            quadVertex(vc, m, to.add(o0), r, g, b, a / endDiv)
            quadVertex(vc, m, to.add(o1), r, g, b, a / endDiv)
            quadVertex(vc, m, from.add(o1), r, g, b, a)
            // Back faces too (the render type culls), so the beam also shows from inside the cylinder.
            quadVertex(vc, m, from.add(o1), r, g, b, a)
            quadVertex(vc, m, to.add(o1), r, g, b, a / endDiv)
            quadVertex(vc, m, to.add(o0), r, g, b, a / endDiv)
            quadVertex(vc, m, from.add(o0), r, g, b, a)
        }
    }

    private fun quadVertex(vc: VertexConsumer, m: org.joml.Matrix4f, p: Vec3, r: Int, g: Int, b: Int, a: Int) {
        vc.addVertex(m, p.x.toFloat(), p.y.toFloat(), p.z.toFloat()).setColor(r, g, b, a)
    }
}
