package net.kernelpanicsoft.astronautics.client.galaxy

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.SpaceAir
import net.kernelpanicsoft.astronautics.client.space.SurfaceSky
import net.kernelpanicsoft.astronautics.physics.galaxy.Death
import net.kernelpanicsoft.astronautics.physics.galaxy.DeathSort
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyVolume
import net.minecraft.client.renderer.ShaderInstance
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The clouds dead stars leave (physics-core's Deaths; docs/space.md, Stars' lives), looked through by a shader (nova.fsh): in the sky, those far
 * off part of [GalaxyGas]'s picture of it ([into]), those near drawn as they are ([near]); and all of them on the map. In the sky each is as its light
 * shows it: as old as it was that many years ago as it's light years off.
 */
object Novas {
	/** One nearer than this many of its reach is drawn as it is: it'd be seen to jump as the sky's made again. */
	private const val NEAR = 3.0

	/** Smaller than this (its reach over its distance) it isn't drawn: as wide as a pixel or two. */
	private const val LEAST = 0.0015

	/** How many looks are taken through one: at least, and more of a big one. */
	private const val LOOKS = 18.0
	private const val MORE = 46.0

	/** How long (years) a blast's cloud's lit from within, and full of what the star was made of. */
	private const val YOUNG = 2500.0

	/** How long (years) its fireball takes to thin out and cool. */
	private const val HOT = 3.0

	/** How bright its old front is beside that; and one from in it. */
	private const val OLD = 0.55
	private const val WITHIN = 0.7

	private var SHADER: ShaderInstance? = null

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("nova"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** A cloud as it's seen: [since] its star's death, [from] its middle to the eye (its reaches), and how much of its light comes through the dust. */
	class Cloud(val death: Death, val since: Double, val from: DoubleArray, val through: DoubleArray) {
		val far = sqrt(from.sumOf { it * it })
		val near get() = far < NEAR
	}

	/** The clouds seen from [at] (light years) in [galaxy], the farthest first; by [light]'s own time, or (the map's) as they are. */
	fun seen(galaxy: Galaxy, at: DoubleArray, light: Boolean): List<Cloud> = galaxy.deaths.all.mapNotNull { death ->
		val away = distance(death.place, at)
		val since = galaxy.years - death.years - (if (light) away else 0.0)
		if (since <= 0.0 || death.faded(since) >= 1.0) return@mapNotNull null
		val reach = death.reach(since)
		if (reach / away < LEAST) return@mapNotNull null
		Cloud(death, since, DoubleArray(3) { (at[it] - death.place[it]) / reach }, if (light) through(galaxy, at, death) else CLEAR)
	}.sortedByDescending { it.far }

	private val CLEAR = doubleArrayOf(1.0, 1.0, 1.0)
	private val throughs = HashMap<Death, Pair<DoubleArray, DoubleArray>>()

	/** How much of each colour comes from [death]'s place to [at] (light years) through [galaxy]'s dust: none near the eye, as the sky has it. */
	fun through(galaxy: Galaxy, at: DoubleArray, death: Death): DoubleArray {
		throughs[death]?.takeIf { distance(it.first, at) < 1.0 }?.let { return it.second }
		if (throughs.size > 5000) throughs.clear()
		val a = DoubleArray(3) { at[it] / galaxy.radius }
		val b = DoubleArray(3) { death.place[it] / galaxy.radius }
		val long = distance(a, b)
		var gas = 0.0
		for (k in 0 until LOOKED) {
			val f = (k + 0.5) / LOOKED
			val clear = (f * long / BUBBLE).coerceIn(0.0, 1.0)
			gas += clear * galaxy.shape.gas(a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f) * long / LOOKED
		}
		return DoubleArray(3) { exp(-GalaxyVolume.DUST * THIN * REDDENS[it] * gas) }.also { throughs[death] = at.copyOf() to it }
	}

	private const val LOOKED = 32
	private const val BUBBLE = 0.07

	/** How thick the dust is before them, beside what's before the galaxy's glow: they're seen by the ways between its clouds. */
	private const val THIN = 0.6

	/** As galaxy.glsl's. */
	private val REDDENS = doubleArrayOf(0.75, 1.0, 1.32)

	/** [clouds] laid over what's drawn to now, [shine] as bright as they are; [toward] and [wide] (radians): only those that near that way. */
	fun into(clouds: List<Cloud>, modelView: Matrix4f, projection: Matrix4f, shine: Double = 1.0, toward: Vector3f? = null, wide: Double = 0.0, own: Boolean = false) {
		val shader = SHADER ?: return
		val grain = GalaxyGas.noise.takeIf { it != 0 } ?: return
		if (clouds.isEmpty()) return
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.depthMask(false)
		RenderSystem.enableBlend()
		// (To a picture of their [own], how much they cover's kept too.)
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
			if (own) GlStateManager.SourceFactor.ONE else GlStateManager.SourceFactor.ZERO, if (own) GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA else GlStateManager.DestFactor.ONE)
		for (cloud in clouds) {
			val big = if (cloud.far > REACH) asin(REACH / cloud.far) else PI
			if (toward != null && big < PI) {
				val cos = -(cloud.from[0] * toward.x + cloud.from[1] * toward.y + cloud.from[2] * toward.z) / cloud.far
				if (acos(cos.coerceIn(-1.0, 1.0)) > big + wide) continue
			}
			val faded = cloud.death.faded(cloud.since)
			val shed = cloud.death.sort === DeathSort.SHED
			val young = if (shed) 0.0 else exp(-cloud.since / YOUNG)
			val within = WITHIN + (1.0 - WITHIN) * ((cloud.far - 0.5) / 1.5).coerceIn(0.0, 1.0)
			val bright = shine * (1.0 - faded).pow(0.8) * (if (shed) 1.0 else young + (1.0 - young) * OLD) * within
			val looks = LOOKS + MORE * sqrt((1.0 / cloud.far).coerceAtMost(1.0))
			shader.safeGetUniform("NovaFrom").set(cloud.from[0].toFloat(), cloud.from[1].toFloat(), cloud.from[2].toFloat(), looks.toInt().toFloat())
			shader.safeGetUniform("NovaHow").set(if (shed) 1f else 0f, young.toFloat(), bright.toFloat(), ((cloud.death.seed ushr 40) / 16777216.0).toFloat())
			shader.safeGetUniform("NovaSeen").set(cloud.through[0].toFloat(), cloud.through[1].toFloat(), cloud.through[2].toFloat(), if (shed) 0f else exp(-cloud.since / HOT).toFloat())
			RenderSystem.setShader { shader }
			RenderSystem.setShaderTexture(0, grain)
			if (big > 0.6) SurfaceSky.cube(modelView, projection) else SpaceAir.square(cloud.from, cloud.far, tan(big) * 1.02, modelView, projection)
		}
		RenderSystem.defaultBlendFunc()
	}

	/** How far out a cloud's looked at (its reaches), as nova.fsh. */
	private const val REACH = 1.12 * 1.14

	private fun distance(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
}
