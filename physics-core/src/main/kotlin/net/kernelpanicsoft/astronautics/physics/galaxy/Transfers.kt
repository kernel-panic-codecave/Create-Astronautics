package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Something falling free, to plan from: round [body], at [r] going [v] (blocks, blocks a second) at play time [t].
 */
class Falling(val body: PlayBody, val r: DoubleArray, val v: DoubleArray, val t: Double) {
	/** Where it is [later] seconds on, falling round the same body. */
	fun after(later: Double): Falling = Falling(body, DoubleArray(3), DoubleArray(3), t + later).also { Conic(r, v, body.gm, t).at(it.t, it.r, it.v) }
}

/** A way somewhere: its [burns]; when it's there ([arrives]), and round which body it ends ([round]). */
class Route(val burns: List<Burn>, val arrives: Double, val round: PlayBody) {
	/** How much it changes its velocity altogether (blocks a second). */
	val size: Double get() = burns.sumOf { it.size }
}

/**
 * Ways about [system], found for a ship's flight computer (docs/space.md: the autopilot): to a circle, to another height, to a
 * body's moon, a planet's neighbour, or out to what a body's round; to another ship. Each a few burns, all at once as [Trajectory]
 * has them, the cheapest found leaving within a lap. Where it's to come by a body it's aimed so the way as it's really flown, from one
 * body's pull to the next, passes as high over it as asked for.
 */
class Transfers(private val system: PlaySystem) {
	/** A circle made of its way at its next farthest ([high]) or nearest; null if it's never there, or it's in the ground. */
	fun circle(from: Falling, high: Boolean): Route? {
		val conic = Conic(from.r, from.v, from.body.gm, from.t)
		val distance = if (high) conic.apoapsis else conic.periapsis
		if (!distance.isFinite() || distance <= from.body.radius) return null
		val at = apsis(conic, from.t, high) ?: return null
		if (conic.periapsis <= from.body.radius && conic.reaches(from.body.radius, from.t, false) < at) return null
		return Route(listOf(round(conic, at)), at, from.body)
	}

	/** To a circle [radius] from its body's middle, from as near a circle as it's in: half round to it, from its nearest or its farthest. */
	fun height(from: Falling, radius: Double, lead: Double = 0.0): Route? {
		val conic = Conic(from.r, from.v, from.body.gm, from.t)
		if (!conic.period.isFinite() || radius <= from.body.radius) return null
		val least = from.t + lead
		// (Up from its nearest, down from its farthest; from a circle, at once.)
		val at = if (conic.eccentricity < 1e-3) least else apsis(conic, least, radius < conic.apoapsis) ?: return null
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		conic.at(at, r, v)
		val d = length(r)
		val gm = from.body.gm
		val wanted = sqrt(2.0 * gm * radius / (d * (d + radius)))
		val burn = burn(at, r, v, scaled(level(r, v), wanted))
		val on = Conic(r, scaled(level(r, v), wanted), gm, at)
		val there = at + PI * sqrt(((d + radius) / 2.0).pow(3) / gm)
		return Route(listOf(burn, round(on, there)), there, from.body)
	}

	/**
	 * To [target], round it [radius] from its middle: a moon of the body it's round, a neighbour of that round the same thing, or that
	 * thing itself; null if it's none of these (gone to by way of them: [next]), or no way's found. Not leaving before [lead] seconds on.
	 */
	fun go(from: Falling, target: PlayBody, radius: Double, lead: Double = 0.0): Route? = when {
		target === from.body -> arrive(from, radius)
		target.parent === from.body -> inward(from, target, radius, lead)
		from.body.parent == null -> null
		target === from.body.parent -> outward(from, radius, lead)
		target.parent === from.body.parent -> across(from, target, radius, lead)
		else -> null
	}

	/** Where to go first from [round] to get to [target]: it, or what it's on the way by. */
	fun next(round: PlayBody, target: PlayBody): PlayBody {
		var at: PlayBody = target
		while (true) {
			val parent = at.parent ?: break
			if (at === round || parent === round || parent === round.parent) return at
			at = parent
		}
		return if (at === round) target else round.parent ?: at
	}

	/** Already in its body's pull: made to pass [radius] from its middle if it wouldn't, and a circle of it there. */
	private fun arrive(from: Falling, radius: Double): Route? {
		val conic = Conic(from.r, from.v, from.body.gm, from.t)
		val at = conic.periapsisAt.let { if (conic.period.isFinite()) it + ceil((from.t - it) / conic.period) * conic.period else it }
		if (!(at > from.t) || conic.periapsis <= from.body.radius) return null
		return Route(listOf(round(conic, at)), at, from.body)
	}

	/**
	 * What to change now, as little as may be, for it to pass [radius] from its body's middle as it comes in: only how it goes round,
	 * not in or out. Null if it's nearer than that already or can't.
	 */
	fun trim(from: Falling, radius: Double): Burn? {
		val d = length(from.r)
		if (radius >= d) return null
		val v = passing(from.r, from.v, from.body.gm, radius) ?: return null
		return burn(from.t, from.r, from.v, v)
	}

	/** To go on to [target], a moon of what it's round, there at [arrives]: what to change now, and its circle there. */
	fun correct(from: Falling, target: PlayBody, radius: Double, arrives: Double): Route? {
		if (target.parent !== from.body || arrives <= from.t) return null
		return aim(from, from.t, arrives, target, radius) { aimed ->
			val (v, _) = Lambert.solve(from.r, aimed, arrives - from.t, from.body.gm, north(from.r, from.v)) ?: return@aim null
			burn(from.t, from.r, from.v, v)
		}?.let { (burn, path) -> arriving(listOf(burn), path, target) }
	}

	// --- To a moon of what it's round ---

	private fun inward(from: Falling, target: PlayBody, radius: Double, lead: Double): Route? {
		val conic = Conic(from.r, from.v, from.body.gm, from.t)
		val orbit = target.orbit ?: return null
		val span = leaving(from, conic, lead) ?: return null
		val north = north(from.r, from.v)
		val gm = from.body.gm
		val there = DoubleArray(3)
		val going = DoubleArray(3)
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		val half = PI * sqrt(((length(from.r) + orbit.a) / 2.0).pow(3) / gm)
		fun cost(at: Double, takes: Double): Double {
			if (at < span.start || at > span.endInclusive || takes <= 0.0) return Double.POSITIVE_INFINITY
			conic.at(at, r, v)
			orbit.position(at + takes, there)
			orbit.velocity(at + takes, going)
			val (v1, v2) = Lambert.solve(r, there, takes, gm, north) ?: return Double.POSITIVE_INFINITY
			if (grounded(r, v1, gm, takes, from.body.radius)) return Double.POSITIVE_INFINITY
			return apart(v1, v) + capture(target, radius, apart(v2, going))
		}
		val (at, takes) = cheapest(span, 0.25 * half, 1.6 * half, cost = ::cost) ?: return null
		conic.at(at, r, v)
		val (burn, path) = aim(from, at, at + takes, target, radius) { aimed ->
			Lambert.solve(r, aimed, takes, gm, north)?.let { burn(at, r, v, it.first) }
		} ?: return null
		return arriving(listOf(burn), path, target)
	}

	// --- To a neighbour, round the same thing ---

	/** The best of leaving at once or waiting, up to till the two are again as they are now: how long that and the way take counts too ([SOON]). */
	private fun across(from: Falling, target: PlayBody, radius: Double, lead: Double): Route? {
		val round = from.body.parent ?: return null
		val orbit = target.orbit ?: return null
		val own = from.body.orbit ?: return null
		val here = DoubleArray(3)
		val with = DoubleArray(3)
		val there = DoubleArray(3)
		val going = DoubleArray(3)
		own.position(from.t, here)
		own.velocity(from.t, with)
		val north = north(here, with)
		val half = PI * sqrt(((own.a + orbit.a) / 2.0).pow(3) / round.gm)
		val low = sqrt(from.body.gm / length(from.r))
		fun cost(wait: Double, takes: Double): Double {
			val at = from.t + lead + wait
			own.position(at, here)
			own.velocity(at, with)
			orbit.position(at + takes, there)
			orbit.velocity(at + takes, going)
			val (v1, v2) = Lambert.solve(here, there, takes, round.gm, north) ?: return Double.POSITIVE_INFINITY
			if (grounded(here, v1, round.gm, takes, 1.5 * round.radius)) return Double.POSITIVE_INFINITY
			return capture(from.body, length(from.r), apart(v1, with)) + capture(target, radius, apart(v2, going)) + SOON * low * (wait + takes) / half
		}
		// (Not bound, it's leaving as it is; else it may wait.)
		val again = if (Conic(from.r, from.v, from.body.gm, from.t).let { it.period.isFinite() && it.apoapsis < from.body.reach }) min(2.0 * PI / abs(own.motion - orbit.motion), 4.0 * half) else 0.0
		var best = Double.POSITIVE_INFINITY
		var wait = 0.0
		var takes = 0.0
		for (m in 0..(if (again > 0.0) WAITS else 0)) for (n in 0..LOOKS) {
			val w = again * m / WAITS
			val t = 0.05 * half * (2.0 / 0.05).pow(n / LOOKS.toDouble())
			val c = cost(w, t)
			if (c < best) { best = c; wait = w; takes = t }
		}
		if (best.isInfinite()) return null
		val start = from.after(wait)
		val conic = Conic(start.r, start.v, start.body.gm, start.t)
		val span = leaving(start, conic, lead) ?: return null
		own.position(span.start, here)
		own.velocity(span.start, with)
		val arrives = span.start + takes
		var leave: Double? = null
		val out = (Lambert.solve(here, DoubleArray(3).also { orbit.position(arrives, it) }, takes, round.gm, north) ?: return null).first
		val away = DoubleArray(3) { out[it] - with[it] }
		val (burn, path) = aim(start, span.start, arrives, target, radius) { aimed ->
			eject(start, conic, span, away, leave) { r, _, t -> Lambert.solve(r, aimed, arrives - t, round.gm, north)?.first }?.also { leave = it.time }
		} ?: return null
		return arriving(listOf(burn), path, target)
	}

	// --- Out to what its body's round ---

	private fun outward(from: Falling, radius: Double, lead: Double): Route? {
		val round = from.body.parent ?: return null
		val own = from.body.orbit ?: return null
		val conic = Conic(from.r, from.v, from.body.gm, from.t)
		val span = leaving(from, conic, lead) ?: return null
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		own.position(span.start, r)
		own.velocity(span.start, v)
		val d = length(r)
		if (radius >= d) return null
		val slow = scaled(level(r, v), sqrt(2.0 * round.gm * radius / (d * (d + radius))))
		val burn = eject(from, conic, span, DoubleArray(3) { slow[it] - v[it] }, null) { at, going, _ -> passing(at, going, round.gm, radius) } ?: return null
		val path = follow(from, listOf(burn))
		val arc = path.arcs.firstOrNull { it.body === round } ?: return null
		var at = arc.conic.periapsisAt
		if (arc.conic.period.isFinite()) while (at < arc.from) at += arc.conic.period
		// (Out the far side again, to what that's round, before it's there: not a way home.)
		if (at < arc.from || at > arc.to && arc.end != Trajectory.End.LAP) return null
		return Route(listOf(burn, round(arc.conic, at)), at, round)
	}

	// --- To another ship ---

	/**
	 * Another ship to come to: falling along [other] round the same body, by everyone's time, which is [now] as it's [t] for the one to come to it.
	 * That one may be run fast as it coasts, the other going on as it was: coasting so many seconds takes it [coast] of everyone's.
	 * On the last of more than one coast [slack] seconds more are reckoned with, to be waited out so that it's there when it should be ([meets]: when that
	 * is by everyone's time, once it's settled).
	 */
	class Mark(private val other: Conic, private val t: Double, private val now: Double = t, private val slack: Double = 0.0, private val meets: Double? = null, private val coast: (Double) -> Double = { it }) {
		val period: Double get() = other.period

		/** The same, come to at [meets] by everyone's time. */
		fun by(meets: Double?): Mark = Mark(other, t, now, slack, meets, coast)

		/** The same, come to by one that isn't run fast. */
		fun plain(): Mark = Mark(other, t, now)

		/** Where it is and how it's going, after coasting to each of [stops] in turn. */
		fun at(r: DoubleArray, v: DoubleArray, vararg stops: Double) {
			other.at(time(*stops), r, v)
		}

		/** When that is, by everyone's time. */
		fun time(vararg stops: Double): Double {
			if (meets != null && stops.size > 1) return meets
			var from = t
			var then = now
			for (stop in stops) { then += coast(stop - from); from = stop }
			return if (stops.size > 1) then + slack else then
		}
	}

	/**
	 * To be [stand] short of [other], going as it goes: to it and stopped by it; the cheapest leaving within [PATIENCE] laps, the sooner the better
	 * ([LAP]), and there within one more, never nearer the middle than [floor].
	 */
	fun meet(from: Falling, other: Mark, stand: Double = 0.0, floor: Double = from.body.radius, lead: Double = 0.0): Route? {
		val conic = Conic(from.r, from.v, from.body.gm, from.t)
		val span = leaving(from, conic, lead, PATIENCE) ?: return null
		val waits = if (conic.period.isFinite()) LAP * sqrt(from.body.gm / length(from.r)) / conic.period else 0.0
		val lap = min(max(conic.period, if (other.period.isFinite()) other.period else 0.0), 50.0 * PI * sqrt(length(from.r).pow(3) / from.body.gm))
		fun cost(at: Double, takes: Double): Double =
			if (at < span.start || at > span.endInclusive || takes <= 0.0) Double.POSITIVE_INFINITY else between(from, conic, other, at, takes, 0.0, floor)?.let { it.cost + waits * (at - span.start) } ?: Double.POSITIVE_INFINITY
		val (at, takes) = cheapest(span, 0.02 * lap, 0.98 * lap, PATIENCE * LEAVES, ::cost) ?: return null
		return between(from, conic, other, at, takes, stand, floor)?.route
	}

	/** From near [other], or on the way to it: leaving at [at], [stand] short of it [takes] seconds after and stopped there; null if that's through the ground. */
	fun close(from: Falling, other: Mark, at: Double, takes: Double, stand: Double, floor: Double = from.body.radius): Route? =
		between(from, Conic(from.r, from.v, from.body.gm, from.t), other, at, takes, stand, floor)?.route

	private class Between(val route: Route, val cost: Double)

	private fun between(from: Falling, conic: Conic, other: Mark, at: Double, takes: Double, stand: Double, floor: Double): Between? {
		val r = DoubleArray(3); val v = DoubleArray(3); val there = DoubleArray(3); val going = DoubleArray(3)
		conic.at(at, r, v)
		other.at(there, going, at, at + takes)
		val gm = from.body.gm
		val north = north(from.r, from.v)
		var (v1, v2) = Lambert.solve(r, there, takes, gm, north) ?: return null
		if (stand > 0.0) {
			// (Short of it by the way it's come to.)
			val by = DoubleArray(3) { v2[it] - going[it] }.let { d -> if (length(d) > 0.0) scaled(d, -stand) else DoubleArray(3) }
			for (k in 0..2) there[k] += by[k]
			val again = Lambert.solve(r, there, takes, gm, north) ?: return null
			v1 = again.first; v2 = again.second
		}
		if (grounded(r, v1, gm, takes, floor)) return null
		return Between(Route(listOf(burn(at, r, v, v1), burn(at + takes, there, v2, going)), at + takes, from.body), apart(v1, v) + apart(v2, going))
	}

	// --- How they're found ---

	/** When it may leave: from [lead] seconds on for a lap (or [laps]), or till it's out of its body's pull or in the ground. */
	private fun leaving(from: Falling, conic: Conic, lead: Double, laps: Int = 1): ClosedFloatingPointRange<Double>? {
		val start = from.t + lead
		var end = start + if (conic.period.isFinite()) laps * conic.period else Double.POSITIVE_INFINITY
		end = min(end, conic.reaches(from.body.radius, from.t, false))
		if (from.body.reach < Double.MAX_VALUE) end = min(end, conic.reaches(from.body.reach, from.t, true))
		if (!end.isFinite()) end = start + 2.0 * PI * sqrt(length(from.r).pow(3) / from.body.gm)
		return if (end > start) start..end else null
	}

	/** The cheapest of a way leaving within [span] and taking from [least] to [most]: the best few of a grid of them, each made better step by step. */
	private fun cheapest(span: ClosedFloatingPointRange<Double>, least: Double, most: Double, leaves: Int = LEAVES, cost: (Double, Double) -> Double): Pair<Double, Double>? {
		val wide = (span.endInclusive - span.start) / leaves
		val long = (most - least) / LOOKS
		val seen = ArrayList<Triple<Double, Double, Double>>()
		for (i in 0..leaves) for (j in 0..LOOKS) {
			val at = span.start + i * wide
			val takes = least + j * long
			cost(at, takes).takeIf { it.isFinite() }?.let { seen += Triple(at, takes, it) }
		}
		return seen.sortedBy { it.third }.take(TRIES).map { (a, b, c) ->
			var at = a
			var takes = b
			var best = c
			var step = 1.0
			var tries = 0
			while (step > 1e-5 && tries++ < BETTER) {
				var better = false
				for ((i, j) in ROUND) {
					val x = at + i * step * wide
					val y = takes + j * step * long
					if (y < 0.5 * least || y > 1.2 * most) continue
					val here = cost(x, y)
					if (here < best * (1.0 - 1e-9)) { best = here; at = x; takes = y; better = true }
				}
				if (!better) step *= 0.5
			}
			Triple(at, takes, best)
		}.minByOrNull { it.third }?.let { it.first to it.second }
	}

	/**
	 * The burn, by [leave] for the place it's aimed at, whose way as it's really flown passes [radius] from [target]'s middle, going
	 * round it as it goes round its own parent; and that way. Aimed at its middle first, as if it didn't pull, [arrives] then; then by
	 * how far off its mark each try comes into its reach (Broyden's method).
	 */
	private fun aim(from: Falling, at: Double, arrives: Double, target: PlayBody, radius: Double, leave: (DoubleArray) -> Burn?): Pair<Burn, Trajectory>? {
		val orbit = target.orbit ?: return null
		val middle = DoubleArray(3).also { orbit.position(arrives, it) }
		val with = DoubleArray(3).also { orbit.velocity(arrives, it) }
		val north = north(middle, with)
		class Try(val burn: Burn, val path: Trajectory, val off: DoubleArray, val going: DoubleArray, val nearest: Double)
		fun attempt(by: DoubleArray): Try? {
			val burn = leave(DoubleArray(3) { middle[it] + by[it] }) ?: return null
			val path = follow(from, listOf(burn))
			val arc = path.arcs.drop(path.burnt).firstOrNull { it.body === target } ?: return null
			val r = DoubleArray(3)
			val v = DoubleArray(3)
			arc.conic.at(arc.from, r, v)
			// (How far to the side of its middle it comes in, and how far it should to pass at its height.)
			val speed = length(v)
			val along = dot(r, v) / speed
			val wide = max(speed * speed + 2.0 * target.gm * (1.0 / radius - 1.0 / length(r)), 0.0)
			val aside = min(radius * sqrt(wide) / speed, 0.95 * target.reach)
			val spin = dot(north, v) / speed
			val round = DoubleArray(3) { north[it] - spin * v[it] / speed }.let { if (length(it) < 1e-6) north(r, v) else scaled(it, 1.0) }
			val side = cross(v, round).let { scaled(it, aside) }
			return Try(burn, path, DoubleArray(3) { r[it] - along * v[it] / speed - side[it] }, v, arc.conic.periapsis)
		}
		var best = attempt(DoubleArray(3)) ?: return null
		// (Two ways across how it comes, aimed along; what comes of each.)
		val one = scaled(cross(best.going, if (abs(dot(best.going, north)) < 0.9 * length(best.going)) north else middle), 1.0)
		val two = scaled(cross(best.going, one), 1.0)
		fun flat(a: DoubleArray) = doubleArrayOf(dot(a, one), dot(a, two))
		val by = DoubleArray(2)
		var miss = flat(best.off)
		val nudge = 0.02 * target.reach
		val j = Array(2) { DoubleArray(2) }
		for (k in 0..1) {
			val axis = if (k == 0) one else two
			val tried = attempt(DoubleArray(3) { nudge * axis[it] })?.let { flat(it.off) }
			for (i in 0..1) j[i][k] = if (tried == null) (if (i == k) 1.0 else 0.0) else (tried[i] - miss[i]) / nudge
		}
		var tries = 0
		while (tries++ < AIMS && abs(best.nearest - radius) > CLOSE * radius) {
			val det = j[0][0] * j[1][1] - j[0][1] * j[1][0]
			if (abs(det) < 1e-12) break
			val step = doubleArrayOf(-(j[1][1] * miss[0] - j[0][1] * miss[1]) / det, -(j[0][0] * miss[1] - j[1][0] * miss[0]) / det)
			var scale = 1.0
			var next: Try? = null
			// (Off it altogether: half as far.)
			while (next == null && scale > 0.01) {
				next = attempt(DoubleArray(3) { (by[0] + scale * step[0]) * one[it] + (by[1] + scale * step[1]) * two[it] })
				if (next == null) scale *= 0.5
			}
			next ?: break
			for (i in 0..1) step[i] *= scale
			val then = flat(next.off)
			val l = step[0] * step[0] + step[1] * step[1]
			if (l > 0.0) for (i in 0..1) {
				val out = (then[i] - miss[i] - j[i][0] * step[0] - j[i][1] * step[1]) / l
				for (k in 0..1) j[i][k] += out * step[k]
			}
			for (i in 0..1) by[i] += step[i]
			miss = then
			best = next
		}
		return if (abs(best.nearest - radius) < 100 * CLOSE * radius) best.burn to best.path else null
	}

	/**
	 * The cheapest burn within [span] (or near [about]) that has it leave its body going [away] from it, then as [wanted] would have it
	 * go from where, how and when it's really out of its pull (from its parent).
	 */
	private fun eject(from: Falling, conic: Conic, span: ClosedFloatingPointRange<Double>, away: DoubleArray, about: Double?, wanted: (DoubleArray, DoubleArray, Double) -> DoubleArray?): Burn? {
		val gm = from.body.gm
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		fun leave(at: Double, out: DoubleArray): DoubleArray? {
			conic.at(at, r, v)
			val fast = length(out)
			val d = length(r)
			val turn = dot(r, out) / (d * fast)
			if (1.0 + turn < 1e-6) return null
			// (Battin: how something goes at r to end up going so, far out.)
			val k = sqrt(gm / (d * (1.0 + turn)) + fast * fast / 4.0)
			val to = DoubleArray(3) { (k + fast / 2.0) * out[it] / fast + (k - fast / 2.0) * r[it] / d }
			return to.takeIf { dot(r, to) >= 0.0 || Conic(r, to, gm, at).periapsis > 1.0001 * from.body.radius }
		}
		fun cost(at: Double, out: DoubleArray) = leave(at, out)?.let { apart(it, v) } ?: Double.POSITIVE_INFINITY
		val out = away.copyOf()
		var burn: Burn? = null
		var time = about
		repeat(TURNS) {
			val wide = span.endInclusive - span.start
			val lo = if (time == null) span.start else max(span.start, time!! - 0.05 * wide)
			val hi = if (time == null) span.endInclusive else min(span.endInclusive, time!! + 0.05 * wide)
			val steps = if (time == null) 240 else 24
			val near = (0..steps).map { lo + it * (hi - lo) / steps }.minByOrNull { cost(it, out) } ?: return null
			var a = max(lo, near - (hi - lo) / steps)
			var b = min(hi, near + (hi - lo) / steps)
			repeat(40) { val m = a + (b - a) / 3; val n = b - (b - a) / 3; if (cost(m, out) < cost(n, out)) b = n else a = m }
			val at = 0.5 * (a + b)
			val to = leave(at, out) ?: return burn
			time = at
			burn = burn(at, r, v, to)
			val path = follow(from, listOf(burn!!))
			val arc = path.arcs.drop(path.burnt).firstOrNull { it.body === from.body.parent } ?: return null
			val there = DoubleArray(3)
			val going = DoubleArray(3)
			arc.conic.at(arc.from, there, going)
			val right = wanted(there, going, arc.from) ?: return null
			val short = DoubleArray(3) { right[it] - going[it] }
			if (length(short) < 1e-7 * length(going)) return burn
			for (k in 0..2) out[k] += short[k]
		}
		return burn
	}

	/** [burns], and a circle made round [target] where [path] passes nearest it. */
	internal fun arriving(burns: List<Burn>, path: Trajectory, target: PlayBody): Route? {
		val arc = path.arcs.drop(path.burnt).firstOrNull { it.body === target } ?: return null
		val at = arc.conic.periapsisAt
		if (at < arc.from || arc.conic.periapsis <= target.radius) return null
		return Route(burns + round(arc.conic, at), at, target)
	}

	internal fun follow(from: Falling, burns: List<Burn> = emptyList()) = Trajectory(system, from.body, from.r, from.v, from.t, burns, 3)

	/** The burn that makes a circle of [conic] at [at], where it's neither coming nearer nor going farther. */
	internal fun round(conic: Conic, at: Double): Burn {
		val r = DoubleArray(3)
		val v = DoubleArray(3)
		conic.at(at, r, v)
		return burn(at, r, v, scaled(level(r, v), sqrt(conic.gm / length(r))))
	}

	/** When [conic]'s next at its farthest ([high]) or nearest after [after]. */
	private fun apsis(conic: Conic, after: Double, high: Boolean): Double? {
		if (!conic.period.isFinite()) return conic.periapsisAt.takeIf { !high && it >= after }
		val at = conic.periapsisAt + if (high) conic.period / 2.0 else 0.0
		return at + ceil((after - at) / conic.period) * conic.period
	}

	/** How much it takes to stop round [body], [radius] from its middle, come from far off at [fast]. */
	private fun capture(body: PlayBody, radius: Double, fast: Double): Double = sqrt(fast * fast + 2.0 * body.gm / radius) - sqrt(body.gm / radius)

	/** Going [v] at [r], changed only in how fast it goes round, so it passes [radius] from the middle; null if it can't be. */
	private fun passing(r: DoubleArray, v: DoubleArray, gm: Double, radius: Double): DoubleArray? {
		val d = length(r)
		if (radius >= d) return null
		val out = dot(r, v) / d
		val round = sqrt((2.0 * gm * (1.0 / radius - 1.0 / d) + out * out) / (d * d / (radius * radius) - 1.0))
		val way = level(r, v)
		return DoubleArray(3) { out * r[it] / d + round * way[it] }
	}

	/** Whether what leaves [r] going [v] is within [floor] of the middle before [takes] seconds on. */
	private fun grounded(r: DoubleArray, v: DoubleArray, gm: Double, takes: Double, floor: Double): Boolean {
		val conic = Conic(r, v, gm, 0.0)
		return conic.periapsis < floor && conic.reaches(floor, 0.0, false) < takes
	}

	private fun burn(at: Double, r: DoubleArray, v: DoubleArray, to: DoubleArray): Burn {
		val (p, n, o) = Burn.axes(r, v)
		val d = DoubleArray(3) { to[it] - v[it] }
		return Burn(at, dot(d, p), dot(d, n), dot(d, o))
	}

	private companion object {
		/** How many times a lap, and lengths of way, are looked at; how many of the best are made better, and how. */
		const val LEAVES = 48
		const val LOOKS = 60
		const val TRIES = 4
		const val BETTER = 200

		/** How many laps it's waited to set off to another ship, and what one's worth (of how fast it goes round). */
		const val PATIENCE = 8
		const val LAP = 0.01

		/** How many waits are looked at before going to another planet, and what as long as the cheapest way there is worth (of how fast it goes round low). */
		const val WAITS = 80
		const val SOON = 2.5
		val ROUND = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, -1 to -1, 1 to -1, -1 to 1)

		/** How many tries aiming takes at most, and how near its height (of it) is near enough; and leaving a body. */
		const val AIMS = 24
		const val CLOSE = 1e-4
		const val TURNS = 16

		fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
		fun length(a: DoubleArray) = sqrt(dot(a, a))
		fun apart(a: DoubleArray, b: DoubleArray) = length(DoubleArray(3) { a[it] - b[it] })
		fun scaled(a: DoubleArray, to: Double) = length(a).let { l -> DoubleArray(3) { a[it] / l * to } }
		fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

		/** The way something at [r] going [v] goes round: its orbit's north; any, going straight up or down. */
		fun north(r: DoubleArray, v: DoubleArray): DoubleArray = Burn.axes(r, v)[1]

		/** The way it goes round, level: no part of it in or out. */
		fun level(r: DoubleArray, v: DoubleArray): DoubleArray = scaled(cross(north(r, v), r), 1.0)
	}
}
