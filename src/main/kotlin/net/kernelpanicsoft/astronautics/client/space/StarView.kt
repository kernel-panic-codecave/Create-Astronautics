package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Stellar
import net.kernelpanicsoft.astronautics.physics.galaxy.StellarKind
import net.minecraft.client.renderer.ShaderInstance
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Stars near enough to have a face (docs/space.md, Stars' lives): boiling, in small cells on a small star and in a few great ones on a swollen
 * one, whose edge is ragged with them (star.fsh); and a newborn's disk (star_disk.fsh).
 */
object StarView {
	/** Smaller than this (its radius over its distance) a star's a point: its glare alone. */
	const val FACE = 0.002

	/** How far out its glow's drawn (its radii). */
	private const val GLOW = 5.0

	/** Seen wider than this (radius over distance), all the view's drawn, not a square round it. */
	private const val WIDE = 0.7

	/** How warm (K) those are whose colour's drawn deeper than a black body's: they'd look nearly white. */
	private const val DEEP = 5200.0

	/** How fast a small star's face boils, and a disk turns (a second). */
	private const val BOILS = 0.12
	private const val TURNS = 0.0004

	private var STAR: ShaderInstance? = null
	private var DISK_SHADER: ShaderInstance? = null

	/** Loads the shaders with the game's others. */
	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("star"), DefaultVertexFormat.POSITION)) { STAR = it }
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("star_disk"), DefaultVertexFormat.POSITION)) { DISK_SHADER = it }
	}

	/** What a star's face is like: how many cells across, how ragged its edge, how strong its glow. */
	private class Face(val cells: Double, val ragged: Double, val glow: Double)

	/** A star's face, [swollen] times as wide as it was in its prime. */
	private fun face(kind: StellarKind?, swollen: Double): Face = when {
		kind?.remnant == true -> Face(9.0, 0.0, 1.6)
		kind === StellarKind.STRIPPED -> Face(20.0, 0.05, 1.5)
		kind === StellarKind.NEWBORN -> Face(8.0, 0.02, 1.1)
		// (The more swollen, the fewer and bigger.)
		else -> swollen.coerceAtLeast(1.0).pow(-0.35).let { Face(20.0 * it, 0.012 + 0.10 * (1.0 - it), 0.6) }
	}

	/** A black body's colour at [temperature] as light (linear), deeper for a cool one. */
	private fun light(temperature: Double, cool: Boolean): DoubleArray {
		val rgb = Stellar.blackBodyColour(temperature)
		return DoubleArray(3) { (((rgb shr (16 - 8 * it)) and 0xFF) / 255.0).pow(if (cool) 2.2 * 1.7 else 2.2) }
	}

	/** [body] of [play], a star, its [centre] from the camera and [radius] as drawn; its light as much as comes [through] the air, at play time [t]. Whether it's drawn (not so small it's a point). */
	fun draw(play: PlaySystem, body: PlayBody, centre: DoubleArray, radius: Double, modelView: Matrix4f, projection: Matrix4f, through: DoubleArray?, t: Double): Boolean {
		val shader = STAR ?: return false
		val far = sqrt(centre.sumOf { it * it }) / radius
		if (1.0 / far < FACE) return false
		val star = play.system.star
		val companion = if (body.star > 0) star.companions[body.star - 1] else null
		val temperature = companion?.temperature ?: star.temperature
		val swollen = (companion?.radius ?: star.radius) / Stellar.radius(companion?.initialMass ?: star.initialMass)
		val face = face(body.kind, swollen)
		val cool = temperature < DEEP
		val most = through?.max()?.coerceAtLeast(1.0e-6)
		fun set(name: String, of: DoubleArray, last: Double) =
			shader.safeGetUniform("Star$name").set(of[0].toFloat(), of[1].toFloat(), of[2].toFloat(), last.toFloat())
		// (Reddened by the air it comes through; what's left of it still too bright to look at.)
		fun seen(at: Double) = light(at, cool).also { if (through != null) for (k in 0..2) it[k] *= through[k] / most!! }
		val from = DoubleArray(3) { -centre[it] / radius }
		val high = IntArray(4).also { GL11.glGetIntegerv(GL11.GL_VIEWPORT, it) }[3]
		set("From", from, 2.0 / (abs(projection.m11().toDouble()) * high))
		set("Light", seen(temperature), face.glow)
		set("Hot", seen(temperature * 1.25), face.cells)
		set("Cool", seen(temperature * 0.76), face.ragged)
		set("Look", doubleArrayOf((t * BOILS * face.cells / 20.0).mod(4000.0), if (cool) 1.45 else if (face.glow > 1.0) 5.0 else 2.8, GLOW), (if (cool) 0.8 else 0.5) + 18.0 * face.ragged)
		RenderSystem.setShader { shader }
		laid {
			val wide = GLOW / far
			if (wide > WIDE) SurfaceSky.cube(modelView, projection) else SpaceAir.square(from, far, tan(asin(wide)) * 1.02, modelView, projection)
		}
		return true
	}

	/** The disk round [play]'s newborn star, the camera at [cam] (the system's blocks). */
	fun disk(play: PlaySystem, cam: DoubleArray, modelView: Matrix4f, projection: Matrix4f, t: Double) {
		val star = play.system.star
		if (play.disk <= 0.0) return
		val shader = DISK_SHADER ?: return
		val size = play.disk
		val light = light(star.temperature, true)
		shader.safeGetUniform("StarFrom").set((cam[0] / size).toFloat(), (cam[1] / size).toFloat(), (cam[2] / size).toFloat(), maxOf(0.03, 3.0 * play.stars[0].radius / size).toFloat())
		shader.safeGetUniform("StarLight").set(light[0].toFloat(), light[1].toFloat(), light[2].toFloat(), (t * TURNS).mod(1000.0).toFloat())
		RenderSystem.setShader { shader }
		laid { SurfaceSky.cube(modelView, projection) }
	}

	/** [draw], its light laid over what's behind it as much as it covers it. */
	private fun laid(draw: () -> Unit) {
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE)
		draw()
		RenderSystem.defaultBlendFunc()
		RenderSystem.enableDepthTest()
	}
}
