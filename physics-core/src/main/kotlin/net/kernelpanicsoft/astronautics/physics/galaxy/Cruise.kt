package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The way somewhere at warp (docs/space.md: warp with the autopilot): straight there as fast as the drive goes, then ever slower the less there's left
 * of it ([speed]), so that it's there within a tick of standing still. If a world or a star's in the way it's gone round; if that's one it's right by,
 * straight out to the side first, till it's clear of it. Asked each tick ([next]).
 */
class Cruise {
	/** What's to be done now: that [way] (a unit vector), with [far] left to go that way (blocks); [aside]: that's only to get by something. */
	class Order(val way: DoubleArray, val far: Double, val aside: Boolean)

	private var aside: DoubleArray? = null

	/** For a ship with the place it's going [off] from it, and those [rounds] about it that may be in the way. */
	fun next(off: DoubleArray, rounds: List<Dash.Round>): Order {
		val far = length(off)
		val straight = unit(off)
		var blocked: Dash.Round? = null
		var past = straight
		var soonest = far
		for (round in rounds) {
			val on = dot(round.at, straight)
			if (on <= 0.0 || on >= soonest) continue
			val out = DoubleArray(3) { straight[it] * on - round.at[it] }
			val misses = length(out)
			if (misses >= round.keep) continue
			soonest = on
			blocked = round
			past = if (misses > 1e-6 * round.keep) unit(out) else across(straight)
		}
		val round = blocked ?: return Order(straight, far, false).also { aside = null }
		if (length(round.at) < round.wide) {
			// (By it: along its ground and a little up, the way that's most toward where it's going; kept to till it's clear.)
			val out = unit(DoubleArray(3) { -round.at[it] })
			val way = aside ?: DoubleArray(3) { straight[it] - dot(straight, out) * out[it] }
				.let { if (length(it) > 1e-6) unit(it) else across(out) }.let { t -> unit(DoubleArray(3) { t[it] + OUT * out[it] }) }.also { aside = it }
			return Order(way, round.keep, true)
		}
		aside = null
		// (Not slower as it comes to beside it: that's on its way.)
		val to = DoubleArray(3) { round.at[it] + past[it] * round.wide }
		return Order(unit(to), length(to) + round.wide, true)
	}

	companion object {
		/** How long a ship takes to come a third as near (seconds, about: by e). */
		private const val SLOWS = 3.0

		/** How much of the way aside is outward. */
		private const val OUT = 0.3

		/** How fast it's to go with [far] left (blocks a second). */
		fun speed(far: Double): Double = far / SLOWS

		/**
		 * About how long it is (seconds) over [far] blocks for a drive that goes [speed] blocks a second by a star and up to [most] times that between them, half as
		 * much more [opens] blocks past a system's edge.
		 */
		fun takes(far: Double, speed: Double, most: Double = 1.0, opens: Double = 1.0): Double {
			if (speed <= 0.0) return Double.POSITIVE_INFINITY
			// (The way there and the way in alike: 1 + (most − 1)x / (x + opens) as fast x past the edge.)
			val half = far / 2.0
			val more = most - 1.0
			val cruise = if (more <= 0.0) far / speed else 2.0 * (half / most + opens * more / (most * most) * ln(1.0 + half * most / opens)) / speed
			return cruise + SLOWS * max(1.0, ln(max(speed * SLOWS, 1.0) / NEAR))
		}

		/** About how near it is when it's there (blocks). */
		private const val NEAR = 1e4

		private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
		private fun length(a: DoubleArray) = sqrt(dot(a, a))
		private fun unit(a: DoubleArray) = length(a).let { l -> if (l > 0.0) DoubleArray(3) { a[it] / l } else doubleArrayOf(1.0, 0.0, 0.0) }

		/** Some way square to [a]. */
		private fun across(a: DoubleArray): DoubleArray = (if (abs(a[1]) < 0.9) doubleArrayOf(-a[2], 0.0, a[0]) else doubleArrayOf(0.0, a[2], -a[1])).let(::unit)
	}
}
