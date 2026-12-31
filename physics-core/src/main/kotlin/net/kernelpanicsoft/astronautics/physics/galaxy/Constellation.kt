package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Satellites put up together (docs/space.md: the satellite planner): [count] of them on circles [radius] from a world's middle, in [planes] evenly round its axis, each
 * leant [tilt] from its equator, those of one plane a [shift]th of the whole's even spacing on from the last's (Walker's: any world's the same all round). Or, [spread]
 * not 0, all in one plane, that far apart from each other (radians), to keep over one side of it. The axis is y, round which worlds turn from x to −z
 * ([GlobeChart]); [turned] is how far round that it's all begun.
 */
data class Constellation(val count: Int, val planes: Int, val shift: Int, val tilt: Double, val radius: Double, val spread: Double = 0.0, val turned: Double = 0.0) {
	val each get() = count / planes

	/** How far round its circle slot [n] begins, and how far round the axis its plane's turned. */
	private fun phase(n: Int) = if (spread != 0.0) (n - (count - 1) / 2.0) * spread else 2 * PI * ((n % each) / each.toDouble() + shift * (n / each) / count.toDouble())
	private fun node(n: Int) = turned + if (spread != 0.0) 0.0 else 2 * PI * (n / each) / planes

	/** Which way out from the middle slot [n] is, [gone] round its circle since they were all begun (radians); [along], if it's asked for, the way it's going. */
	fun way(n: Int, gone: Double, out: DoubleArray, along: DoubleArray? = null) {
		val u = phase(n) + gone; val o = node(n)
		val cu = cos(u); val su = sin(u); val co = cos(o); val so = sin(o); val ci = cos(tilt); val si = sin(tilt)
		out[0] = co * cu - so * su * ci; out[1] = su * si; out[2] = -so * cu - co * su * ci
		if (along != null) { along[0] = -co * su - so * cu * ci; along[1] = cu * si; along[2] = so * su - co * cu * ci }
	}

	/** How far round its circle each has gone in [time] seconds, round a world of pull [gm]. */
	fun gone(gm: Double, time: Double): Double = time * sqrt(gm / radius) / radius

	/** Slot [n]'s orbit at time [t] round a world of pull [gm], all begun at time [begun]. */
	fun orbit(n: Int, gm: Double, begun: Double, t: Double): Conic {
		val r = DoubleArray(3); val v = DoubleArray(3)
		way(n, gone(gm, t - begun), r, v)
		val fast = sqrt(gm / radius)
		return Conic(DoubleArray(3) { r[it] * radius }, DoubleArray(3) { v[it] * fast }, gm, t)
	}

	/** How many of them are in sight, straight past a world [body] in radius, from each of [places] on it (ways out from its middle), [gone] round. */
	fun inSight(places: Array<DoubleArray>, body: Double, gone: Double): IntArray {
		val seen = IntArray(places.size)
		val s = DoubleArray(3)
		val least = body / radius
		for (n in 0 until count) {
			way(n, gone, s)
			for (k in places.indices) places[k].let { if (it[0] * s[0] + it[1] * s[1] + it[2] * s[2] >= least) seen[k]++ }
		}
		return seen
	}

	/** The fewest in sight from anywhere on a world [body] in radius, ever. */
	private fun least(body: Double, enough: Int): Int {
		var worst = Int.MAX_VALUE
		// (Gone as far on as one's from the next, it's all as it was, but for which is which: turned besides, which is nothing to the whole of it.)
		for (k in 0 until STEPS) {
			worst = minOf(worst, inSight(PLACES, body, 2 * PI * k / STEPS / count).min())
			if (worst < enough) break
		}
		return worst
	}

	/** How much of a world [body] in radius has [need] of them in sight, on the whole, 0 to 1. */
	fun share(body: Double, need: Int): Double = (0 until STEPS).sumOf { k -> inSight(FEW, body, 2 * PI * k / STEPS / count).count { it >= need } } / (STEPS * FEW.size).toDouble()

	companion object {
		private const val STEPS = 6
		/** The most of them that's looked for. */
		const val MOST = 60

		/** [n] places as evenly over a ball as may be. */
		fun places(n: Int): Array<DoubleArray> = Array(n) { i ->
			val z = 1.0 - (2 * i + 1.0) / n
			val r = sqrt(1.0 - z * z); val a = PI * (1.0 + sqrt(5.0)) * (i + 0.5)
			doubleArrayOf(r * cos(a), r * sin(a), z)
		}
		private val PLACES = places(1200)
		private val FEW = places(400)

		/** The fewest, [radius] from the middle of a world [body] in radius, for [need] of them to be in sight from anywhere on it at any time; null if it'd take more than [MOST]. */
		fun everywhere(body: Double, radius: Double, need: Int): Constellation? {
			// (Between them they've to be in sight of it all so many times over, so there are no fewer than that.)
			val from = ceil(2.0 * need / (1.0 - body / radius)).toInt()
			return (from..MOST).firstNotNullOfOrNull { count -> patterns(count, radius).firstOrNull { it.least(body, need) >= need } }
		}

		/** The best there is of [count], [radius] from the middle of a world [body] in radius: [need] of them in sight from the most of it. */
		fun best(count: Int, body: Double, radius: Double, need: Int): Constellation =
			patterns(count, radius).maxBy { it.share(body, need) }

		private fun patterns(count: Int, radius: Double) = sequence {
			for (planes in 1..count) if (count % planes == 0) for (shift in 0 until planes) for (tilt in 40..90 step 5) yield(Constellation(count, planes, shift, tilt * PI / 180, radius))
		}

		/** How far from its middle something keeps over one place on a world of pull [gm] that turns round in [day]. */
		fun still(gm: Double, day: Double): Double = cbrt(gm * (day / (2 * PI)).let { it * it })

		/** [count] over a world's equator, their middle one over longitude [over] as it's turned at the start, spread over half as wide as one sees. */
		fun over(body: Double, radius: Double, count: Int, over: Double): Constellation {
			val sees = PI / 2 - asin(body / radius)
			return Constellation(count, 1, 0, 0.0, radius, if (count > 1) sees / (count - 1) else 1.0, over)
		}
	}
}
