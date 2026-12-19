package net.voiddev.vessels.client.fx

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.particle.Particle
import net.minecraft.client.particle.ParticleProvider
import net.minecraft.client.particle.ParticleRenderType
import net.minecraft.client.particle.SpriteSet
import net.minecraft.client.particle.TextureSheetParticle
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.client.renderer.texture.TextureManager
import net.minecraft.core.particles.SimpleParticleType

/** Additive, fullbright particles: overlapping sparks add up to a bright core instead of muddy alpha. */
object AdditiveRenderType : ParticleRenderType {
    override fun begin(tesselator: Tesselator, textureManager: TextureManager): BufferBuilder {
        RenderSystem.depthMask(false)
        RenderSystem.enableBlend()
        RenderSystem.blendFunc(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA, com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE)
        RenderSystem.setShader(GameRenderer::getParticleShader)
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES)
        return tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE)
    }

    override fun toString(): String = "vessels:additive"
}

class GlowParticle(
    level: ClientLevel, x: Double, y: Double, z: Double,
    vx: Double, vy: Double, vz: Double,
    private val sprites: SpriteSet,
    r: Float, g: Float, b: Float,
    startSize: Float, life: Int, grav: Float, private val drag: Float,
) : TextureSheetParticle(level, x, y, z) {
    private val baseSize = startSize

    init {
        xd = vx; yd = vy; zd = vz
        rCol = r; gCol = g; bCol = b
        quadSize = startSize
        lifetime = life
        gravity = grav
        hasPhysics = false
        friction = drag
        setSpriteFromAge(sprites)
    }

    override fun getRenderType(): ParticleRenderType = ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT

    override fun getLightColor(partialTick: Float): Int = 0xF000F0

    override fun tick() {
        super.tick()
        if (removed) return
        setSpriteFromAge(sprites)
        val t = age.toFloat() / lifetime
        // Vanilla style: crisp and opaque, shrinking away instead of fading.
        alpha = 1f
        quadSize = baseSize * (1f - 0.7f * t * t)
    }
}

/** One provider class for every vessel particle; they differ only in tint, size, life and motion. */
class GlowProvider(
    private val sprites: SpriteSet,
    private val rgb: Int,
    private val size: Float,
    private val life: Int,
    private val gravity: Float = 0f,
    private val drag: Float = 0.96f,
) : ParticleProvider<SimpleParticleType> {
    override fun createParticle(
        type: SimpleParticleType, level: ClientLevel,
        x: Double, y: Double, z: Double, vx: Double, vy: Double, vz: Double,
    ): Particle {
        val jitter = 0.8f + level.random.nextFloat() * 0.4f
        val shade = 0.85f + level.random.nextFloat() * 0.15f
        return GlowParticle(
            level, x, y, z, vx, vy, vz, sprites,
            (rgb shr 16 and 0xFF) / 255f * shade, (rgb shr 8 and 0xFF) / 255f * shade, (rgb and 0xFF) / 255f * shade,
            size * jitter, (life * jitter).toInt().coerceAtLeast(4), gravity, drag,
        )
    }
}
