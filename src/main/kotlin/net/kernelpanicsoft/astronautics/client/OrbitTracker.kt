package net.kernelpanicsoft.astronautics.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import foundry.veil.api.client.render.VeilLevelPerspectiveRenderer
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitPrediction
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.space.SystemBodies
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderType
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import java.util.ArrayDeque
import java.util.concurrent.CompletableFuture
import kotlin.math.sqrt

/**
 * Your orbit in a star system (SystemBodies): round whichever body rules where you are (its sphere of influence), from
 * your place and velocity (you, or what you ride), every half second. On the F3 screen: that body, how near and far
 * you go above its globe, eccentricity, inclination, period, and how long till each; with F3 + O, the path ahead drawn
 * (OrbitPrediction: every body pulling, on its rails, as the field does), round that body so it moves with it: green
 * for a lap, yellow while it runs on (escaping), red where it meets a globe.
 */
object OrbitTracker {
	@Volatile
	var shown = false
		private set

	/** Your places over the last few ticks, with the game time each was at. */
	private val history = ArrayDeque<Pair<Long, Vec3>>()

	@Volatile private var prediction: OrbitPrediction? = null

	/** The latest prediction (null outside a system, or before the first). */
	val current: OrbitPrediction? get() = prediction
	private var predictedIn: Level? = null
	private var job: CompletableFuture<OrbitPrediction?>? = null

	/** How many ticks between predictions; how far back (ticks) velocity's taken over. */
	private const val EVERY = 10
	private const val SPAN = 4

	@JvmStatic
	fun toggle(): Boolean {
		shown = !shown
		return shown
	}

	fun onTick(event: ClientTickEvent.Post) {
		val minecraft = Minecraft.getInstance()
		val level = minecraft.level
		val player = minecraft.player
		if (level == null || player == null || SystemBodies.system(level) == null) {
			history.clear()
			prediction = null
			predictedIn = null
			return
		}
		if (predictedIn !== level) {
			history.clear()
			prediction = null
			predictedIn = level
		}
		val now = level.gameTime
		val at = (player.vehicle ?: player).position()
		history.addLast(now to at)
		while (history.size > SPAN + 1) history.removeFirst()
		if (now % EVERY != 0L || history.size < 2 || job?.isDone == false) return
		if (!shown && !minecraft.debugOverlay.showDebugScreen()) return
		val (then, before) = history.first()
		val dt = (now - then) / 20.0
		if (dt <= 0.0) return
		val system = SystemBodies.system(level) ?: return
		val x = doubleArrayOf(at.x, at.y, at.z)
		val v = doubleArrayOf((at.x - before.x) / dt, (at.y - before.y) / dt, (at.z - before.z) / dt)
		val t = SystemBodies.seconds(level)
		val c = AstronauticsConfig.speedOfLight(level.dimension())
		job = GalaxyWorld.async { OrbitPrediction(system, x, v, t, c) }.whenComplete { made, _ ->
			minecraft.execute { if (predictedIn === level && made != null) prediction = made }
		}
	}

	fun onDebugText(event: CustomizeGuiOverlayEvent.DebugText) {
		val minecraft = Minecraft.getInstance()
		if (!minecraft.debugOverlay.showDebugScreen()) return
		val orbit = prediction ?: return
		val state = orbit.state
		val body = orbit.reference
		val left = event.left
		left += ""
		val radius = body.radius
		if (state.e < 1.0) {
			left += "Orbit round ${body.name}: %.1f to %.1f blocks above, e %.3f, i %.1f°".format(state.periapsis - radius, state.apoapsis - radius, state.e, toDegrees(state.inclination))
			left += "  a lap %s; periapsis in %s, apoapsis in %s; %.2f blocks/s".format(time(state.period), time(state.toPeriapsis), time(state.toApoapsis), state.speed)
		} else {
			left += "Escaping ${body.name}: e %.3f, nearest %.1f blocks above, %.2f blocks/s".format(state.e, state.periapsis - radius, state.speed)
		}
		if (orbit.ends == OrbitPrediction.End.HIT) left += "§c  meets ${orbit.hit?.name ?: "a globe"}"
		if (!shown) left += "  (F3 + O: the path ahead)"
	}

	fun render(event: RenderLevelStageEvent) {
		if (event.stage != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || !shown) return
		if (VeilLevelPerspectiveRenderer.isRenderingPerspective()) return
		val minecraft = Minecraft.getInstance()
		val level = minecraft.level ?: return
		val orbit = prediction ?: return
		val system = SystemBodies.system(level) ?: return
		// (Round its body where it is now: the path moves with it.)
		val centre = DoubleArray(3)
		system.position(orbit.reference, SystemBodies.seconds(level, event.partialTick.getGameTimeDeltaPartialTick(false)), centre)
		val camera = event.camera.position
		val rgb = when (orbit.ends) {
			OrbitPrediction.End.LAP -> 0x60ff80
			OrbitPrediction.End.TIME -> 0xffe060
			OrbitPrediction.End.HIT -> 0xff5050
		}
		val buffers = minecraft.renderBuffers().bufferSource()
		val lines = buffers.getBuffer(RenderType.lines())
		val pose = event.poseStack.last()
		val points = orbit.points
		for (k in 1 until points.size) {
			val a = points[k - 1]
			val b = points[k]
			segment(lines, pose,
				(centre[0] + a[0] - camera.x).toFloat(), (centre[1] + a[1] - camera.y).toFloat(), (centre[2] + a[2] - camera.z).toFloat(),
				(centre[0] + b[0] - camera.x).toFloat(), (centre[1] + b[1] - camera.y).toFloat(), (centre[2] + b[2] - camera.z).toFloat(), rgb)
		}
		buffers.endBatch(RenderType.lines())
	}

	private fun segment(lines: VertexConsumer, pose: PoseStack.Pose, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, rgb: Int) {
		val nx = x1 - x0
		val ny = y1 - y0
		val nz = z1 - z0
		val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
		val r = (rgb shr 16) and 0xff
		val g = (rgb shr 8) and 0xff
		val b = rgb and 0xff
		lines.addVertex(pose, x0, y0, z0).setColor(r, g, b, 255).setNormal(pose, nx / len, ny / len, nz / len)
		lines.addVertex(pose, x1, y1, z1).setColor(r, g, b, 255).setNormal(pose, nx / len, ny / len, nz / len)
	}

	/** [seconds] as minutes and seconds ("—" for never). */
	private fun time(seconds: Double): String = when {
		!seconds.isFinite() -> "—"
		seconds >= 3600.0 -> "%dh %02dm".format((seconds / 3600).toInt(), ((seconds % 3600) / 60).toInt())
		seconds >= 60.0 -> "%dm %02ds".format((seconds / 60).toInt(), (seconds % 60).toInt())
		else -> "%.1fs".format(seconds)
	}
}
