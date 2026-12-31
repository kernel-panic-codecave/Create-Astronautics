package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * How a body is built: rocky, a gas or ice giant, or a dwarf. It sets the radius for a mass and how many moons it tends
 * to keep. (Its conditions are its [PlanetClass].)
 */
class BodyBuild(val id: String, val description: String, val giant: Boolean, val meanMoons: Double, private val radiusOf: (Double) -> Double) {
	/** Radius in Earth radii for [mass] Earth masses. */
	fun radius(mass: Double): Double = radiusOf(mass)

	companion object {
		val ROCKY = BodyBuild("rocky", "a rocky world", false, 0.6) { it.pow(0.27) }
		val DWARF = BodyBuild("dwarf", "a dwarf planet", false, 0.3) { it.pow(0.3) }
		val GAS_GIANT = BodyBuild("gas_giant", "a gas giant", true, 5.0) { 11.2 * minOf(1.0, (it / 318.0).pow(0.05)) }
		val ICE_GIANT = BodyBuild("ice_giant", "an ice giant", true, 3.0) { 3.9 * (it / 15.0).pow(0.3) }
	}
}

/**
 * A planet or moon: its [path] in its system ("3" the third planet, "3.1" its first moon; a world of our own may be
 * "0"), [name], [build], [planetClass], [mass] (Earth masses), [radius] (Earth radii), its [orbit] round its parent (AU,
 * years), and its [moons].
 */
class Body(
	val path: String,
	val name: String,
	val build: BodyBuild,
	val planetClass: PlanetClass,
	val mass: Double,
	val radius: Double,
	val orbit: KeplerOrbit,
	val moons: List<Body>,
	/** Whether this body is the overworld (the home system's Earth). */
	val overworld: Boolean = false,
	/** Whether this body is the nether (the home system's Vulkan, its surface above the nether's crust). */
	val nether: Boolean = false,
	/** How many times it turns (against the stars, east) for each time round its orbit, where that's known for it; null: by [locked]. */
	val turning: Double? = null,
	/** How warm it is for its class, −1 to 1 ([PlanetClass.warmth]): by its star's light and how far off it is. */
	val warmth: Double = 0.0,
	/** How wet it formed, 0 to 1: its roll. */
	val water: Double = 0.5,
	/** Whether what two neutron stars threw out as they met fell on it while it formed, for sure: its crust has [ARESITE]. Others' chance is [STRUCK]. */
	val struck: Boolean = false,
) {
	/**
	 * How much of [ore] (its tag, `c:ores/iron`; or its block's id, if it has none) it has over the usual, 0 to [RICHEST]:
	 * what its class has of it ([PlanetClass.ores]) by its own luck, its star's [star]. That of coal has its reasons: the wetter and
	 * warmer it is, the longer its forests grew. [ARESITE] only a few worlds have. The overworld has the usual of all others.
	 */
	fun richness(star: Long, ore: String): Double {
		val rolls = SeededRandom(Hash.of(star, path.hashCode().toLong(), ore.hashCode().toLong(), 0x04E5))
		// (Rare: of most worlds there's none.)
		if (ore == ARESITE) return if (overworld || !struck && rolls.nextDouble() >= STRUCK) 0.0 else if (struck) 2.0 else 1.0 + rolls.nextDouble()
		if (overworld) return 1.0
		val much = planetClass.ores[ore] ?: 1.0
		if (much <= 0.0) return 0.0
		val luck = rolls.gaussian()
		val grown = if (ore == COAL) 0.6 * luck + 2.4 * (water - 0.5) + 0.5 * warmth else luck
		return (much * exp(LUCK * grown).coerceIn(1.0 / 3.0, 3.0)).coerceAtMost(RICHEST)
	}

	/** How much higher than usual [ore] (as [richness]'s) lies in it, −1 to 1 (below 0, deeper): its own luck, its star's [star]; the overworld's and the nether's as usual. */
	fun lift(star: Long, ore: String): Double =
		if (overworld || nether) 0.0 else 2.0 * SeededRandom(Hash.of(star, path.hashCode().toLong(), ore.hashCode().toLong(), 0x11F7)).nextDouble() - 1.0

	/**
	 * How many times it turns for each time round its orbit, held so by its tides: once, one face kept to what it's round;
	 * three times in two on an orbit stretched past [STRETCHED] (as Mercury); null if its turning's its own still. By how long
	 * tides take to slow it (6 a⁶ R μ / (m M²) · 10¹⁰ years, metres and kilograms, μ rock's 3 · 10¹⁰), against [AGE].
	 */
	val locked: Double? by lazy {
		if (overworld) return@lazy null
		val a = orbit.a * 1.496e11
		val m = orbit.bodyMass * 1.989e30
		val primary = orbit.primaryMass * 1.989e30
		val years = 6.0 * a.pow(6.0) * (radius * 6.371e6) * 3e10 / (m * primary * primary) * 1e10
		if (!(years < AGE)) null else if (orbit.e > STRETCHED) 1.5 else 1.0
	}

	companion object {
		/** The most of an ore any world has over the usual, and how far luck goes either way. */
		const val RICHEST = 4.0
		private const val LUCK = 0.5
		private const val COAL = "c:ores/coal"

		/** A natural superconductor, of elements only colliding neutron stars make; and the share of worlds that have it. */
		const val ARESITE = "c:ores/aresite"
		const val STRUCK = 1.0 / 12.0

		/** How long (years) a body's had for its tides to take hold: under half the solar system's age (Earth's would take some 5 billion). */
		const val AGE = 2e9

		/** How stretched an orbit holds a body at three turns in two. */
		const val STRETCHED = 0.12
	}

	override fun toString(): String = "$name (class ${planetClass.letter}, ${build.id})"
}

/**
 * A belt of small bodies from [inner] to [outer] AU: rocky asteroids or icy ones. Its members are bodies in the system's
 * space, any size from a few blocks to a small moon, not a level of their own. [flung]: what's left of a world broken up (Wreck).
 */
class Belt(val name: String, val inner: Double, val outer: Double, val icy: Boolean, val flung: Boolean = false)

/**
 * A star's system: its [planets] (each with its moons), [belts], and the natural wormholes' mouths here
 * ([wormholes]). Everything on Kepler rails round the star: [position] gives any body's place at a time.
 */
class StarSystem(
	val star: Star, val name: String, val planets: List<Body>, val belts: List<Belt>, val galaxy: Galaxy,
	/** What it was till its star died, if that's been since the world began ([Wreck]). */
	private val was: StarSystem? = null,
	/** When (play time, seconds) nothing held its planets any more; NaN while it's held. */
	val loosed: Double = Double.NaN,
	/** How many of its planets its star's blast has come to. */
	val stage: Int = 0,
) {
	/** The natural wormholes with a mouth here. */
	val wormholes: List<WormholeLink> by lazy { galaxy.wormholes.of(star) }

	/** How far out its planets go, AU (the last one's orbit; 30 with none). */
	val extent: Double get() = was?.extent ?: planets.maxOfOrNull { it.orbit.a * (1.0 + it.orbit.e) } ?: 30.0

	/** How far out its planets and belts go, AU (0 with none). */
	val extentAu: Double get() = maxOf(planets.maxOfOrNull { it.orbit.a * (1.0 + it.orbit.e) } ?: 0.0, belts.maxOfOrNull { it.outer } ?: 0.0)

	/** Every body: planets, then their moons. */
	val bodies: List<Body> get() = planets.flatMap { listOf(it) + it.moons }

	/** The body at [path], or null. */
	fun body(path: String): Body? = bodies.firstOrNull { it.path == path }

	/** The system's stars' names: one alone is just the system's; several are Alpha, Beta... */
	val starNames: List<String> get() = if (star.companions.isEmpty()) listOf(name) else (0..star.companions.size).map { "$name ${Greek.of(it)}" }

	/**
	 * Its star [index]'s place (0 the primary, then its companions) at time [t], AU from the primary, into [out]: each
	 * companion on its orbit round the barycentre of those before it.
	 */
	fun starPosition(index: Int, t: Double, out: DoubleArray) {
		out[0] = 0.0; out[1] = 0.0; out[2] = 0.0
		if (index == 0) return
		// (The barycentre of the stars before it, then its orbit round that.)
		val places = Array(index + 1) { DoubleArray(3) }
		var mass = star.mass
		val centre = DoubleArray(3)
		for (k in 1..index) {
			val companion = star.companions[k - 1]
			companion.orbit.position(t, places[k])
			for (c in 0..2) places[k][c] += centre[c]
			for (c in 0..2) centre[c] = (centre[c] * mass + places[k][c] * companion.mass) / (mass + companion.mass)
			mass += companion.mass
		}
		for (c in 0..2) out[c] = places[index][c]
	}

	/** Body [body]'s place round the star at time [t] (years), AU, into [out]. */
	fun position(body: Body, t: Double, out: DoubleArray) {
		body.orbit.position(t, out)
		val parentPath = body.path.substringBeforeLast('.', "")
		if (parentPath.isEmpty()) return
		val parent = body(parentPath) ?: return
		val at = DoubleArray(3)
		position(parent, t, at)
		for (k in 0..2) out[k] += at[k]
	}

	/** Link [link]'s mouth's place round the star at time [t], AU, into [out]: far out, past the planets. */
	fun mouthPosition(link: WormholeLink, t: Double, out: DoubleArray) = mouthOrbit(link).position(t, out)

	/** Link [link]'s mouth's orbit here. */
	fun mouthOrbit(link: WormholeLink): KeplerOrbit {
		was?.let { return it.mouthOrbit(link) }
		val random = SeededRandom(Hash.of(link.id, star.id))
		return KeplerOrbit(extent * random.range(1.3, 2.0), random.range(0.0, 0.2), random.gaussian() * 0.2, random.range(0.0, 2 * PI),
			random.range(0.0, 2 * PI), random.range(0.0, 2 * PI), maxOf(star.mass, 0.05))
	}

	companion object {
		/** An Earth mass in suns. */
		const val EARTH_MASS = 3.003e-6

		/** An Earth radius in AU. */
		const val EARTH_RADIUS = 4.2635e-5

		/** Star [star]'s system's name: its star's, unique in its sector ([Sectors.starName]). */
		fun nameOf(galaxy: Galaxy, star: Star): String = galaxy.sectors.starName(star.id)

		/**
		 * Star [star]'s system, generated from its seed. With companions, its planets go where they'd stay: round the
		 * close pair (all its stars' mass and light) from three times its separation out; or, with the nearest companion
		 * wide, round the primary alone, inside a quarter of that separation.
		 *
		 * They're laid out by the light their star was born with, then as its life has left them ([StarHistory]): swallowed as it
		 * swelled, burnt, or farther out round what's left. Of those round a star that's exploded none stay: what few a neutron star or a
		 * black hole has, it made of what fell back, all rock.
		 */
		fun generate(galaxy: Galaxy, star: Star): StarSystem {
			val random = SeededRandom(star.seed(galaxy.seed))
			val name = nameOf(galaxy, star)
			val nearest = star.companions.firstOrNull()?.orbit
			val circumbinary = nearest != null && nearest.a < 2.0
			val light = maxOf(if (circumbinary) star.totalLuminosity else star.luminosity, 1e-3 * star.mass)
			val primary = maxOf(if (circumbinary) star.totalMass else star.mass, 0.05)
			// (Where planets can orbit: out from the close pair, or in from the wide companion.)
			val innermost = if (circumbinary) 3.0 * nearest!!.a * (1.0 + nearest.e) else 0.0
			val outermost = if (nearest != null && !circumbinary) 0.25 * nearest.a * (1.0 - nearest.e) else Double.MAX_VALUE
			val history = StarHistory(star, circumbinary)
			val fallen = star.kind === StellarKind.NEUTRON_STAR || star.kind === StellarKind.BLACK_HOLE
			val born = if (fallen) light else history.born
			val count = random.poisson(star.kind.meanPlanets(star.initialMass))
			val snow = 2.7 * sqrt(born)
			val inner = maxOf(0.03 + 0.05 * sqrt(born), innermost)
			val planets = ArrayList<Body>()
			var a = inner * random.range(1.0, 2.0)
			for (n in 0 until count) {
				if (a > 80.0 * sqrt(born) + 50.0 || a > outermost) break
				val build: BodyBuild
				val mass: Double
				if (a < snow || fallen) {
					// (Inside the snow line, rocky; now and then a giant migrated in.)
					if (a < 0.1 && !fallen && random.chance(0.04)) {
						build = BodyBuild.GAS_GIANT; mass = logUniform(random, 100.0, 1500.0)
					} else {
						build = BodyBuild.ROCKY
						mass = if (random.chance(0.15)) logUniform(random, 2.0, 10.0) else logUniform(random, 0.05, 2.0)
					}
				} else if (a < 4.0 * snow) {
					if (random.chance(0.7)) { build = BodyBuild.GAS_GIANT; mass = logUniform(random, 30.0, 1500.0) }
					else { build = BodyBuild.ICE_GIANT; mass = logUniform(random, 8.0, 25.0) }
				} else {
					if (random.chance(0.6)) { build = BodyBuild.ICE_GIANT; mass = logUniform(random, 8.0, 25.0) }
					else { build = BodyBuild.DWARF; mass = logUniform(random, 0.001, 0.01) }
				}
				val path = "${planets.size + 1}"
				val bodyName = "$name ${('b' + planets.size)}"
				// (Out as its star's grown lighter: a white dwarf's go some twice as far out.)
				val out = if (fallen) a else a * history.widened
				val e = minOf(abs(random.gaussian()) * 0.05, 0.3)
				val orbit = KeplerOrbit(out, e, random.gaussian() * 0.03, random.range(0.0, 2 * PI),
					random.range(0.0, 2 * PI), random.range(0.0, 2 * PI), primary, mass * EARTH_MASS)
				val temperature = PlanetClass.equilibrium(light, out)
				val rolled = random.nextDouble()
				val worst = if (fallen) 0.0 else history.hottest(a)
				val water = history.water(rolled, mass, worst)
				val radius = build.radius(mass)
				val moons = moons(galaxy, star, random, path, bodyName, build, mass, radius, light, out, primary, history, worst)
				val planetClass = history.classOf(galaxy.classes, build, mass, temperature, water, Hash.of(star.seed(galaxy.seed), path.hashCode().toLong()), worst)
				// (Every draw's made, but one its star has swallowed isn't there, nor one gone out to where a wide companion took it; those after it
				// are numbered as if it weren't.)
				if (fallen || a * (1.0 - e) > history.swallowed && out <= outermost) planets += Body(path, bodyName, build, planetClass, mass, radius, orbit, moons, warmth = planetClass.warmth(mass, temperature), water = water)
				a *= random.range(1.4, 2.1)
			}
			val belts = ArrayList<Belt>()
			// (An asteroid belt between the last rocky world and the first giant, now and then.)
			val lastRocky = planets.lastOrNull { !it.build.giant && it.orbit.a < snow }
			val firstGiant = planets.firstOrNull { it.build.giant && it.orbit.a >= snow }
			if (lastRocky != null && firstGiant != null && random.chance(0.6)) {
				val from = lastRocky.orbit.a * 1.3
				val to = firstGiant.orbit.a * 0.75
				if (to > from) belts += Belt("$name asteroid belt", from, to, false)
			}
			// (An icy belt past the last planet.)
			if (planets.isNotEmpty() && random.chance(0.7)) {
				val edge = planets.last().orbit.a
				belts += Belt("$name outer belt", edge * 1.2, edge * 2.0, true)
			}
			return StarSystem(star, name, planets, belts, galaxy)
		}

		/**
		 * A planet's moons, each farther out than the last. One that would be too near (its own sphere of influence
		 * reaching less than [MOON_ROOM] of its radii: its planet's tides would tear it apart, and there'd be no orbiting
		 * it) is put out just far enough, those after it going on out from there; only those kept that stay inside half
		 * the planet's sphere of influence against its star of [primary] solar masses (Laplace's: farther out, a moon's the
		 * star's, not its planet's). Every draw's made in the same order whatever's kept, so what follows from [random]
		 * is the same either way.
		 */
		private fun moons(galaxy: Galaxy, star: Star, random: SeededRandom, path: String, planetName: String, build: BodyBuild, mass: Double, radius: Double, light: Double, a: Double,
				primary: Double, history: StarHistory, worst: Double): List<Body> {
			val reach = a * (mass * EARTH_MASS / primary).pow(0.4)
			val count = minOf(random.poisson(build.meanMoons * if (mass < 0.3) 0.3 else 1.0), 12)
			val moons = ArrayList<Body>()
			var distance = radius * EARTH_RADIUS * random.range(3.0, 8.0)
			for (n in 0 until count) {
				val moonMass = if (build.giant) logUniform(random, 1e-4, 0.03) else logUniform(random, 1e-4, 0.015)
				val moonBuild = if (moonMass < 0.002) BodyBuild.DWARF else BodyBuild.ROCKY
				val moonRadius = moonBuild.radius(moonMass)
				val e = minOf(abs(random.gaussian()) * 0.02, 0.1)
				// (Out far enough that its own reach, at its nearest, is MOON_ROOM of its radii.)
				distance = maxOf(distance, MOON_ROOM * moonRadius * EARTH_RADIUS / ((1.0 - e) * (moonMass / mass).pow(0.4)))
				val orbit = KeplerOrbit(distance, e, random.gaussian() * 0.05, random.range(0.0, 2 * PI),
					random.range(0.0, 2 * PI), random.range(0.0, 2 * PI), mass * EARTH_MASS, moonMass * EARTH_MASS)
				val water = history.water(random.nextDouble(), moonMass, worst)
				// (A moon's warmth: its planet's distance from the star; a giant's tides warm its inner moons a little.)
				val temperature = PlanetClass.equilibrium(light, a) + if (build.giant && n < 2) 20.0 else 0.0
				val planetClass = history.classOf(galaxy.classes, moonBuild, moonMass, temperature, water, Hash.of(star.seed(galaxy.seed), "$path.${n + 1}".hashCode().toLong()), worst)
				if (distance * (1.0 + e) <= 0.5 * reach) moons += Body("$path.${moons.size + 1}", "$planetName ${roman(moons.size + 1)}", moonBuild,
					planetClass, moonMass, moonRadius, orbit, emptyList(), warmth = planetClass.warmth(moonMass, temperature), water = water)
				distance *= random.range(1.4, 2.2)
			}
			return moons
		}

		/** How many of its radii a moon's sphere of influence reaches, at least (nearer, it's put out). */
		private const val MOON_ROOM = 3.0

		private fun logUniform(random: SeededRandom, from: Double, to: Double): Double = exp(random.range(ln(from), ln(to)))

		private fun roman(n: Int): String = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII").getOrElse(n - 1) { "$n" }
	}
}
