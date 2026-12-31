package net.kernelpanicsoft.astronautics.client.space

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.blaze3d.vertex.VertexFormat
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.physics.galaxy.BeltFields
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.space.Belts
import net.kernelpanicsoft.astronautics.space.NaturalWormholes
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.Util
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.ShaderInstance
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import org.joml.Matrix4f
import java.util.concurrent.CompletableFuture
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Belts of asteroids (space.Belts) from far off, drawn behind a system's bodies: the nearest fields of rocks a glint each, and all of a
 * belt together a very faint band of light along its star's planets' plane. In a field, its rocks are DebrisView's.
 */
object BeltView {
	/** How far off fields are seen, by how far from the star you are, and the most of them. */
	private const val SEEN = 0.015
	private const val MOST = 160

	/** How far you go, by [SEEN], before they're looked for again; and how long (seconds) they're gone by at the most. */
	private const val AGAIN = 0.15
	private const val STALE = 60.0

	/** How bright the band gets, seen through all of a belt. */
	private const val BAND = 0.13

	/** How much of that one of a world broken up has, and how much thicker it looks. */
	private const val FLUNG = 0.3
	private const val WIDER = 4.0

	private class Fields(val at: DoubleArray, val t: Double, val near: List<Conic>)

	/** What's kept of a belt: its fields near you. */
	private class Kept {
		var fields: Fields? = null
		var finding: CompletableFuture<Fields>? = null
	}

	private val kept = HashMap<BeltFields, Kept>()

	/** How many glints were last drawn (tests). */
	var glints = 0
		private set

	/** [play]'s belts from [cam] (the system's blocks; [modelView] its turn from the system's axes) at play time [t], [sky] off. */
	fun draw(play: PlaySystem, cam: DoubleArray, modelView: Matrix4f, projection: Matrix4f, t: Double, sky: Double) {
		glints = 0
		val belts = Belts.of(play.system.galaxy, play.system.star.id)
		if (kept.size > 8) kept.clear()
		if (belts.isEmpty()) return
		RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE)
		for (belt in belts) {
			band(belt, cam, modelView, projection)
			glints(belt, kept.getOrPut(belt, ::Kept), cam, modelView, projection, t, sky)
		}
		RenderSystem.defaultBlendFunc()
	}

	private fun away(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
	private fun length(a: DoubleArray) = sqrt(a.sumOf { it * it })

	private fun glints(belt: BeltFields, kept: Kept, cam: DoubleArray, modelView: Matrix4f, projection: Matrix4f, t: Double, sky: Double) {
		val reach = SEEN * length(cam)
		kept.finding?.takeIf { it.isDone }?.let { kept.fields = it.join(); kept.finding = null }
		val fields = kept.fields
		if (kept.finding == null && (fields == null || away(fields.at, cam) > AGAIN * reach || abs(t - fields.t) > STALE)) {
			val at = cam.copyOf()
			kept.finding = CompletableFuture.supplyAsync({ Fields(at, t, belt.near(at, reach, t).take(MOST).map { belt.orbit(it.first) }) }, Util.backgroundExecutor())
		}
		if (fields == null || fields.near.isEmpty()) return
		RenderSystem.setShader { GameRenderer.getPositionTexColorShader() }
		RenderSystem.setShaderTexture(0, SpaceSky.glowTexture())
		val builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
		val p = DoubleArray(3)
		for (orbit in fields.near) {
			orbit.at(t, p, null)
			val d = away(p, cam)
			val off = d * SphereFrames.SYSTEM_GRID
			// (In it, or nearly: its rocks are there to be seen.)
			if (off < NaturalWormholes.JOIN) continue
			val wide = 0.5 * (BeltFields.SMALL + BeltFields.LARGE) / off
			val h = maxOf(Globes.POINT, wide)
			val bright = (0.12 * reach / d).coerceIn(0.05, 0.8) * minOf(1.0, Globes.POINT / wide).pow(0.5) * (1.0 - (d / reach).pow(4.0)).coerceAtLeast(0.0)
			val n = DoubleArray(3) { (p[it] - cam[it]) / d }
			val ax = if (abs(n[1]) < 0.9) doubleArrayOf(-n[2], 0.0, n[0]) else doubleArrayOf(0.0, n[2], -n[1])
			val l = length(ax)
			for (k in 0..2) ax[k] /= l
			val ay = doubleArrayOf(n[1] * ax[2] - n[2] * ax[1], n[2] * ax[0] - n[0] * ax[2], n[0] * ax[1] - n[1] * ax[0])
			for (corner in 0 until 4) {
				val su = if (corner == 0 || corner == 3) -1.0 else 1.0
				val sv = if (corner < 2) -1.0 else 1.0
				builder.addVertex(modelView, (sky * (n[0] + (ax[0] * su + ay[0] * sv) * h)).toFloat(), (sky * (n[1] + (ax[1] * su + ay[1] * sv) * h)).toFloat(), (sky * (n[2] + (ax[2] * su + ay[2] * sv) * h)).toFloat())
					.setUv(((su + 1) / 2).toFloat(), ((sv + 1) / 2).toFloat()).colour(belt, bright)
			}
			glints++
		}
		Globes.upload(builder, projection)
	}

	/** Dusty grey, or an icy one's blue-white. */
	private fun VertexConsumer.colour(belt: BeltFields, bright: Double) =
		(if (belt.belt.icy) ICE else DUST).let { setColor((it[0] * bright).toFloat(), (it[1] * bright).toFloat(), (it[2] * bright).toFloat(), 1f) }

	private val DUST = doubleArrayOf(1.0, 0.92, 0.80)
	private val ICE = doubleArrayOf(0.80, 0.90, 1.0)

	private var SHADER: ShaderInstance? = null

	fun registerShaders(event: RegisterShadersEvent) {
		event.registerShader(ShaderInstance(event.resourceProvider, CreateAstronautics.id("belt"), DefaultVertexFormat.POSITION)) { SHADER = it }
	}

	/** All of [belt] together, dust in its star's light (belt.fsh). */
	private fun band(belt: BeltFields, cam: DoubleArray, modelView: Matrix4f, projection: Matrix4f) {
		val shader = SHADER ?: return
		shader.safeGetUniform("BeltFrom").set((cam[0] / belt.outer).toFloat(), (cam[1] / belt.outer).toFloat(), (cam[2] / belt.outer).toFloat(), (belt.inner / belt.outer).toFloat())
		val colour = if (belt.belt.icy) ICE else DUST
		// (A world just broken up: flung wide, and thin.)
		val much = if (belt.belt.flung) BAND * FLUNG else BAND
		shader.safeGetUniform("BeltColour").set((colour[0] * much).toFloat(), (colour[1] * much).toFloat(), (colour[2] * much).toFloat(), 1f)
		shader.safeGetUniform("BeltThick").set((BeltFields.TIP * BeltFields.THICK * if (belt.belt.flung) WIDER else 1.0).toFloat(), 0f, 0f, 0f)
		RenderSystem.setShader { shader }
		SurfaceSky.cube(modelView, projection)
	}
}
