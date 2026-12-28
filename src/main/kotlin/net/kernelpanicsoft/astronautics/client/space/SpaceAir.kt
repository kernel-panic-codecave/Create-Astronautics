package net.kernelpanicsoft.astronautics.client.space

import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.physics.galaxy.Body
import net.minecraft.client.Minecraft
import net.minecraft.core.RegistryAccess
import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Atmosphere
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.world.PlanetStyles
import net.minecraft.client.renderer.ShaderInstance
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import java.util.concurrent.CompletableFuture
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Planets' air seen from over them (air.fsh): the rim round a globe, the haze over its ground, and its day's edge gone
 * soft; the same [Atmosphere] its surface's sky is ([SurfaceSky]), so either side of its boundary's alike. Over globes in
 * space ([over]), and over a surface's own ground from high up ([overGround]).
 */
object SpaceAir {
	/** How bright the air's taken from space: less than from under it, its ground as bright as it is. */
	const val EXPOSURE = 7.0

	/** The most air a planet's reckoned with (Earth's, 1): thicker would only be dark. */
	private const val THICKEST = 2.0

	/** How many planets' air is kept. */
	private const val KEPT = 32

	/** A planet seen bigger than this (its radius over its distance): all the view's drawn, not a square round it. */
	private const val WIDE = 0.5

	private var SHADER: ShaderInstance? = null

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("air"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** A planet's air ([air]; none: airless), and its table of what light comes through it, being made, then a texture. */
	private class Air(val air: Atmosphere?) {
		var table: CompletableFuture<FloatArray>? = null
		var texture = 0
	}

	private val airs = object : LinkedHashMap<String, Air>(16, 0.75f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Air>): Boolean {
			if (size <= KEPT) return false
			if (eldest.value.texture != 0) RenderSystem.deleteTexture(eldest.value.texture)
			return true
		}
	}

	/** The world's styles by class, as they're asked for, and the registries they're from. */
	private class Styles(val from: RegistryAccess) {
		val byClass = ConcurrentHashMap<PlanetClass, Optional<PlanetStyles.Style>>()
	}

	@Volatile private var styles: Styles? = null

	/** [planet]'s class's style in this world; null if it has none, or there's no world. */
	fun style(planet: Body): PlanetStyles.Style? {
		val registries = Minecraft.getInstance().level?.registryAccess() ?: return null
		val known = styles?.takeIf { it.from === registries } ?: Styles(registries).also { styles = it }
		return known.byClass.computeIfAbsent(planet.planetClass) { Optional.ofNullable(PlanetStyles.of(registries, it)?.value()) }.orElse(null)
	}

	private fun airOf(star: Long, body: PlayBody): Air {
		val pressure = body.body?.takeIf { !it.build.giant }?.planetClass?.pressure ?: 0.0
		val radius = SphereFrames.trueRadius(body)
		val look = body.body?.let(::style)?.air ?: PlanetStyles.Air()
		return airs.getOrPut("$star ${body.path} $radius $pressure ${look.haze} ${look.colour} ${look.dust}") {
			Air(if (pressure <= 0.0) null else Atmosphere(radius, PlanetGravity.BOUNDARY_SHARE * radius / PlanetGravity.SCALE_HEIGHTS, minOf(pressure, THICKEST),
				look.haze ?: minOf(pressure, THICKEST), look.dust, look.colour))
		}
	}

	/** Star [star]'s [body]'s air; none if it has none, or no ground for it to lie on. */
	fun of(star: Long, body: PlayBody): Atmosphere? = airOf(star, body).air

	/**
	 * Over [body]'s globe, just drawn: the camera [from] its middle (its radii) and its star's way [sun], along the axes
	 * [modelView] turns from.
	 */
	fun over(star: Long, body: PlayBody, from: DoubleArray, sun: DoubleArray, modelView: Matrix4f, projection: Matrix4f) =
		draw(airOf(star, body), from, sun, 1.0, false, modelView, projection)

	/** Over the ground of [planet]'s own surface, from [height] over its sea, [much] of it (0 to 1); [sun] its star's way there (east, up, south). */
	fun overGround(planet: PlanetGravity.Planet, height: Double, sun: FloatArray, much: Double, modelView: Matrix4f, projection: Matrix4f) {
		draw(airOf(planet.star, planet.body), doubleArrayOf(0.0, 1.0 + height / planet.radius, 0.0), DoubleArray(3) { sun[it].toDouble() }, much, true, modelView, projection)
		// (The world's blocks and ships are drawn next, as the state's left: without these, far faces over near ones.)
		RenderSystem.enableCull()
		RenderSystem.disableBlend()
		RenderSystem.depthMask(true)
	}

	private fun draw(of: Air, from: DoubleArray, sun: DoubleArray, much: Double, ground: Boolean, modelView: Matrix4f, projection: Matrix4f) {
		val shader = SHADER ?: return
		val air = of.air ?: return
		if (of.texture == 0) {
			val table = of.table ?: GalaxyWorld.async { air.passes() }.also { of.table = it }
			if (!table.isDone) return
			of.texture = SurfaceSky.table(0, table.join(), Atmosphere.PASS_A, Atmosphere.PASS_H, 3)
			of.table = null
		}
		shader.safeGetUniform("AirFrom").set(from[0].toFloat(), from[1].toFloat(), from[2].toFloat(), much.toFloat())
		shader.safeGetUniform("AirSun").set(sun[0].toFloat(), sun[1].toFloat(), sun[2].toFloat(), EXPOSURE.toFloat())
		shader.safeGetUniform("AirDepth").set(air.air[0].toFloat(), air.air[1].toFloat(), air.air[2].toFloat(), (air.scale / air.radius).toFloat())
		shader.safeGetUniform("AirHaze").set(air.given[0].toFloat(), air.given[1].toFloat(), air.given[2].toFloat(), air.haze.toFloat())
		shader.safeGetUniform("AirOnward").set(air.onward[0].toFloat(), air.onward[1].toFloat(), air.onward[2].toFloat())
		shader.safeGetUniform("AirOzone").set(air.ozone[0].toFloat(), air.ozone[1].toFloat(), air.ozone[2].toFloat(), if (ground) 1f else 0f)
		RenderSystem.setShader { shader }
		RenderSystem.setShaderTexture(0, of.texture)
		RenderSystem.depthMask(false)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.SRC_ALPHA, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE)
		val far = sqrt(from.sumOf { it * it })
		val top = air.top / air.radius
		if (top / far > WIDE) SurfaceSky.cube(modelView, projection) else square(from, far, tan(asin(top / far)) * 1.02, modelView, projection)
		RenderSystem.defaultBlendFunc()
		RenderSystem.enableDepthTest()
	}

	/** A square facing the camera, toward the middle of a globe it's [from], [half] as big each way as it's far. */
	internal fun square(from: DoubleArray, far: Double, half: Double, modelView: Matrix4f, projection: Matrix4f) {
		val n = DoubleArray(3) { -from[it] / far }
		val a = if (abs(n[1]) < 0.9) doubleArrayOf(-n[2], 0.0, n[0]) else doubleArrayOf(0.0, n[2], -n[1])
		val l = sqrt(a.sumOf { it * it })
		for (k in 0..2) a[k] /= l
		val b = doubleArrayOf(n[1] * a[2] - n[2] * a[1], n[2] * a[0] - n[0] * a[2], n[0] * a[1] - n[1] * a[0])
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION)
		for ((u, v) in listOf(-half to -half, half to -half, half to half, -half to half)) {
			fun at(k: Int) = ((n[k] + a[k] * u + b[k] * v) * SQUARE).toFloat()
			builder.addVertex(at(0), at(1), at(2))
		}
		SurfaceSky.drawn(builder, modelView, projection)
	}

	/** How far off [square]s are drawn (inside the sky's far plane). */
	private const val SQUARE = 80.0
}
