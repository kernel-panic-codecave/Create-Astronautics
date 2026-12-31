package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Flying up to orbit and down from it on an engine (docs/space.md: the autopilot), round a body of pull [gm] turning [turn] radians a second
 * about its north (y): which way to push and how hard, asked again all the way (as Apollo's was). Places from its middle, along axes that
 * don't turn; any units, the same throughout. Something else aboard may hold it up besides its engine, as hard as [carry] at most (an
 * acceleration) and no harder than it's pulled: antigravity.
 */
class Guidance(private val gm: Double, private val turn: Double, private val carry: Double = 0.0) {
	/** How to push now: [thrust] (an acceleration) on its engine, held up by [lift] besides, till [left] seconds on. */
	class Push(val thrust: DoubleArray, val left: Double, val lift: Double = 0.0)

	/** How hard it can be held up at [d] from the middle. */
	fun holds(d: Double): Double = min(carry, gm / (d * d))

	/** How much of [push] at [r] is held up, its engine to give the rest. */
	private fun held(r: DoubleArray, push: DoubleArray): Double = if (carry <= 0.0) 0.0 else length(r).let { d -> (dot(push, r) / d).coerceIn(0.0, holds(d)) }

	/** [push] at [r] less what's held up. */
	private fun rest(r: DoubleArray, push: DoubleArray): DoubleArray = held(r, push).let { h -> val d = length(r); DoubleArray(3) { push[it] - h * r[it] / d } }

	/** How the ground goes at [r]. */
	fun ground(r: DoubleArray): DoubleArray = doubleArrayOf(turn * r[2], 0.0, -turn * r[0])

	/** What's at [r] now, on the ground, [later] seconds on. */
	fun turned(r: DoubleArray, later: Double): DoubleArray {
		val c = cos(turn * later); val s = sin(turn * later)
		return doubleArrayOf(c * r[0] + s * r[2], r[1], -s * r[0] + c * r[2])
	}

	private fun pull(r: DoubleArray): DoubleArray = length(r).let { d -> DoubleArray(3) { k -> -gm * r[k] / (d * d * d) } }

	/**
	 * Which way round it's to rise, by the way out from the plane of that (north of it, a unit long): as the ground goes at [r], or going much
	 * faster than that already, the way it's going ([v]).
	 */
	fun round(r: DoubleArray, v: DoubleArray): DoubleArray {
		val over = ground(r)
		val aside = cross(r, DoubleArray(3) { v[it] - over[it] })
		val north = if (length(over) == 0.0 || length(aside) > HOPS * sqrt(gm * length(r))) cross(r, v) else cross(r, over)
		val l = length(north)
		return if (l > 1e-9 * length(r)) DoubleArray(3) { north[it] / l } else cross(r, doubleArrayOf(r[2], 0.0, -r[0])).let { n -> val m = length(n); if (m > 0.0) DoubleArray(3) { n[it] / m } else doubleArrayOf(1.0, 0.0, 0.0) }
	}

	/**
	 * Up to a circle [radius] from the middle, with [most] to push with, round [north] ([round], as it was when it set off: held to all the way,
	 * so a ship that flies a little askew doesn't turn its orbit); null once it's there. Under [clear] (what's to be flown out of first) it's
	 * straight up over the ground.
	 */
	fun rise(r: DoubleArray, v: DoubleArray, most: Double, radius: Double, clear: Double, north: DoubleArray): Push? {
		val d = length(r)
		val up = DoubleArray(3) { r[it] / d }
		val g = gm / (d * d)
		if (d < clear) {
			// (No faster than takes it up to its circle's height, falling free from here on; never slower than gets it out.)
			val over = ground(r)
			val rising = dot(v, up)
			val enough = sqrt(2.0 * gm * max(1.0 / d - 1.0 / radius, 0.0)) * CLIMB
			val hard = if (rising < enough) most else 0.0
			// (Its drift over the ground stopped as it goes.)
			val aside = DoubleArray(3) { k -> (over[k] - (v[k] - rising * up[k])) / STOPS }
			val l = length(aside); val lean = LEAN * hard
			for (k in 0..2) aside[k] *= if (l > lean) lean / max(l, 1e-30) else 1.0
			return Push(DoubleArray(3) { hard * up[it] + aside[it] }, Double.POSITIVE_INFINITY, if (hard > 0.0) holds(d) else 0.0)
		}
		val rising = dot(v, up)
		val way = cross(north, up).let { w -> val l = length(w); DoubleArray(3) { w[it] / l } }
		val side = cross(up, way)
		val fast = dot(v, way)
		// (Out of its plane: put right as it goes.)
		val aside = (-dot(v, side) / STOPS).coerceIn(-LEAN * most, LEAN * most)
		val push = sqrt(most * most - aside * aside)
		val want = sqrt(gm / radius) - fast
		if (want <= 0.0) return null
		// (How long that takes, by how much of the push is left for it from holding it up.)
		var left = want / push
		var lift = 0.0
		var held = 0.0
		repeat(12) {
			val up = (6.0 * (radius - d) / (left * left) - 4.0 * rising / left + g - fast * fast / d).coerceIn(-LIFTS * push, LIFTS * push + holds(d))
			held = up.coerceIn(0.0, holds(d))
			lift = up - held
			left = 0.5 * left + 0.5 * want / sqrt(push * push - lift * lift)
		}
		val along = sqrt(push * push - lift * lift)
		return Push(DoubleArray(3) { lift * up[it] + along * way[it] + aside * side[it] }, left, held)
	}

	/**
	 * About how [rise] would leave what's on the ground at [r], to plan by before it's flown: in how many seconds it'd be round, where it'd be then,
	 * and how it'd go. How hard it's really pushed changes when and how far round that is a little; [again] puts that right.
	 */
	fun risen(r: DoubleArray, most: Double, radius: Double, clear: Double): Triple<Double, DoubleArray, DoubleArray> {
		val d = length(r)
		// (Straight up out of the shell, sped up and then falling free; the ground going round under it.)
		val enough = sqrt(2.0 * gm * max(1.0 / d - 1.0 / radius, 0.0)) * CLIMB
		val first = if (d < clear && enough > 0.0) enough / (most - gm / (d * d)) / 2 + (clear - d) / enough else 0.0
		val from = turned(r, first)
		val up = DoubleArray(3) { from[it] / d }
		val over = ground(from)
		val fast = length(over)
		val way = if (fast > 1e-12) DoubleArray(3) { over[it] / fast } else doubleArrayOf(up[2], 0.0, -up[0])
		val round = sqrt(gm / radius)
		val then = max(round - fast, 0.0) / most * SLANTS
		val angle = (fast + round) / 2 * then / radius
		val c = cos(angle); val s = sin(angle)
		return Triple(first + then, DoubleArray(3) { radius * (c * up[it] + s * way[it]) }, DoubleArray(3) { round * (c * way[it] - s * up[it]) })
	}

	/** When what's falling along [orbit] is next out the way [toward] is (or nearest that) from [from] on, of its laps the one nearest [near]. */
	fun again(orbit: Conic, toward: DoubleArray, from: Double, near: Double): Double {
		val lap = orbit.period
		if (!lap.isFinite()) return max(near, from)
		val r = DoubleArray(3)
		fun off(t: Double): Double { orbit.at(t, r, null); return -dot(r, toward) / length(r) }
		var at = (0 until LOOKS).map { from + lap * it / LOOKS }.minBy(::off)
		var by = lap / LOOKS
		repeat(30) { by /= 2; if (off(at - by) < off(at)) at -= by else if (off(at + by) < off(at)) at += by }
		return at + lap * max(ceil((from - at) / lap - 1e-9), round((near - at) / lap))
	}

	/** To be at [there] going [going] in [left] seconds, from [r] going [v]: how to push now, and at the end. */
	private fun toward(r: DoubleArray, v: DoubleArray, there: DoubleArray, going: DoubleArray, left: Double): Pair<DoubleArray, DoubleArray> {
		val now = pull(r); val then = pull(there)
		val first = DoubleArray(3); val last = DoubleArray(3)
		for (k in 0..2) {
			// (The pull turns with it as it goes round: as if evenly, so its share of where it gets to is taken off.)
			val dv = going[k] - v[k] - (now[k] + then[k]) / 2.0 * left
			val dr = there[k] - r[k] - v[k] * left - (2.0 * now[k] + then[k]) / 6.0 * left * left
			first[k] = 6.0 * dr / (left * left) - 2.0 * dv / left
			last[k] = -6.0 * dr / (left * left) + 4.0 * dv / left
		}
		return first to last
	}

	/** To come to be over [site] (a place now), going as the ground there but for [sinking] down, in [left] seconds: how to push now. */
	fun brake(r: DoubleArray, v: DoubleArray, site: DoubleArray, sinking: Double, left: Double): Push = aimed(r, v, site, sinking, left).first.let { Push(rest(r, it), left, held(r, it)) }

	/**
	 * The same held up: not as if straight there, but round over the ground and down, each evenly. Its weight, less with how fast it goes round, is what's held up,
	 * so its engine's left to stop it, however slowly: far round for a weak one. [turned] as the ground goes: what that does to it is put right too.
	 */
	private fun round(r: DoubleArray, v: DoubleArray, site: DoubleArray, sinking: Double, left: Double): Pair<DoubleArray, DoubleArray> {
		val there = turned(site, left)
		val (d, end) = length(r) to length(there)
		val up = DoubleArray(3) { r[it] / d }
		val over = ground(r)
		val (off, _) = ahead(r, site)
		val rising = dot(v, up)
		val going = DoubleArray(3) { v[it] - over[it] - rising * up[it] }
		val spin = doubleArrayOf(0.0, turn, 0.0)
		val aside = cross(spin, DoubleArray(3) { 2.0 * (v[it] - over[it]) + over[it] })
		val down = 6.0 * (end - d - rising * left) / (left * left) + 2.0 * (sinking + rising) / left
		val high = down + gm / (d * d) - dot(going, going) / d
		val first = DoubleArray(3) { 6.0 * off[it] / (left * left) - 4.0 * going[it] / left + high * up[it] + aside[it] }
		val last = -6.0 * (end - d - rising * left) / (left * left) - 4.0 * (sinking + rising) / left + gm / (end * end)
		// (That at the end along the axes there are here: as long, whichever way it's gone round to.)
		return first to DoubleArray(3) { -6.0 * off[it] / (left * left) + 2.0 * going[it] / left + last * up[it] }
	}

	/** How far it is over the ground from [r] to [site] (as that is now): the way there, and that long; and that alone. */
	private fun ahead(r: DoubleArray, site: DoubleArray): Pair<DoubleArray, Double> {
		val d = length(r)
		val up = DoubleArray(3) { r[it] / d }
		val out = dot(site, up)
		val flat = DoubleArray(3) { site[it] - out * up[it] }
		val l = length(flat)
		val far = atan2(l, out) * d
		return (if (l > 0.0) DoubleArray(3) { flat[it] / l * far } else flat) to far
	}

	private fun aimed(r: DoubleArray, v: DoubleArray, site: DoubleArray, sinking: Double, left: Double): Pair<DoubleArray, DoubleArray> {
		if (carry > 0.0) return round(r, v, site, sinking, left)
		val there = turned(site, left)
		val going = ground(there)
		val d = length(there)
		for (k in 0..2) going[k] -= sinking * there[k] / d
		return toward(r, v, there, going, left)
	}

	/** The easiest way to come so over [site] from here: how long it's to take, and the hardest it's to be pushed for it. */
	fun easiest(r: DoubleArray, v: DoubleArray, site: DoubleArray, sinking: Double, most: Double): Pair<Double, Double> {
		fun hard(left: Double) = aimed(r, v, site, sinking, left).let { (a, b) -> max(length(rest(r, a)), length(rest(if (carry > 0.0) r else turned(site, left), b))) }
		val fast = length(DoubleArray(3) { v[it] - ground(r)[it] })
		// (Held up, it could take for ever, past it and back: no longer than comes to it slowing all the way.)
		val longest = if (carry > 0.0) 3.0 * ahead(r, site).second / fast else Double.POSITIVE_INFINITY
		var best = min(fast / most, longest)
		var least = hard(best)
		var by = 1.25
		while (by > 1.0005) {
			val on = hard(best * by); val off = hard(best / by)
			if (on < least && on <= off && best * by <= longest) { best *= by; least = on } else if (off < least) { best /= by; least = off } else by = sqrt(by)
		}
		return best to least
	}

	/**
	 * When something falling along [conic] is to start braking for [site] (where it is at [t]), its engine giving [most], and how long it takes:
	 * within [within] seconds of [t]; null if it doesn't come near enough.
	 */
	fun start(conic: Conic, t: Double, site: DoubleArray, sinking: Double, most: Double, within: Double): Pair<Double, Double>? {
		val r = DoubleArray(3); val v = DoubleArray(3)
		fun at(then: Double): Pair<Double, Double> { conic.at(then, r, v); return easiest(r, v, turned(site, then - t), sinking, most) }
		val step = within / STARTS
		// (The last moment that it's still easy enough, before it's too hard: coming to it, not gone past.)
		var last: Double? = null
		for (n in 0..STARTS) {
			val then = t + n * step
			val here = at(then)
			val ahead = turned(site, then - t).let { s -> dot(DoubleArray(3) { s[it] - r[it] }, v) > 0.0 }
			if (ahead && here.second <= EASY * most) last = then
			else if (last != null) {
				var a: Double = last; var b = then
				repeat(20) { val m = (a + b) / 2; if (at(m).second <= EASY * most) a = m else b = m }
				return a to at(a).first
			}
		}
		return null
	}

	/** The burn that turns [conic]'s plane to go over [site] (where it is at [t]), leaving from [from] on, within a lap: the cheapest; when, and when it's over it. Null if it's as good as over it already. */
	fun over(conic: Conic, t: Double, from: Double, site: DoubleArray, laps: Int = 1): Triple<Burn, Double, Double>? {
		val r = DoubleArray(3); val v = DoubleArray(3)
		val lap = conic.period
		var best: Triple<Burn, Double, Double>? = null
		for (n in 0 until TURNS * laps) {
			val at = from + n * lap / TURNS
			conic.at(at, r, v)
			// (How far round to it from there, the ground turning meanwhile; no nearer than leaves time to start braking.)
			var takes = lap / 2
			var s = site
			repeat(6) {
				s = turned(site, at + takes - t)
				val north = cross(r, v).let { h -> val l = length(h); DoubleArray(3) { h[it] / l } }
				val round = atan2(dot(cross(r, s), north), dot(r, s)).let { if (it < 0) it + 2 * PI else it }
				takes = round / (2 * PI) * lap
			}
			if (takes < 0.2 * lap || takes > 0.8 * lap) continue
			val plane = cross(r, s).let { h -> if (dot(h, cross(r, v)) < 0) DoubleArray(3) { -h[it] } else h }
			val way = cross(plane, r).let { w -> val l = length(w); DoubleArray(3) { w[it] / l } }
			val up = length(r).let { d -> DoubleArray(3) { r[it] / d } }
			val rising = dot(v, up)
			val round = sqrt(max(dot(v, v) - rising * rising, 0.0))
			val dv = DoubleArray(3) { rising * up[it] + round * way[it] - v[it] }
			val (p, q, o) = Burn.axes(r, v)
			val burn = Burn(at, dot(dv, p), dot(dv, q), dot(dv, o))
			if (best == null || burn.size < best.first.size) best = Triple(burn, at, at + takes)
		}
		return best
	}

	private companion object {
		/** How much of the way up it's thrown under its own way, and how much of its push may lean and hold it up. */
		const val CLIMB = 0.8
		const val LEAN = 0.2
		const val STOPS = 4.0
		const val LIFTS = 0.9

		/** Going over the ground faster than this (of low orbit's speed), it's gone on the way it's going. */
		const val HOPS = 0.3

		/** How much longer it takes to get round for part of its push holding it up; and how many places round a lap are looked at. */
		const val SLANTS = 1.15
		const val LOOKS = 72

		/** How much of its push braking's planned with: what's over is for what goes wrong. */
		const val EASY = 0.8
		const val STARTS = 400
		const val TURNS = 90

		fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
		fun length(a: DoubleArray) = sqrt(dot(a, a))
		fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
	}
}
