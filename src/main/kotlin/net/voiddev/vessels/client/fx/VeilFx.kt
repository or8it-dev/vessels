package net.voiddev.vessels.client.fx

import foundry.veil.api.client.render.VeilRenderSystem
import foundry.veil.api.client.render.light.data.PointLightData
import foundry.veil.platform.VeilEventPlatform
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.voiddev.vessels.Vessels
import net.voiddev.vessels.registry.rl

/**
 * Every Veil call in the mod lives in this one file, and every call is wrapped, so a Veil API change
 * breaks (at worst) the shader/lights and never the mod: the HUD falls back to a plain vignette
 * (see [working]). If the build fails on an import here, only this file needs adjusting.
 */
object VeilFx {
    private val PIPELINE: ResourceLocation = rl("screen_fx")
    private val SHADER: ResourceLocation = rl("post/screen_fx")

    /** False until the pipeline has been added successfully; the HUD fallback overlay keys off this. */
    var working = false
        private set
    private var pipelineActive = false
    private var failed = false

    fun init() {
        runCatching {
            // Veil fires this right before it runs post pipelines: push our uniforms into the shader.
            VeilEventPlatform.INSTANCE.preVeilPostProcessing { _, _, context ->
                val shader = context.getShader(SHADER) ?: return@preVeilPostProcessing
                shader.bind()
                shader.getUniform("Intensity")?.setFloat(ScreenFx.intensity)
                shader.getUniform("Mode")?.setInt(ScreenFx.mode)
                val rgb = ScreenFx.rgb
                shader.getUniform("Tint")?.setVector(
                    (rgb shr 16 and 0xFF) / 255f, (rgb shr 8 and 0xFF) / 255f, (rgb and 0xFF) / 255f
                )
            }
        }.onFailure { fail("post-processing hook", it) }
    }

    /** Enables/disables the pipeline so a fully faded effect costs no fullscreen pass at all. */
    fun updatePipeline() {
        if (failed) return
        val want = ScreenFx.intensity > 0f
        if (want == pipelineActive) return
        runCatching {
            val manager = VeilRenderSystem.renderer().postProcessingManager
            if (want) manager.add(PIPELINE) else manager.remove(PIPELINE)
            pipelineActive = want
            working = true
        }.onFailure { fail("post pipeline", it) }
    }

    fun clear() {
        ScreenFx.clear()
        updatePipeline()
        lights.forEach { it.free() }
        lights.clear()
    }

    // ---- point lights --------------------------------------------------------------------------------------

    /** A dynamic light that follows an effect. Create, [move] it each tick, [free] it at the end. */
    class Light internal constructor(private var handle: Any?) {
        private var data: PointLightData? = null

        fun move(pos: Vec3, radius: Float, brightness: Float) {
            if (failed) return
            runCatching {
                val h = handle as? foundry.veil.api.client.render.light.renderer.LightRenderHandle<*> ?: return
                val d = h.lightData as? PointLightData ?: return
                d.setPosition(pos.x, pos.y, pos.z).setRadius(radius).setBrightness(brightness)
                h.markDirty()
                data = d
            }.onFailure { fail("light update", it) }
        }

        fun free() {
            runCatching { (handle as? foundry.veil.api.client.render.light.renderer.LightRenderHandle<*>)?.free() }
            handle = null
        }
    }

    private val lights = ArrayList<Light>()

    fun light(pos: Vec3, rgb: Int, radius: Float, brightness: Float): Light? {
        if (failed) return null
        return runCatching {
            val data = PointLightData()
                .setColor((rgb shr 16 and 0xFF) / 255f, (rgb shr 8 and 0xFF) / 255f, (rgb and 0xFF) / 255f)
                .setPosition(pos.x, pos.y, pos.z)
                .setRadius(radius)
                .setBrightness(brightness)
            val handle = VeilRenderSystem.renderer().lightRenderer.addLight(data)
            Light(handle).also { lights.add(it) }
        }.onFailure { fail("point light", it) }.getOrNull()
    }

    fun release(light: Light?) {
        if (light == null) return
        light.free()
        lights.remove(light)
    }

    private fun fail(what: String, t: Throwable) {
        if (!failed) Vessels.LOGGER.warn("Veil {} failed; using the plain fallback instead. Cause: {}", what, t.toString())
        failed = true
        working = false
    }
}
