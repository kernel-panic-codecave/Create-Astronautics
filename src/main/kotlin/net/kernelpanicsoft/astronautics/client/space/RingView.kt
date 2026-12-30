package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Rings
import net.kernelpanicsoft.astronautics.space.PlanetRings
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.ShaderInstance
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import kotlin.math.abs

/**
 * Giants' rings (space.PlanetRings) from far off: a flat disc in bands and gaps (ring.fsh), lit by the star, the giant's shadow on it.
 * Near the camera it thins away to a little dust, its rocks there instead (DebrisView).
 */
object RingView {
	/** How bright they're taken: bright ones, and those hardly there. */
	private const val EXPOSURE = 5.0

	/** From how far off (true blocks) the disc's there at all, and wholly. */
	private const val FROM = 1500.0
	private const val WHOLE = 120_000.0

	/** The least off their plane the camera's taken to be (true blocks): in it, they're a thin line, not nothing. */
	private const val LEAST = 40.0

	private var SHADER: ShaderInstance? = null

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("ring"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	private const val KEPT = 8
	private val profiles = object : LinkedHashMap<Rings, Int>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Rings, Int>): Boolean {
			if (size <= KEPT) return false
			RenderSystem.deleteTexture(eldest.value)
			return true
		}
	}

	/** [rings]' colour and depth from their inner edge to their outer, as a texture. */
	fun profile(rings: Rings): Int = profiles.getOrPut(rings) {
		val depths = rings.profile()
		// (Ice nearly white where it's thick, dustier where it's thin; rock a brown grey.)
		val thick = if (rings.icy) doubleArrayOf(1.0, 0.90, 0.74) else doubleArrayOf(0.62, 0.52, 0.42)
		val thin = if (rings.icy) doubleArrayOf(0.62, 0.56, 0.48) else doubleArrayOf(0.36, 0.31, 0.27)
		Giants.texture(FloatArray(4 * Rings.MANY) { n ->
			val depth = depths[n / 4]
			val much = (depth / 1.2).coerceIn(0.0, 1.0)
			if (n % 4 == 3) depth else (thin[n % 4] + (thick[n % 4] - thin[n % 4]) * much).toFloat()
		}, Rings.MANY, 1, GL12.GL_CLAMP_TO_EDGE)
	}

	/** [body] of [system]'s rings, the camera [from] its middle (its radii, the system's axes), lit from [sun]. */
	fun draw(system: PlaySystem, body: PlayBody, from: DoubleArray, sun: DoubleArray, modelView: Matrix4f, projection: Matrix4f) {
		val shader = SHADER ?: return
		val rings = PlanetRings.of(system, body) ?: return
		val radius = SphereFrames.trueRadius(body)
		val eye = rings.own(from)
		val star = rings.own(sun)
		if (abs(eye[1]) * radius < LEAST) eye[1] = (if (eye[1] < 0.0) -LEAST else LEAST) / radius
		shader.safeGetUniform("RingFrom").set(eye[0].toFloat(), eye[1].toFloat(), eye[2].toFloat(), rings.inner.toFloat())
		shader.safeGetUniform("RingSun").set(star[0].toFloat(), star[1].toFloat(), star[2].toFloat(), rings.outer.toFloat())
		shader.safeGetUniform("RingLook").set((2.0 / (abs(projection.m11().toDouble()) * Minecraft.getInstance().window.height)).toFloat(), (FROM / radius).toFloat(), (WHOLE / radius).toFloat(), EXPOSURE.toFloat())
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, profile(rings))
		RenderSystem.depthMask(false)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.SRC_ALPHA, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE)
		SurfaceSky.cube(turned(modelView, rings), projection)
		RenderSystem.defaultBlendFunc()
	}

	/** [modelView] from [rings]' own axes. */
	fun turned(modelView: Matrix4f, rings: Rings): Matrix4f {
		val x = rings.across; val y = rings.pole; val z = rings.along
		return Matrix4f(modelView).mul(Matrix4f(
			x[0].toFloat(), x[1].toFloat(), x[2].toFloat(), 0f,
			y[0].toFloat(), y[1].toFloat(), y[2].toFloat(), 0f,
			-z[0].toFloat(), -z[1].toFloat(), -z[2].toFloat(), 0f,
			0f, 0f, 0f, 1f))
	}
}
