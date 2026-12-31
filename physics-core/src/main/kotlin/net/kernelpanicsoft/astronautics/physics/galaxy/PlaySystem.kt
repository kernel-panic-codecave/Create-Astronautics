package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * How a star system's laid out for play (docs/space.md): one physical scale for a whole system, compressed KSP's way.
 * Blocks, seconds; a body's pull is its GM (blocks³/s²: its acceleration at r, GM/r²).
 *
 * - Distances: [blocksPerAu] within 1 AU; beyond, a power law (a^p, p fitted per system so it fits its [room]: its
 *   boundary, [MARGIN] times its farthest orbit, an unscaled sphere in its star's cell).
 * - Planets: globes in proportion to their true radii (Earth's [earthGlobe]), surface gravity in proportion to the true
 *   (Earth's [surfaceGravity]), so GM = g R², in proportion to the true mass.
 * - Stars: a sun's pull such that an orbit at 1 AU goes twice as fast as low orbit round Earth (4 g R per AU); globes
 *   well outside their horizons (20 r_s at a light speed of [c]). Laid out true, neutron stars and black holes are as many
 *   of their Schwarzschild radii across as they are (CompactBody.size).
 *
 * Kepler holds throughout at the play scale: every orbit here is one a ship can fly; the periods follow from it.
 */
class PlayScale(
	val blocksPerAu: Double = BLOCKS_PER_AU,
	val earthGlobe: Double = EARTH_GLOBE,
	val surfaceGravity: Double = SURFACE_GRAVITY,
	val c: Double = 16384.0,
	val room: Double = Double.MAX_VALUE,
	/**
	 * How much longer an orbit round a planet takes in its sphere of influence than here (its sphere's at its true size,
	 * its pull a rule: the game's; 1 by default). Its moons' orbits are timed by its sphere's: here their pull's that
	 * squared less, so the period's the same either side, and each moon's where it is at the same moment in both.
	 */
	val sphereTime: (PlayBody) -> Double = { 1.0 },
	/**
	 * The farthest a body with ground (not a giant) may reach (blocks): its sphere of influence's at its true size has to
	 * fit a world's room (the game's). Unbounded by default.
	 */
	val rockyReach: Double = Double.MAX_VALUE,
	/** How many times low orbit's speed round Earth an orbit round a sun at 1 AU goes (Earth's own round the Sun: 3.8). */
	val helio: Double = 2.0,
	/**
	 * Whether it's laid out true (docs/space.md: real proportions): planets' and moons' radii, masses and distances in
	 * true proportion to Earth's, their spheres of influence Laplace's at those, nothing raised to fit; only a system too
	 * big for its [room] compressed past it. Else the compressed layout (a planet's sphere at least PLANET_REACH globes,
	 * moons spread by the log of their distances inside half of it).
	 */
	val trueLayout: Boolean = false,
	/** How many true blocks one of its blocks spans (its map's grid; 1 by default). */
	val grid: Double = 1.0,
) {
	/** A sun's GM: at 1 AU, [helio] times low orbit's speed round Earth, (helio √(g R))² · 1 AU. */
	val sunPull: Double = helio * helio * surfaceGravity * earthGlobe * blocksPerAu

	/** An Earth mass's GM: g R² at Earth's globe. */
	val earthPull: Double = surfaceGravity * earthGlobe * earthGlobe

	companion object {
		const val BLOCKS_PER_AU = 200_000.0
		const val EARTH_GLOBE = 1500.0

		/** The nether's coordinate scale: its world (Vulkan) is an eighth of Earth's across. */
		const val NETHER_SCALE = 8.0
		const val SURFACE_GRAVITY = 32.0

		/** Earth's day (seconds): the overworld's, 24,000 ticks. */
		const val EARTH_DAY = 1200.0

		/** A system's boundary: its farthest orbit or belt this many times over. */
		const val MARGIN = 1.5

		/** How far out (globe radii) a planet's sphere of influence reaches at least (6: Earth's own at 1 AU, its pull its true one); a moon's (enough to orbit it). */
		const val PLANET_REACH = 6.0
		const val MOON_REACH = 2.0

		/** Each moon at least this much farther out than the one inside it (their orbits clear of each other). */
		const val MOON_SPACING = 1.2

		/** The most a planet may pull of its star's; a moon of its planet's. */
		const val PLANET_MOST = 0.05
		const val MOON_MOST = 0.1

		/** How many of its Schwarzschild radii out a star's globe is at least. */
		const val STAR_COMPACTNESS = 20.0
	}
}

/**
 * A body laid out for play: its [path] ("" a star's: [star] its index), its globe's [radius] and its pull [gm], its
 * [orbit] round its [parent] (null for the primary star), and how far its pull rules ([reach]: its sphere of
 * influence, Laplace's, a (m/M)^(2/5)).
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
	/** What it is, if it's a star. */
	val kind: StellarKind? = null,
) {
	override fun toString(): String = name
}

/**
 * [system] laid out at [scale] (PlayScale): its stars and every planet and moon, each a [PlayBody], their places and
 * velocities at a play time (seconds) in its dimension's blocks (the primary star at the origin, the system's plane x-z,
 * y north).
 */
class PlaySystem(val system: StarSystem, val scale: PlayScale) {
	private companion object {
		/** How much of the way to its innermost planet a swollen star may reach (those nearer than half as far again as it are gone: StarHistory). */
		const val SWOLLEN = 0.66

		/** A newborn's disk's reach beside its farthest planet's, and the least (AU). */
		private const val DISK = 1.15
		private const val LEAST_DISK = 5.0

		/** How far (AU) planets let go may drift in its bounds: a thousand hours of play and more. */
		private const val DRIFT = 1000.0
	}

	/** Its stars (the primary first) and then each planet and its moons. */
	val bodies: List<PlayBody>

	/** Its stars. */
	val stars: List<PlayBody>

	/** The power its distances past 1 AU are taken to (1: none compressed). */
	val compression: Double

	/** How far out a newborn star's disk goes (blocks from it), 0 round any other. */
	val disk: Double

	/** Its boundary (blocks from its star): MARGIN times its farthest orbit or belt. */
	val boundary: Double

	init {
		val star = system.star
		// (A black hole's at least out to where it pulls as the Sun does at 1 AU; a newborn's out to its disk's edge.)
		val newborn = star.kind === StellarKind.NEWBORN
		val farthest = maxOf(if (newborn) maxOf(DISK * system.extentAu, LEAST_DISK) else system.extentAu, if (star.kind === StellarKind.BLACK_HOLE) sqrt(star.mass) else 1.0, 1.0)
		compression = if (farthest <= 1.0 || scale.room == Double.MAX_VALUE) 1.0
			else minOf(1.0, ln(scale.room / (PlayScale.MARGIN * scale.blocksPerAu)) / ln(farthest)).coerceAtLeast(0.2)
		// (Let go, its planets are on their way out: room for them.)
		boundary = PlayScale.MARGIN * distance(farthest) + if (system.loosed.isNaN()) 0.0 else distance(DRIFT)
		disk = if (newborn) distance(farthest) else 0.0
		val list = ArrayList<PlayBody>()
		val starMasses = listOf(star.mass) + star.companions.map { it.mass }
		val starKinds = listOf(star.kind) + star.companions.map { it.kind }
		val starRadii = listOf(star.radius) + star.companions.map { it.radius }
		val innermost = system.planets.minOfOrNull { distance(it.orbit.a) * (1.0 - it.orbit.e) } ?: Double.MAX_VALUE
		val primary = maxOf(if (star.companions.firstOrNull()?.orbit?.let { it.a < 2.0 } == true) star.totalMass else star.mass, 0.05)
		var before = 0.0
		for ((k, mass) in starMasses.withIndex()) {
			val gm = scale.sunPull * mass
			// (Its true size at this scale, or well outside its horizon if that's bigger; inside its innermost orbit.)
			val horizon = 2.0 * gm / (scale.c * scale.c)
			val small = scale.trueLayout && CompactBody.near(starKinds[k])
			val globe = if (small) CompactBody.size(mass, starRadii[k]) * horizon else minOf(maxOf(starRadii[k] * SOLAR_RADIUS_AU * scale.blocksPerAu, PlayScale.STAR_COMPACTNESS * horizon), (if (starKinds[k].ending) SWOLLEN else 0.3) * innermost)
			val orbit = if (k == 0) null else star.companions[k - 1].orbit.let {
				PlayOrbit(distance(it.a), it.e, it.i, it.node, it.periapsis, it.meanAnomaly, scale.sunPull * (before + mass))
			}
			list += PlayBody("", system.starNames[k], null, k, if (small) globe else maxOf(globe, 1.0), gm, orbit, null, Double.MAX_VALUE, starKinds[k])
			before += mass
		}
		stars = list.toList()
		val sunPull = scale.sunPull * primary
		for (planet in system.planets) {
			val o = planet.orbit
			val a = distance(o.a)
			// (How many globes out its reach must go: enough to hold things round it, and its moons, spaced, inside half.)
			val globes = maxOf(PlayScale.PLANET_REACH, 6.0 * PlayScale.MOON_SPACING.pow(maxOf(planet.moons.size - 1, 0).toDouble()))
			// (In proportion to its true size, but inside a fortieth of its nearest approach, so hot giants don't swallow
			// their stars, and small enough that those globes fit in the most reach it may have, a (PLANET_MOST)^⅖.)
			// (The nether's world (Vulkan) an eighth of Earth's: its ground's an eighth of Earth's, the nether's coordinate
			// scale, and its globe is its ground's size.)
			val radius = if (planet.nether) scale.earthGlobe / PlayScale.NETHER_SCALE
				else if (scale.trueLayout) minOf(scale.earthGlobe * planet.radius, a * (1.0 - o.e) / 40.0)
				else minOf(scale.earthGlobe * planet.radius, a * (1.0 - o.e) / 40.0, a * PlayScale.PLANET_MOST.pow(0.4) / globes)
			// (In proportion to its true mass; but enough for that reach; and no more than a twentieth of its star's. Laid
			// out true, its true mass (the nether's: its surface's gravity Earth's, on its globe an eighth of Earth's).)
			val wanted = globes * radius
			val gm = if (scale.trueLayout) (if (planet.nether) scale.earthPull / (PlayScale.NETHER_SCALE * PlayScale.NETHER_SCALE) else scale.earthPull * planet.mass)
				else minOf(maxOf(scale.earthPull * planet.mass, sunPull * (wanted / a).pow(2.5)), PlayScale.PLANET_MOST * sunPull)
			val orbit = PlayOrbit(a, o.e, o.i, o.node, o.periapsis, o.meanAnomaly, scale.sunPull * o.primaryMass + gm)
			val reach = a * (gm / sunPull).pow(0.4)
			val played = PlayBody(planet.path, planet.name, planet, -1, radius, gm, orbit, list[0],
				if (planet.build.giant || scale.trueLayout) reach else minOf(reach, scale.rockyReach))
			list += played
			list += moons(planet, played)
		}
		bodies = list
	}

	/** [au] (from its star) at this system's scale, blocks. */
	fun distance(au: Double): Double = if (au <= 1.0) au * scale.blocksPerAu else scale.blocksPerAu * au.pow(compression)

	/**
	 * [planet]'s moons round [played]: in their true order and spacing (by the log of their distances), from three globe
	 * radii out to half its reach, each at least MOON_SPACING farther than the last; their orbits kept from crossing
	 * (eccentricities at most a third of the gap's share) and their globes from touching; each as heavy as it truly is
	 * against its planet, or enough to hold things round its globe, at most a tenth of its planet's.
	 */
	private fun moons(planet: Body, played: PlayBody): List<PlayBody> {
		if (planet.moons.isEmpty()) return emptyList()
		if (scale.trueLayout) return trueMoons(planet, played)
		val near = 3.0 * played.radius
		val far = maxOf(0.5 * played.reach, near * PlayScale.MOON_SPACING.pow(maxOf(planet.moons.size - 1, 0).toDouble()))
		val order = planet.moons.indices.sortedBy { planet.moons[it].orbit.a }
		val logs = order.map { ln(planet.moons[it].orbit.a) }
		val lo = logs.first()
		val hi = logs.last()
		// (Their places by the log of their true distances, then spread apart where they're too close.)
		val places = DoubleArray(order.size) { k -> if (hi - lo < 1e-9) 0.5 else (logs[k] - lo) / (hi - lo) }
		val step = if (order.size > 1) ln(PlayScale.MOON_SPACING) / ln(far / near) else 0.0
		for (k in 1 until places.size) places[k] = maxOf(places[k], places[k - 1] + step)
		val shift = maxOf(places.lastOrNull() ?: 0.0, 1.0) - 1.0
		val distances = DoubleArray(order.size) { k -> near * exp((places[k] - shift * k / maxOf(order.size - 1, 1)) * ln(far / near)) }
		val result = arrayOfNulls<PlayBody>(planet.moons.size)
		for ((k, index) in order.withIndex()) {
			val moon = planet.moons[index]
			val a = distances[k]
			val o = moon.orbit
			// (Its neighbours' share of the gaps: no farther in or out than a third of each.)
			val inside = if (k > 0) a - distances[k - 1] else a - played.radius
			val outside = if (k < order.size - 1) distances[k + 1] - a else a
			val gap = minOf(inside, outside)
			val e = minOf(o.e, gap / (3.0 * a))
			// (In proportion to its true size, inside a fifth of its distance and a fifth of its gaps.)
			val radius = maxOf(minOf(scale.earthGlobe * moon.radius, minOf(0.2 * a, 0.2 * gap)), 0.5)
			val gm = minOf(maxOf(played.gm * moon.mass / planet.mass, played.gm * (PlayScale.MOON_REACH * radius / a).pow(2.5)), PlayScale.MOON_MOST * played.gm)
			// (Timed by its planet's sphere: PlayScale.sphereTime.)
			val k = scale.sphereTime(played)
			val orbit = PlayOrbit(a, e, o.i, o.node, o.periapsis, o.meanAnomaly, (played.gm + gm) / (k * k))
			result[index] = PlayBody(moon.path, moon.name, moon, -1, radius, gm, orbit, played,
				a * (gm / played.gm).pow(0.4).let { if (moon.build.giant) it else minOf(it, scale.rockyReach / a) })
		}
		return result.map { it!! }
	}

	/**
	 * [planet]'s moons round [played], laid out true: each where it is (its true distance and shape of orbit), as big
	 * and heavy as it is against Earth, its sphere of influence Laplace's against its planet.
	 */
	private fun trueMoons(planet: Body, played: PlayBody): List<PlayBody> = planet.moons.map { moon ->
		val o = moon.orbit
		val a = o.a * scale.blocksPerAu
		val radius = scale.earthGlobe * moon.radius
		val gm = scale.earthPull * moon.mass
		val orbit = PlayOrbit(a, o.e, o.i, o.node, o.periapsis, o.meanAnomaly, played.gm + gm)
		PlayBody(moon.path, moon.name, moon, -1, radius, gm, orbit, played, a * (gm / played.gm).pow(0.4))
	}

	/** The body at [path] ("" the primary star), or null. */
	fun body(path: String): PlayBody? = bodies.firstOrNull { it.path == path && it.star <= 0 }

	/**
	 * How long [body] takes to turn once about its axis (y, north), in seconds of play time: Earth's an overworld
	 * day (24,000 ticks), so its globe turns as its surface's sun goes round; any other's between 3 and 20 minutes,
	 * fixed by its path.
	 */
	fun day(body: PlayBody): Double =
		if (body.body?.overworld == true) PlayScale.EARTH_DAY else 180.0 + (body.path.hashCode().toLong() and 0xFFFF) % 1020

	/**
	 * How far round [body] has turned at play time [t] (radians, 0 to 2π, east-going: the longitude under a fixed
	 * direction falls behind by it). Server and client reckon it alike, from the same play time.
	 */
	fun spin(body: PlayBody, t: Double): Double {
		val turns = t / day(body)
		return 2.0 * PI * (turns - floor(turns))
	}

	/** Whether [body]'s a planet its star's death has let go of, at play time [t]. */
	fun adrift(body: PlayBody, t: Double): Boolean = t > system.loosed && body.star < 0 && body.parent?.star == 0

	/** [body]'s place at play time [t] (seconds), blocks, into [out]. */
	fun position(body: PlayBody, t: Double, out: DoubleArray) {
		if (body.star >= 0) {
			starPosition(body.star, t, out)
			return
		}
		val parent = body.parent
		if (adrift(body, t)) {
			// (Straight on from where it was let go.)
			val v = DoubleArray(3)
			body.orbit!!.position(system.loosed, out)
			body.orbit.velocity(system.loosed, v)
			for (k in 0..2) out[k] += v[k] * (t - system.loosed)
			return
		}
		body.orbit!!.position(t, out)
		if (parent == null || parent.star == 0) return
		val at = DoubleArray(3)
		position(parent, t, at)
		for (k in 0..2) out[k] += at[k]
	}

	/** Star [index]'s place at [t]: each companion on its orbit round the barycentre of those before it. */
	private fun starPosition(index: Int, t: Double, out: DoubleArray) {
		out[0] = 0.0; out[1] = 0.0; out[2] = 0.0
		if (index == 0) return
		val centre = DoubleArray(3)
		val at = DoubleArray(3)
		var mass = stars[0].gm
		for (k in 1..index) {
			val companion = stars[k]
			companion.orbit!!.position(t, at)
			for (c in 0..2) at[c] += centre[c]
			if (k == index) {
				for (c in 0..2) out[c] = at[c]
				return
			}
			for (c in 0..2) centre[c] = (centre[c] * mass + at[c] * companion.gm) / (mass + companion.gm)
			mass += companion.gm
		}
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
		body.orbit!!.velocity(if (adrift(body, t)) system.loosed else t, out)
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
		// (The plane's north is y: h along it is prograde, as the planets go and turn.)
		inclination = if (hl < 1e-12) 0.0 else acos((h[1] / hl).coerceIn(-1.0, 1.0))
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
		return (e * sinh(f) - f) / n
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

/** The Sun's radius in AU. */
const val SOLAR_RADIUS_AU = 0.00465047
