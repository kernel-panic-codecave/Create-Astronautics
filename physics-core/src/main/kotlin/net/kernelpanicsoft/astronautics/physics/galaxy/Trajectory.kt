package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A burn planned: at play time [time] (s), how much to change its velocity by, all at once: along the way it's going
 * then ([prograde]), along its orbit's north ([normal]) and away from what it's round, square to both ([radial]);
 * blocks a second.
 */
data class Burn(val time: Double, val prograde: Double = 0.0, val normal: Double = 0.0, val radial: Double = 0.0) {
	/** How much it changes its velocity altogether. */
	val size: Double get() = sqrt(prograde * prograde + normal * normal + radial * radial)

	/** The change itself, for something at [r] going [v] round what it's round. */
	fun change(r: DoubleArray, v: DoubleArray): DoubleArray {
		val (p, n, o) = axes(r, v)
		return DoubleArray(3) { p[it] * prograde + n[it] * normal + o[it] * radial }
	}

	companion object {
		/** Prograde, normal and radial out, at [r] going [v]: the ways the navball marks. */
		fun axes(r: DoubleArray, v: DoubleArray): Array<DoubleArray> {
			val p = unit(v) ?: doubleArrayOf(1.0, 0.0, 0.0)
			// (Straight up or down there's no plane: any will do.)
			val n = unit(cross(r, p), 1e-9 * length(r)) ?: unit(cross(doubleArrayOf(0.0, 1.0, 0.0), p), 1e-9) ?: unit(cross(doubleArrayOf(1.0, 0.0, 0.0), p))!!
			return arrayOf(p, n, cross(p, n))
		}

		private fun length(a: DoubleArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
		private fun unit(a: DoubleArray, least: Double = 0.0): DoubleArray? = length(a).takeIf { it > least }?.let { l -> DoubleArray(3) { a[it] / l } }
		private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
	}
}

/**
 * Where something falling free in [system] goes, burning as planned ([burns]): from [r] going [v] (blocks, blocks/s)
 * round [round] at play time [t], as ships in space fall (docs/space.md: frames): round one body at a time, each stretch
 * ([Arc]) a [Conic] in closed form, till it's past its body's reach or within a smaller one's, where it goes on round that
 * from the same place at the same velocity. Followed through every burn it gets to, and after the last for a lap, or till
 * it's changed what it's round [patches] times since its last burn.
 *
 * It may go along its way [pace] times as fast as everything else (time warp): its times are its own then, the bodies' ([clock]) from [t0] on.
 */
class Trajectory(private val system: PlaySystem, round: PlayBody, r: DoubleArray, v: DoubleArray, t: Double, burns: List<Burn> = emptyList(), patches: Int = PATCHES,
		private val pace: Double = 1.0, private val t0: Double = t) {
	/** How a stretch ends: a burn, out past its body's reach, into a smaller one's, on its globe, a lap done, or past the system's edge. */
	enum class End { BURN, OUT, IN, HIT, LAP, GONE }

	/** A stretch round [body], from time [from] to [to], along [conic] (from its middle); [next]: the body it's round after. */
	class Arc(val body: PlayBody, val conic: Conic, val from: Double, val to: Double, val end: End, val next: PlayBody?)

	private val start = t

	/** When it is for everything else, its own time being [t]. */
	fun clock(t: Double): Double = t0 + (t - start) / pace

	val arcs: List<Arc>

	/** How many of the burns it gets to. */
	val burnt: Int

	init {
		val list = ArrayList<Arc>()
		val planned = burns.filter { it.time >= t }.sortedBy { it.time }
		var body = round
		var conic = Conic(r, v, round.gm, t)
		var now = t
		var done = 0
		var crossed = 0
		while (true) {
			val burn = planned.getOrNull(done)
			val arc = arc(body, conic, now, burn?.time)
			list += arc
			now = arc.to
			val at = DoubleArray(3)
			val going = DoubleArray(3)
			conic.at(now, at, going)
			when (arc.end) {
				End.BURN -> {
					val change = burn!!.change(at, going)
					for (k in 0..2) going[k] += change[k]
					done++
					crossed = 0
				}
				End.OUT, End.IN -> {
					if (++crossed > patches) break
					val next = arc.next!!
					val from = place(body, now)
					val to = place(next, now)
					for (k in 0..2) {
						at[k] += from.first[k] - to.first[k]
						going[k] += from.second[k] - to.second[k]
					}
					body = next
				}
				else -> break
			}
			conic = Conic(at, going, body.gm, now)
		}
		arcs = list
		burnt = done
	}

	/** The stretch it's on at time [t] (the last, after them all). */
	fun arcAt(t: Double): Arc = arcs.firstOrNull { t < it.to } ?: arcs.last()

	private fun place(body: PlayBody, t: Double) = DoubleArray(3).also { system.position(body, clock(t), it) } to DoubleArray(3).also { system.velocity(body, clock(t), it) }

	/** The stretch from [from], up to a burn at [burn] if it gets that far. */
	private fun arc(body: PlayBody, conic: Conic, from: Double, burn: Double?): Arc {
		var to = burn ?: if (conic.period.isFinite()) from + conic.period else Double.POSITIVE_INFINITY
		var end = if (burn != null) End.BURN else End.LAP
		var next: PlayBody? = null
		fun first(t: Double, how: End, then: PlayBody? = null) {
			if (t >= to) return
			to = t
			end = how
			next = then
		}
		first(conic.reaches(body.radius, from, false), End.HIT)
		val star = body.star >= 0
		val far = if (star) system.boundary else OUT * body.reach
		if (conic.at(from).let { length(it) } < far) first(conic.reaches(far, from, true), if (star) End.GONE else End.OUT, if (star) null else body.parent)
		// (Already past the system's edge, and going: nothing more to follow.)
		else if (star) first(if (conic.period.isFinite()) from + conic.period else from, End.GONE)
		if (body.star <= 0) for (child in system.bodies) {
			if (child.star >= 0 || child.parent !== body) continue
			first(meets(conic, child, from, to), End.IN, child)
		}
		return Arc(body, conic, from, to, end, next)
	}

	/**
	 * When it's first within [child]'s reach between [from] and [to], or infinite: looked for only while it's as far out as
	 * [child]'s orbit goes, stepping each time no farther than it could take to close the gap.
	 */
	private fun meets(conic: Conic, child: PlayBody, from: Double, to: Double): Double {
		val orbit = child.orbit ?: return Double.POSITIVE_INFINITY
		val inner = orbit.a * (1.0 - orbit.e) - child.reach
		val outer = orbit.a * (1.0 + orbit.e) + child.reach
		if (conic.periapsis > outer || conic.apoapsis < inner) return Double.POSITIVE_INFINITY
		// (The fastest either goes there: by its energy, as near in as it gets.)
		val nearest = max(max(inner, conic.periapsis), 1e-9)
		val fastest = sqrt(max(conic.gm * (2.0 / nearest - conic.alpha), 0.0)) + orbit.motion * orbit.a * sqrt((1.0 + orbit.e) / (1.0 - orbit.e)) / pace
		val least = LEAST * child.reach / fastest
		val at = DoubleArray(3)
		val there = DoubleArray(3)
		fun gap(t: Double): Double {
			conic.at(t, at, null)
			orbit.position(clock(t), there)
			for (k in 0..2) at[k] -= there[k]
			return length(at) - child.reach
		}
		var t = from
		var before = from
		for (n in 0 until STEPS) {
			if (t >= to) return Double.POSITIVE_INFINITY
			val far = length(conic.at(t))
			// (Out of its orbit's way, by more than rounding: on to when it's next in it.)
			if (far > outer + 1e-9 * outer || far < inner - 1e-9 * outer) {
				before = t
				t = min(conic.reaches(outer, t, false), conic.reaches(inner, t, true))
				if (t >= to) return Double.POSITIVE_INFINITY
			}
			val gap = gap(t)
			if (gap <= 0.0) {
				var lo = before
				var hi = t
				repeat(60) { val mid = 0.5 * (lo + hi); if (gap(mid) > 0.0) lo = mid else hi = mid }
				return hi
			}
			before = t
			t += max(gap / fastest, least)
		}
		return Double.POSITIVE_INFINITY
	}

	private fun Conic.at(t: Double) = DoubleArray(3).also { at(t, it, null) }

	companion object {
		/** How many bodies on it's followed after its last burn. */
		const val PATCHES = 5

		/** How far past a body's reach it's still round it (FrameCrossing's: never to and fro at the edge). */
		const val OUT = 1.01

		/** The least step looking for a body (of its reach): only a graze shallower than about this is missed. */
		private const val LEAST = 0.01
		private const val STEPS = 20_000

		private fun length(a: DoubleArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
	}
}
