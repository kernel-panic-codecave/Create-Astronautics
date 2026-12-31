package net.kernelpanicsoft.astronautics.client

import dev.ryanhcode.sable.Sable
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import foundry.veil.api.client.render.VeilLevelPerspectiveRenderer
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.OrbitPrediction
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.RenderType
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import org.joml.Vector3d
import java.util.ArrayDeque
import java.util.concurrent.CompletableFuture
import kotlin.math.sqrt

/**
 * Your orbit in a star system: round whichever body rules where you are (its sphere of influence), from your place and
 * velocity (you, or what you ride) in the system's map, carried out to it from the frame you're in (SphereFrames.outward),
 * every half second. On the F3 screen (true blocks): that body, how near and far you go above its globe, eccentricity,
 * inclination, period, and how long till each; with F3 + O, the path ahead drawn
 * (OrbitPrediction: every body pulling, on its rails, as the field does), round that body so it moves with it: green
 * for a lap, yellow while it runs on (escaping), red where it meets a globe.
 */
object OrbitTracker {
	@Volatile
	var shown = false
		private set

	/** Whether it's wanted for the map of the system (SystemView), drawn in the world or not. */
	@Volatile
	var asked = false

	/** Your places over the last few ticks (the system's map's blocks: a frame recentred, or merged, changes none), with the play time each was at. */
	private val history = ArrayDeque<Pair<Double, DoubleArray>>()

	@Volatile private var prediction: OrbitPrediction? = null

	/** The latest prediction (null outside a system, or before the first). */
	val current: OrbitPrediction? get() = prediction
	private var predictedIn: PlaySystem? = null
	private var job: CompletableFuture<OrbitPrediction?>? = null

	/** How many ticks between predictions; how far back (ticks) velocity's taken over. */
	private const val EVERY = 10
	private const val SPAN = 4

	/** How long a path's drawn at most (seconds): over low orbit's lap round Earth (some 40 minutes). */
	private const val MOST = 6.0 * 3600.0

	/** How far off the path's drawn at most (blocks): what's farther, as far as this the same way, so none's past the view's end. */
	private const val REACH = 64.0

	/** The system [level]'s place [at] is in at play time [t], and where in its map; null outside one, or on a planet's ground. */
	private fun within(level: Level, at: Vec3, t: Double): Pair<PlaySystem, DoubleArray>? {
		val (key, place) = SphereFrames.outward(level, t, doubleArrayOf(at.x, at.y, at.z)) ?: return null
		val galaxy = GalaxyWorld.client ?: return null
		return SystemDimensions.play(galaxy.system(galaxy.star(SystemDimensions.starOf(key) ?: return null) ?: return null)) to place
	}

	/** Where [entity] is in [level]: a ship's seat is where the ship has it, not where its blocks are kept. */
	private fun placeOf(level: Level, entity: Entity): Vec3 = Sable.HELPER.projectOutOfSubLevel(level, entity.position())

	/** Where you are in your [system]'s map at play time [t], and how fast (its blocks a second, over the last few ticks). */
	class State(val system: PlaySystem, val t: Double, val x: DoubleArray, val v: DoubleArray)

	/** That now, or a moment ago while the clock's being put right (the server's told it back behind the last few ticks); null outside a system, or only just in it. */
	fun state(): State? = last
	private var last: State? = null

	private fun reckon(): State? {
		val system = predictedIn ?: return null
		if (history.size < 2) return last
		val (then, before) = history.first(); val (t, x) = history.last()
		return State(system, t, x, DoubleArray(3) { (x[it] - before[it]) / (t - then) })
	}

	/** The same of whoever's frame's run fast (TimeWarp): as they'd go from here at the game's own pace; null if it's not. */
	private fun fast(level: Level, system: PlaySystem, at: Vec3, t: Double, x: DoubleArray): State? {
		if ((LocalFrames.clientFrame(level.dimension()) ?: return null).gain == 0.0) return null
		val going = ShipMotion.of(GalaxyWorld.client ?: return null, LocalFrames::clientFrame, level.dimension(), level.seaLevel, Vector3d(at.x, at.y, at.z), Vector3d(), t) ?: return null
		if (going.play !== system) return null
		val v = DoubleArray(3).also { system.velocity(going.body, t, it) }
		for (k in 0..2) v[k] += going.v[k]
		return State(system, t, x, v)
	}

	@JvmStatic
	fun toggle(): Boolean {
		shown = !shown
		return shown
	}

	fun onTick(event: ClientTickEvent.Post) {
		val minecraft = Minecraft.getInstance()
		val level = minecraft.level
		val player = minecraft.player
		val t = level?.let { SpaceClock.seconds(it) } ?: 0.0
		val (system, x) = (if (level == null || player == null) null else within(level, placeOf(level, player.vehicle ?: player), t)) ?: run {
			history.clear()
			last = null
			prediction = null
			predictedIn = null
			return
		}
		if (predictedIn !== system) {
			history.clear()
			last = null
			prediction = null
			predictedIn = system
		}
		if (history.isNotEmpty() && t <= history.last().first) history.clear()
		history.addLast(t to x)
		while (history.size > SPAN + 1) history.removeFirst()
		last = fast(level!!, system, placeOf(level, player!!.vehicle ?: player), t, x) ?: reckon()
		if (level.gameTime % EVERY != 0L || history.size < 2 || job?.isDone == false) return
		if (!shown && !asked && !minecraft.debugOverlay.showDebugScreen()) return
		if (t <= history.first().first) return
		val v = last?.v ?: return
		job = GalaxyWorld.async { OrbitPrediction(system, x, v, t, SystemDimensions.LIGHT / SphereFrames.SYSTEM_GRID, MOST) }.whenComplete { made, _ ->
			minecraft.execute { if (predictedIn === system && made != null) prediction = made }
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
		// (True blocks, from the system's map's.)
		val grid = SphereFrames.SYSTEM_GRID
		val radius = SphereFrames.trueRadius(body)
		if (state.e < 1.0) {
			left += "Orbit round ${body.name}: %,.0f to %,.0f blocks above, e %.3f, i %.1f°".format(state.periapsis * grid - radius, state.apoapsis * grid - radius, state.e, toDegrees(state.inclination))
			left += "  a lap %s; periapsis in %s, apoapsis in %s; %,.1f blocks/s".format(time(state.period), time(state.toPeriapsis), time(state.toApoapsis), state.speed * grid)
		} else {
			left += "Escaping ${body.name}: e %.3f, nearest %,.0f blocks above, %,.1f blocks/s".format(state.e, state.periapsis * grid - radius, state.speed * grid)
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
		// (Round its body where it is now: the path moves with it. All from the camera, in the system's blocks.)
		val t = SpaceClock.seconds(level, event.partialTick.getGameTimeDeltaPartialTick(false))
		val (system, camera) = within(level, event.camera.position, t) ?: return
		if (system !== predictedIn) return
		val centre = DoubleArray(3)
		system.position(orbit.reference, t, centre)
		for (i in 0..2) centre[i] -= camera[i]
		val radius = orbit.reference.radius
		val rgb = when (orbit.ends) {
			OrbitPrediction.End.LAP -> 0x60ff80
			OrbitPrediction.End.TIME -> 0xffe060
			OrbitPrediction.End.HIT -> 0xff5050
		}
		val buffers = minecraft.renderBuffers().bufferSource()
		val lines = buffers.getBuffer(RenderType.lines())
		val pose = event.poseStack.last()
		var last: Vector3d? = null
		for (point in orbit.points) {
			val p = Vector3d(centre[0] + point[0], centre[1] + point[1], centre[2] + point[2])
			val far = p.length()
			// (Behind its globe: from here, the way to it goes into the globe short of it.)
			val along = (p.x * centre[0] + p.y * centre[1] + p.z * centre[2]) / far
			val off = centre[0] * centre[0] + centre[1] * centre[1] + centre[2] * centre[2] - along * along
			val hidden = along > 0.0 && far > along && off < radius * radius
			p.mul(minOf(far * SphereFrames.SYSTEM_GRID, REACH) / far)
			// (Not from behind you to ahead: through your own eye.)
			last?.takeIf { !hidden && it.dot(p) > 0.0 }?.let {
				segment(lines, pose, it.x.toFloat(), it.y.toFloat(), it.z.toFloat(), p.x.toFloat(), p.y.toFloat(), p.z.toFloat(), rgb)
			}
			last = p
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
