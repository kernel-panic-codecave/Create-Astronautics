package net.kernelpanicsoft.astronautics.client.map

import dev.ryanhcode.sable.Sable
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.physics.land.Walk
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.tags.BlockTags
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.levelgen.Heightmap
import org.joml.Vector3d
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

/**
 * The way along the land to where the player's guided ([Guide]), when they're on foot (docs/space.md: Walking routes): found by [Walk] over the ground they've
 * seen on their own map and what's been seen from orbit, all of it coarsely if it's far, then the next stretch finely; found again as they leave it, as
 * where it's to moves, and as more of the ground's seen.
 */
object Routes {
	/** Nearer than this there's nothing to find, and farther nobody walks (blocks). */
	private const val NEAREST = 12.0
	private const val FARTHEST = 50_000.0

	/** Cells a side at most; how far the fine stretch goes, and how much of it's left as the next is found. */
	private const val CELLS = 512
	private const val STRETCH = 700.0
	private const val LEFT = 250.0

	/** How far off it one's left it (blocks), and how often it's found again at most, and at least (ms). */
	private const val OFF = 20.0
	private const val SOONEST = 1000L
	private const val LATEST = 12_000L

	private val THREAD = Executors.newSingleThreadExecutor { Thread(it, "Astronautics routes").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

	/** A way found: its places from where it starts, the first [fine] of them finely; where it's to. */
	class Route(val way: Walk.Way, val fine: Int, val to: Vector3d) {
		/** The place on it the player's nearest, and how far off that they are. */
		var at = 0
			internal set
		var off = 0.0
			internal set
		val seconds get() = way.seconds[at]
		val blocks get() = way.length[at] + off
		/** Whether some of what's left goes where nobody's seen. */
		val unseen: Boolean get() = (at until way.size).any { way.kinds[it] == Walk.UNSEEN }
	}

	/** The way there; null if there's none along the land, or it's not found yet. */
	var route: Route? = null
		private set
	private var since = 0L
	private var walked = 0
	/** Which finding of one is wanted: what's found for another's thrown away. */
	private var turn = 0
	private var finding = false

	fun forget() { route = null; turn++; finding = false; since = 0L }

	/** Whether the player goes by land: walking or riding, not flying nor aboard a ship. */
	private fun afoot(player: LocalPlayer): Boolean =
		!player.abilities.flying && !player.isFallFlying && !player.isSpectator && (player.vehicle == null || player.vehicle is LivingEntity) && Sable.HELPER.getTrackingSubLevel(player) == null

	private fun survey(player: LocalPlayer): SurveyMap? = PlanetGravity.of(player.level())?.let { planet -> Surveyed.of(Satellites.Planet(planet.star, planet.body.path), planet.shape)?.map }

	/** Each tick, on the way to [goal] (null: nowhere). */
	fun tick(goal: Vector3d?) {
		val player = Minecraft.getInstance().player
		val far = if (goal == null || player == null) 0.0 else hypot(goal.x - player.x, goal.z - player.z)
		if (goal == null || player == null || far < NEAREST || far > FARTHEST || !afoot(player)) { if (route != null || finding) forget(); return }
		route?.let { onward(it, player) }
		val now = Util.getMillis()
		if (finding || now - since < SOONEST) return
		val was = route
		val survey = survey(player)
		if (was != null && was.off < OFF && was.to.distance(goal) < max(6.0, far * 0.03) && (was.fine == was.way.size || was.way.length[was.at] - was.way.length[was.fine - 1] > LEFT) &&
			walked == (survey?.walked ?: 0) && now - since < LATEST) return
		since = now
		walked = survey?.walked ?: 0
		find(player, Vector3d(goal), far, survey)
	}

	private fun onward(it: Route, player: LocalPlayer) {
		val w = it.way
		var best = Double.POSITIVE_INFINITY
		for (k in 0 until w.size) {
			val d = hypot(w.x[k] - player.x, w.z[k] - player.z)
			if (d < best) { best = d; it.at = k }
		}
		it.off = best
	}

	/** Ground enough to go round things between those, in as fine cells as there may be. */
	private fun ground(ax: Double, az: Double, bx: Double, bz: Double, wheels: Boolean = false): Walk {
		val margin = hypot(bx - ax, bz - az) * 0.35 + 96.0
		val wide = abs(bx - ax) + 2 * margin; val high = abs(bz - az) + 2 * margin
		var cell = MapWalk.FINE
		while (max(wide, high) / cell > CELLS) cell *= 2
		return Walk(cell, minOf(ax, bx) - margin, minOf(az, bz) - margin, ceil(wide / cell).toInt(), ceil(high / cell).toInt(), wheels)
	}

	private fun find(player: LocalPlayer, goal: Vector3d, far: Double, survey: SurveyMap?) {
		val map = MapClient.here?.map ?: return
		val shape = MapClient.shape()
		val x = player.x; val z = player.z
		val mine = ++turn
		finding = true
		fun give(new: Route?) = Minecraft.getInstance().execute {
			if (turn != mine) return@execute
			finding = false
			if (new != null) { route = new; Minecraft.getInstance().player?.let { onward(new, it) } }
		}
		/** [walk]'s ground filled in, then [then] on this one's thread. */
		fun filled(walk: Walk, then: () -> Unit) = filled(map, shape, survey, walk, { give(null) }, then)
		val whole = ground(x, z, goal.x, goal.z)
		filled(whole) {
			val all = whole.way(x, z, goal.x, goal.z)
			// (As fine as it gets, or the first of it found again finely.)
			val end = if (whole.cell <= MapWalk.FINE) -1 else (0 until all.size).firstOrNull { all.length[0] - all.length[it] > STRETCH } ?: (all.size - 1)
			if (end <= 0) give(Route(all, all.size, goal))
			else {
				val near = ground(x, z, all.x[end], all.z[end])
				filled(near) {
					val first = near.way(x, z, all.x[end], all.z[end], all.seconds[end], all.length[end])
					give(Route(joined(first, all, end), first.size, goal))
				}
			}
		}
	}

	private fun filled(map: GroundMap, shape: PlanetNoise.Shape?, survey: SurveyMap?, walk: Walk, failed: () -> Unit, then: () -> Unit) {
		val go = { THREAD.execute { runCatching(then).onFailure { CreateAstronautics.LOGGER.warn("Map: no way found", it); failed() } } }
		map.walk(walk, shape) { if (survey == null) go() else survey.walk(walk) { go() } }
	}

	/** As far as a way to drive is found (blocks). */
	const val DRIVES = 20_000.0

	/**
	 * A way to drive from ([ax], [az]) to ([bx], [bz]), all of it finely, found stretch by stretch along a coarse one; [done] with the corners of it, or null if
	 * there's none wheels can go (on the game's thread).
	 */
	fun drive(ax: Double, az: Double, bx: Double, bz: Double, done: (Pair<List<Double>, List<Double>>?) -> Unit) {
		val player = Minecraft.getInstance().player ?: return
		val map = MapClient.here?.map ?: return
		val shape = MapClient.shape()
		val survey = survey(player)
		fun give(it: Pair<List<Double>, List<Double>>?) = Minecraft.getInstance().execute { done(it) }
		val xs = arrayListOf(ax); val zs = arrayListOf(az)
		fun add(walk: Walk, way: Walk.Way): Boolean {
			if (!walk.drivable(way)) return false.also { give(null) }
			for (k in 1 until way.size) { xs += way.x[k]; zs += way.z[k] }
			return true
		}
		val whole = ground(ax, az, bx, bz, true)
		filled(map, shape, survey, whole, { give(null) }) {
			val all = whole.way(ax, az, bx, bz)
			if (whole.cell <= MapWalk.FINE) { if (add(whole, all)) give(corners(xs, zs)) }
			else {
				fun next(from: Int) {
					if (from >= all.size - 1) return give(corners(xs, zs))
					val to = (from + 1 until all.size).firstOrNull { all.length[from] - all.length[it] > STRETCH } ?: (all.size - 1)
					val near = ground(xs.last(), zs.last(), all.x[to], all.z[to], true)
					filled(map, shape, survey, near, { give(null) }) { if (add(near, near.way(xs.last(), zs.last(), all.x[to], all.z[to]))) next(to) }
				}
				next(0)
			}
		}
	}

	/** Only where it turns. */
	private fun corners(x: List<Double>, z: List<Double>): Pair<List<Double>, List<Double>> {
		val kept = x.indices.filter { k -> k == 0 || k == x.size - 1 || run {
			val ax = x[k] - x[k - 1]; val az = z[k] - z[k - 1]; val bx = x[k + 1] - x[k]; val bz = z[k + 1] - z[k]
			abs(ax * bz - az * bx) > 1e-3 * hypot(ax, az) * hypot(bx, bz) || ax * bx + az * bz < 0.0
		} }
		return kept.map { x[it] } to kept.map { z[it] }
	}

	private fun joined(a: Walk.Way, b: Walk.Way, from: Int): Walk.Way {
		fun of(p: DoubleArray, q: DoubleArray) = p + q.copyOfRange(from + 1, q.size)
		return Walk.Way(of(a.x, b.x), of(a.y, b.y), of(a.z, b.z), of(a.seconds, b.seconds), of(a.length, b.length), a.kinds + b.kinds.copyOfRange(from + 1, b.size))
	}

	/** The next [far] blocks of it, a place every [apart], on the ground as it is there. */
	fun ahead(far: Double, apart: Double): List<Vector3d> {
		val it = route ?: return emptyList()
		val level = Minecraft.getInstance().level ?: return emptyList()
		val w = it.way
		val out = ArrayList<Vector3d>()
		var k = it.at
		var next = w.length[k] - apart
		while (k < w.size - 1 && w.length[it.at] - next <= far) {
			if (w.length[k + 1] > next) { k++; continue }
			val part = (w.length[k] - next) / (w.length[k] - w.length[k + 1])
			val x = w.x[k] + (w.x[k + 1] - w.x[k]) * part; val z = w.z[k] + (w.z[k + 1] - w.z[k]) * part
			out += Vector3d(x, ground(level, floorInt(x), floorInt(z)), z)
			next -= apart
		}
		return out
	}

	/** The top of the ground at ([x], [z]), under any trees (this side's told only of the tops of those). */
	private fun ground(level: ClientLevel, x: Int, z: Int): Double {
		val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z)
		val at = BlockPos.MutableBlockPos(x, top - 1, z)
		while (at.y > level.minBuildHeight && at.y > top - TREE) {
			val state = level.getBlockState(at)
			if (!state.isAir && !state.`is`(BlockTags.LEAVES) && !state.`is`(BlockTags.LOGS)) return at.y + 1.0
			at.y--
		}
		return top.toDouble()
	}

	private const val TREE = 40

	private fun floorInt(at: Double) = floor(at).toInt()
}
