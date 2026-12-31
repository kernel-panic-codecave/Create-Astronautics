package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * A ship's way to an orbit round another body, taken a leg at a time (docs/space.md: the autopilot): asked again after each burn
 * and each time it's come into another body's pull, it says what to do next from where it really is, so what went a little wrong is
 * put right on the way. To what can't be gone to at once it goes by what's between: home from a moon first, say, and into orbit there.
 * Those are circles as far out as [parking] has them; and what's put right by a burn smaller than [fine] (blocks a second) isn't, till
 * it's nearer.
 */
class Voyage(system: PlaySystem, private val parking: (PlayBody) -> Double, private val fine: Double) {
	private val ways = Transfers(system)

	/** What's next: [burns] to make (none: only wait), when it's to come to the next body ([arrives], its own time), or that it's there ([done]). */
	class Leg(val burns: List<Burn>, val arrives: Double? = null, val done: Boolean = false)

	/** What's next for [from] on its way to a circle [radius] from [goal]'s middle, [arrives] as the last leg said, burning no sooner than [lead] seconds on; null if there's no way found. */
	fun next(from: Falling, goal: PlayBody, radius: Double, arrives: Double?, lead: Double): Leg? {
		val conic = Conic(from.r, from.v, from.body.gm, from.t)
		if (from.body === goal) return round(from, conic, radius, lead)
		val target = ways.next(from.body, goal)
		val high = if (target === goal) radius else parking(target)
		// (On its way already?)
		val path = ways.follow(from)
		val coming = path.arcs.firstOrNull { it.body === target }
		val well = coming != null && coming.conic.periapsis > target.radius && abs(coming.conic.periapsis - high) < NEAR * high
		if (well) ways.arriving(emptyList(), path, target)?.let { return Leg(it.burns, it.arrives) }
		// (Leaving this body's pull: what's wrong with its way is put right once it's out.)
		val leaving = conic.apoapsis > from.body.reach && from.body.parent != null
		if (leaving && target.parent !== from.body && going(from) && path.arcs[0].end != Trajectory.End.HIT) return Leg(emptyList(), arrives)
		if (arrives != null && target.parent === from.body && arrives > from.t + 4.0 * lead) {
			val route = ways.correct(from.after(lead), target, high, arrives)
			if (route != null) {
				if (route.burns[0].size >= fine) return Leg(route.burns, route.arrives)
				if (coming != null) return Leg(emptyList(), arrives)
			}
		}
		// (Out of this body's pull is left for from near it: into a circle first, if it's far off or not round.)
		val settled = conic.eccentricity < SETTLED && conic.apoapsis < SETTLED_REACH * from.body.reach || from.body.parent == null
		val route = if (settled || target.parent === from.body) ways.go(from, target, high, lead) else null
		return route?.let { Leg(it.burns, it.arrives) } ?: round(from, conic, parking(from.body), lead)?.takeIf { !it.done }
	}

	/** Round its goal, or the body it's to stop at: into its circle. */
	private fun round(from: Falling, conic: Conic, radius: Double, lead: Double): Leg? {
		val body = from.body
		val out = conic.apoapsis > REACH * body.reach
		if (!out && conic.eccentricity < ROUND && abs(conic.periapsis - radius) < ROUND * radius) return Leg(emptyList(), done = true)
		val soon = from.after(lead)
		// (Coming in from far off: made to pass as high as it should while that's cheap, then stopped there.)
		if (!going(soon) && (out || length(soon.r) > FAR * max(radius, conic.periapsis))) {
			val aside = abs(conic.periapsis - radius) > TRIM * radius
			val trim = if (aside && length(soon.r) > FAR * max(radius, conic.periapsis)) ways.trim(soon, radius) else null
			if (trim != null && (trim.size >= fine || conic.periapsis <= body.radius)) return Leg(listOf(trim))
			ways.circle(from, false)?.let { if (it.arrives >= from.t + lead) return Leg(it.burns, it.arrives) }
		}
		// (Past its nearest and going for good: a circle from where it is.)
		if (out) return Leg(listOf(ways.round(Conic(soon.r, soon.v, body.gm, soon.t), soon.t)))
		// (As high as it should at its nearest: a circle there.)
		if (abs(conic.periapsis - radius) < NEAR * radius) ways.circle(from.after(lead), false)?.let { return Leg(it.burns, it.arrives) }
		if (conic.periapsis <= body.radius) return ways.circle(from, true)?.let { Leg(it.burns, it.arrives) }
		return ways.height(from, radius, lead)?.let { Leg(it.burns, it.arrives) }
	}

	private fun going(from: Falling) = (0..2).sumOf { from.r[it] * from.v[it] } > 0.0
	private fun length(a: DoubleArray) = sqrt(a.sumOf { it * it })

	private companion object {
		/** How near its height (of it) it's to pass what it's going to, from far off; and once it's there. */
		const val NEAR = 0.05
		const val TRIM = 0.005

		/** How near a circle at its height is near enough. */
		const val ROUND = 0.02

		/** Farther out than this many times its nearest, it's still cheap to change that. */
		const val FAR = 2.0

		/** How round, and how near in (of its body's reach), it's to be before it's sent out of its pull. */
		const val SETTLED = 0.2
		const val SETTLED_REACH = 0.5

		/** Past this share of its body's reach it's not in orbit yet. */
		const val REACH = 0.9
	}
}
