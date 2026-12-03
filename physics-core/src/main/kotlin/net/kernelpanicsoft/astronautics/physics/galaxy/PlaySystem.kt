package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How a star system's laid out for play, as KSP lays out its own: its planets where they are (at [blocksPerAu]), its
 * clock slowed so a year at 1 AU round a sun takes [yearSeconds]; globes far bigger than true (as the square root of
 * their size), and each world heavy enough to be orbited round its globe; moons spread out round their planets to fit.
 * Kepler holds throughout, at the play scale: every orbit here is one a ship can fly. Blocks, seconds; a body's pull is
 * its GM (blocks³/s²: its acceleration at r, GM/r²).
 */
class PlayScale(val blocksPerAu: Double = BLOCKS_PER_AU, val yearSeconds: Double = 3600.0) {
	/** A sun's GM at this scale: 1 AU round it in a year, 4π² a³ / P². */
	val sunPull: Double = 4.0 * PI * PI * blocksPerAu * blocksPerAu * blocksPerAu / (yearSeconds * yearSeconds)

	companion object {
		/** Blocks per AU in a system's dimension. */
		const val BLOCKS_PER_AU = 2000.0

		/** A body of Earth's radius's globe (blocks); others as the square root of their size. */
		const val EARTH_GLOBE = 24.0

		/** A star of the Sun's radius's globe (blocks); others as the square root of their size. */
		const val SUN_GLOBE = 37.0

		/** How far out (globe radii) a planet's sphere of influence reaches at least; a moon's (enough to orbit it). */
		const val PLANET_REACH = 10.0
		const val MOON_REACH = 2.0

		/** Each moon at least this much farther out than the one inside it (their orbits clear of each other). */
		const val MOON_SPACING = 1.2
	}
}

/**
 * A body laid out for play: its [path] ("" a star's: [star] its index), its globe's [radius] and its pull [gm], its
 * [orbit] round its [parent] (null for the primary star; companions' come from the system: [PlaySystem.position]), and
 * how far its pull rules ([reach]: its sphere of influence, Laplace's, a (m/M)^(2/5)).
 */
class PlayBody(
	val path: String,
	val name: String,
	val body: Body?,
	val star: Int,
	val radius: Double,
	val gm: Double,
	val orbit: PlayOrbit?,
	val parent: PlayBody?,
	val reach: Double,
) {
	override fun toString(): String = name
}

/**
 * [system] laid out at [scale] (PlayScale): its stars and every planet and moon, each a [PlayBody], their places and
 * velocities at a play time (seconds) in its dimension's blocks (the primary star at the origin, the system's plane x-z,
 * y north).
 */
class PlaySystem(val system: StarSystem, val scale: PlayScale) {
	/** Its stars (the primary first) and then each planet and its moons. */
	val bodies: List<PlayBody>

	/** Its stars. */
	val stars: List<PlayBody>

	init {
		val star = system.star
		val list = ArrayList<PlayBody>()
		val starMasses = listOf(star.mass) + star.companions.map { it.mass }
		val starRadii = listOf(star.radius) + star.companions.map { it.radius }
		// (Its globe as the square root of its size, but inside the innermost orbit's periapsis, well clear.)
		val innermost = system.planets.minOfOrNull { it.orbit.a * (1.0 - it.orbit.e) * scale.blocksPerAu } ?: Double.MAX_VALUE
		val primary = maxOf(if (star.companions.firstOrNull()?.orbit?.let { it.a < 2.0 } == true) star.totalMass else star.mass, 0.05)
		for ((k, mass) in starMasses.withIndex()) {
			val globe = min(PlayScale.SUN_GLOBE * sqrt(max(starRadii[k], 1e-6)), 0.3 * innermost)
			list += PlayBody("", system.starNames[k], null, k, max(globe, 1.0), scale.sunPull * mass, null, null, Double.MAX_VALUE)
		}
		stars = list.toList()
		val sunPull = scale.sunPull * primary
		for (planet in system.planets) {
			val o = planet.orbit
			val a = o.a * scale.blocksPerAu
			// (Inside a twentieth of its orbit: hot giants don't swallow their stars.)
			val radius = min(PlayScale.EARTH_GLOBE * sqrt(planet.radius), 0.05 * a * (1.0 - o.e))
			// (Its true share of the star's pull, but enough to hold things round its globe, and its moons, spaced, inside
			// half its reach.)
			val wanted = max(PlayScale.PLANET_REACH, 6.0 * PlayScale.MOON_SPACING.pow(max(planet.moons.size - 1, 0).toDouble())) * radius
			val gm = max(sunPull * planet.mass * StarSystem.EARTH_MASS / primary, sunPull * (wanted / a).pow(2.5))
			val orbit = PlayOrbit(a, o.e, o.i, o.node, o.periapsis, o.meanAnomaly, scale.sunPull * (o.primaryMass + o.bodyMass))
			val reach = a * (gm / sunPull).pow(0.4)
			val played = PlayBody(planet.path, planet.name, planet, -1, radius, gm, orbit, list[0], reach)
			list += played
			list += moons(planet, played)
		}
		bodies = list
	}

	/**
	 * [planet]'s moons round [played]: in their true order and spacing (by the log of their distances), from three globe
	 * radii out to half its reach, each at least MOON_SPACING farther than the last; their orbits kept from crossing
	 * (eccentricities at most a third of the gap's share) and their globes from touching; each as heavy as it is, or
	 * enough to hold things round its globe.
	 */
	private fun moons(planet: Body, played: PlayBody): List<PlayBody> {
		if (planet.moons.isEmpty()) return emptyList()
		val near = 3.0 * played.radius
		val far = max(0.5 * played.reach, near * PlayScale.MOON_SPACING.pow(max(planet.moons.size - 1, 0).toDouble()))
		val order = planet.moons.indices.sortedBy { planet.moons[it].orbit.a }
		val logs = order.map { ln(planet.moons[it].orbit.a) }
		val lo = logs.first()
		val hi = logs.last()
		// (Their places by the log of their true distances, then spread apart where they're too close.)
		val places = DoubleArray(order.size) { k -> if (hi - lo < 1e-9) 0.5 else (logs[k] - lo) / (hi - lo) }
		val step = if (order.size > 1) ln(PlayScale.MOON_SPACING) / ln(far / near) else 0.0
		for (k in 1 until places.size) places[k] = max(places[k], places[k - 1] + step)
		val shift = max(places.lastOrNull() ?: 0.0, 1.0) - 1.0
		val distances = DoubleArray(order.size) { k -> near * exp((places[k] - shift * k / max(order.size - 1, 1)) * ln(far / near)) }
		val result = arrayOfNulls<PlayBody>(planet.moons.size)
		for ((k, index) in order.withIndex()) {
			val moon = planet.moons[index]
			val a = distances[k]
			val o = moon.orbit
			// (Its neighbours' share of the gaps: no farther in or out than a third of each.)
			val inside = if (k > 0) a - distances[k - 1] else a - played.radius
			val outside = if (k < order.size - 1) distances[k + 1] - a else a
			val gap = min(inside, outside)
			val e = min(o.e, gap / (3.0 * a))
			// (Its globe as the square root of its size, inside a fifth of its distance and a fifth of its gaps.)
			val radius = max(min(PlayScale.EARTH_GLOBE * sqrt(moon.radius), min(0.2 * a, 0.2 * gap)), 0.5)
			val gm = max(played.gm * moon.mass / planet.mass, played.gm * (PlayScale.MOON_REACH * radius / a).pow(2.5))
			val orbit = PlayOrbit(a, e, o.i, o.node, o.periapsis, o.meanAnomaly, played.gm + gm)
			result[index] = PlayBody(moon.path, moon.name, moon, -1, radius, gm, orbit, played, a * (gm / played.gm).pow(0.4))
		}
		return result.map { it!! }
	}

	/** The body at [path] ("" the primary star), or null. */
	fun body(path: String): PlayBody? = bodies.firstOrNull { it.path == path && it.star <= 0 }

	/** [body]'s place at play time [t] (seconds), blocks, into [out]. */
	fun position(body: PlayBody, t: Double, out: DoubleArray) {
		if (body.star >= 0) {
			system.starPosition(body.star, t / scale.yearSeconds, out)
			for (k in 0..2) out[k] *= scale.blocksPerAu
			return
		}
		body.orbit!!.position(t, out)
		val parent = body.parent ?: return
		if (parent.star == 0) return
		val at = DoubleArray(3)
		position(parent, t, at)
		for (k in 0..2) out[k] += at[k]
	}

	/** [body]'s velocity at play time [t], blocks/s, into [out]. */
	fun velocity(body: PlayBody, t: Double, out: DoubleArray) {
		if (body.star >= 0) {
			// (A companion's, by its places a moment either side.)
			val a = DoubleArray(3)
			val b = DoubleArray(3)
			val dt = 1.0
			position(body, t - dt, a)
			position(body, t + dt, b)
			for (k in 0..2) out[k] = (b[k] - a[k]) / (2.0 * dt)
			return
		}
		body.orbit!!.velocity(t, out)
		val parent = body.parent ?: return
		if (parent.star == 0) return
		val at = DoubleArray(3)
		velocity(parent, t, at)
		for (k in 0..2) out[k] += at[k]
	}

	/**
	 * The pull at [x] (blocks) at play time [t], blocks/s², into [out]: every body's, GM/r² (softened a tenth into its
	 * globe), as weak-field GR has it on a slow body at a light speed of [c] blocks/s: times 1 + 6Φ, Φ the potential
	 * there (−Σ GM/c²r); infinite [c], Newton's. Returns the nearest globe's surface's distance (negative inside one).
	 */
	fun acceleration(x: DoubleArray, t: Double, out: DoubleArray, c: Double = Double.POSITIVE_INFINITY): Double {
		val at = DoubleArray(3)
		out[0] = 0.0; out[1] = 0.0; out[2] = 0.0
		var phi = 0.0
		var clearance = Double.MAX_VALUE
		for (body in bodies) {
			position(body, t, at)
			val dx = at[0] - x[0]; val dy = at[1] - x[1]; val dz = at[2] - x[2]
			val r2 = dx * dx + dy * dy + dz * dz
			val eps = 0.1 * body.radius
			val soft = r2 + eps * eps
			val k = body.gm / (soft * sqrt(soft))
			out[0] += k * dx; out[1] += k * dy; out[2] += k * dz
			phi -= body.gm / sqrt(soft)
			clearance = min(clearance, sqrt(r2) - body.radius)
		}
		val factor = 1.0 + 6.0 * phi / (c * c)
		for (k in 0..2) out[k] *= factor
		return clearance
	}

	/**
	 * The body whose pull rules at [x] (blocks) at play time [t]: the smallest whose sphere of influence it's in (a
	 * moon's inside its planet's, a planet's inside its star's); the primary star outside them all.
	 */
	fun dominant(x: DoubleArray, t: Double): PlayBody {
		val at = DoubleArray(3)
		var best = bodies[0]
		for (body in bodies) {
			if (body.star >= 0) continue
			position(body, t, at)
			val d = sqrt((x[0] - at[0]) * (x[0] - at[0]) + (x[1] - at[1]) * (x[1] - at[1]) + (x[2] - at[2]) * (x[2] - at[2]))
			if (d < body.reach && body.reach < best.reach) best = body
		}
		return best
	}
}

/**
 * A Keplerian orbit in play units (blocks, seconds), round a pull of [gm] (blocks³/s²): as [KeplerOrbit], its place and
 * velocity a pure function of time.
 */
class PlayOrbit(val a: Double, val e: Double, val i: Double, val node: Double, val periapsis: Double, val meanAnomaly: Double, val gm: Double) {
	/** Its mean motion (rad/s) and period (s). */
	val motion: Double = sqrt(gm / (a * a * a))
	val period: Double = 2.0 * PI / motion

	/** Its place at [t] relative to its primary, into [out]. */
	fun position(t: Double, out: DoubleArray) {
		val big = KeplerOrbit.eccentricAnomaly(meanAnomaly + motion * t, e)
		KeplerOrbit.orient(a * (cos(big) - e), a * sqrt(1.0 - e * e) * sin(big), i, node, periapsis, out)
	}

	/** Its velocity at [t] relative to its primary, into [out]. */
	fun velocity(t: Double, out: DoubleArray) {
		val big = KeplerOrbit.eccentricAnomaly(meanAnomaly + motion * t, e)
		val rate = motion / (1.0 - e * cos(big))
		KeplerOrbit.orient(-a * sin(big) * rate, a * sqrt(1.0 - e * e) * cos(big) * rate, i, node, periapsis, out)
	}
}

/**
 * An orbit as a body's place [r] and velocity [v] round a pull of [gm] make it (blocks, seconds), its osculating
 * elements: semi-major axis (negative: unbound), eccentricity, inclination to the system's plane, how near and far it
 * goes ([periapsis], [apoapsis]: infinite unbound), its period, and how long till each apsis.
 */
class OrbitState(r: DoubleArray, v: DoubleArray, val gm: Double) {
	val distance: Double = sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2])
	val speed: Double = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

	/** Its specific energy, v²/2 − GM/r: negative bound. */
	val energy: Double = 0.5 * speed * speed - gm / distance

	val a: Double = -gm / (2.0 * energy)
	val e: Double
	val inclination: Double
	val periapsis: Double
	val apoapsis: Double
	val period: Double
	val toPeriapsis: Double
	val toApoapsis: Double

	init {
		// (Its angular momentum h = r × v; eccentricity vector (v × h)/GM − r̂.)
		val h = doubleArrayOf(r[1] * v[2] - r[2] * v[1], r[2] * v[0] - r[0] * v[2], r[0] * v[1] - r[1] * v[0])
		val hl = sqrt(h[0] * h[0] + h[1] * h[1] + h[2] * h[2])
		val vh = doubleArrayOf(v[1] * h[2] - v[2] * h[1], v[2] * h[0] - v[0] * h[2], v[0] * h[1] - v[1] * h[0])
		val ev = DoubleArray(3) { vh[it] / gm - r[it] / distance }
		e = sqrt(ev[0] * ev[0] + ev[1] * ev[1] + ev[2] * ev[2])
		// (The plane's north is y: the system's turning's sense; h along −y is prograde as the planets go.)
		inclination = if (hl < 1e-12) 0.0 else acos((-h[1] / hl).coerceIn(-1.0, 1.0))
		val p = hl * hl / gm
		periapsis = p / (1.0 + e)
		apoapsis = if (e < 1.0) p / (1.0 - e) else Double.POSITIVE_INFINITY
		val radial = (r[0] * v[0] + r[1] * v[1] + r[2] * v[2]) / distance
		if (e < 1.0 && a > 0.0) {
			period = 2.0 * PI * sqrt(a * a * a / gm)
			// (Its mean anomaly from its eccentric anomaly: cos E = (1 − r/a)/e, E's sign the radial velocity's.)
			val cosE = if (e < 1e-9) 1.0 else ((1.0 - distance / a) / e).coerceIn(-1.0, 1.0)
			var big = acos(cosE)
			if (radial < 0.0) big = 2.0 * PI - big
			val mean = big - e * sin(big)
			val n = 2.0 * PI / period
			toPeriapsis = ((2.0 * PI - mean) % (2.0 * PI)) / n
			toApoapsis = ((PI - mean + 2.0 * PI) % (2.0 * PI)) / n
		} else {
			period = Double.POSITIVE_INFINITY
			// (Unbound: to periapsis if still coming in; past it, none.)
			toApoapsis = Double.POSITIVE_INFINITY
			toPeriapsis = if (radial < 0.0 && abs(e - 1.0) > 1e-9) hyperbolicToPeriapsis(radial) else Double.NaN
		}
	}

	private fun hyperbolicToPeriapsis(radial: Double): Double {
		// (Its hyperbolic anomaly: cosh F = (1 − r/a)/e, a < 0; time from periapsis (e sinh F − F)/n.)
		val coshF = ((1.0 - distance / a) / e).coerceAtLeast(1.0)
		val f = ln(coshF + sqrt(coshF * coshF - 1.0))
		val n = sqrt(gm / (-a * -a * -a))
		return (e * kotlin.math.sinh(f) - f) / n
	}
}

/**
 * Where a free body at [x] moving at [v] (blocks, blocks/s) at play time [t] goes in [system], every body pulling (on
 * its rails, at a light speed of [c]): its path ([points], from the body ruling where it starts, [reference], at the same
 * moment, so drawn round it it moves with it), stepped by leapfrog (each step at most a fortieth of the time to fall
 * round what's nearest), for one lap of its orbit round [reference] if it's bound there, else [most] seconds; and how it
 * [ends]: the lap done, the time run out, or meeting a globe ([hit]).
 */
class OrbitPrediction(system: PlaySystem, x: DoubleArray, v: DoubleArray, t: Double, c: Double, most: Double = 1800.0, maxSteps: Int = 4000) {
	enum class End { LAP, TIME, HIT }

	val reference: PlayBody = system.dominant(x, t)
	val state: OrbitState
	val points = ArrayList<DoubleArray>()
	val ends: End
	var hit: PlayBody? = null
		private set

	init {
		val at = DoubleArray(3)
		val drift = DoubleArray(3)
		system.position(reference, t, at)
		system.velocity(reference, t, drift)
		state = OrbitState(DoubleArray(3) { x[it] - at[it] }, DoubleArray(3) { v[it] - drift[it] }, reference.gm)
		val horizon = if (state.period.isFinite()) min(state.period, most) else most
		val p = x.copyOf()
		val u = v.copyOf()
		val a = DoubleArray(3)
		var now = t
		var clearance = system.acceleration(p, now, a, c)
		points += DoubleArray(3) { p[it] - at[it] }
		var end = End.TIME
		var steps = 0
		// (To the horizon, less a hair: the last step's cut to fit, and what rounding leaves isn't another.)
		while (horizon - (now - t) > 1e-6 * horizon && steps < maxSteps) {
			// (A step: a fortieth of the time to fall round what's nearest at this distance, and at most a 600th of the
			// whole.)
			val g = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).coerceAtLeast(1e-9)
			val near = max(clearance, 0.5)
			val dt = min(min(0.025 * 2.0 * PI * sqrt(near / g), horizon / 600.0), horizon - (now - t))
			for (k in 0..2) u[k] += 0.5 * dt * a[k]
			for (k in 0..2) p[k] += dt * u[k]
			now += dt
			clearance = system.acceleration(p, now, a, c)
			for (k in 0..2) u[k] += 0.5 * dt * a[k]
			steps++
			system.position(reference, now, at)
			points += DoubleArray(3) { p[it] - at[it] }
			if (clearance < 0.0) {
				end = End.HIT
				hit = system.bodies.firstOrNull { body ->
					system.position(body, now, drift)
					sqrt((p[0] - drift[0]) * (p[0] - drift[0]) + (p[1] - drift[1]) * (p[1] - drift[1]) + (p[2] - drift[2]) * (p[2] - drift[2])) < body.radius
				}
				break
			}
		}
		if (end != End.HIT && state.period.isFinite() && now - t >= state.period * 0.999) end = End.LAP
		ends = end
	}
}
