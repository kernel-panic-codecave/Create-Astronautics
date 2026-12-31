package net.kernelpanicsoft.astronautics.physics.galaxy

/** What a star's blast does to a world: breaks it up; melts it; burns off its air and ice; or takes some of a giant's. */
enum class Fate { BROKEN, MOLTEN, SCORCHED, STRIPPED }

/**
 * What [death] makes of its star's system, [before] as it was till then (docs/space.md, Stars' lives): its blast comes to each planet in its turn ([struck]),
 * and nothing holds them any more: they go straight on from where they were at play time [loosed] (seconds). A world that's changed has another path
 * ("3" is "3w", its moon "3w.1"; a giant's moon "4.1w"), so nothing that was kept of it as it was is taken for it.
 */
class Wreck(val death: Death, val before: StarSystem, val loosed: Double) {
	/** Planet [body] (as it was) and its moons, struck at [years] on the galactic clock. */
	class Struck(val body: Body, val years: Double, val fate: Fate) {
		/** Each world of these with ground, as it was, and the path it has after (null: it's gone). */
		val worlds: List<Pair<Body, String?>> = (listOf(body) + body.moons).filter { !it.build.giant }.map { it to after(it) }

		private fun after(world: Body): String? = when {
			world !== body && fate === Fate.STRIPPED && near(body.orbit.a) === Fate.BROKEN -> null
			fate === Fate.BROKEN -> null
			world === body -> "${world.path}w"
			fate === Fate.STRIPPED -> "${world.path}w"
			else -> "${body.path}w.${world.path.substringAfterLast('.')}"
		}
	}

	/** The planets, the first struck first. */
	val struck: List<Struck> = before.planets.map { Struck(it, death.years + death.arrives(it.orbit.a * AU), if (it.build.giant) Fate.STRIPPED else near(it.orbit.a)) }.sortedBy { it.years }

	/** How many of [struck] have been by [t] on the galactic clock. */
	fun stage(t: Double): Int = struck.count { it.years <= t }

	/** The system round [star], what's left of its, at [t] on the galactic clock. */
	fun system(star: Star, t: Double): StarSystem {
		val gone = struck.take(stage(t)).associateBy { it.body }
		val debris = ArrayList<Belt>()
		val planets = before.planets.mapNotNull { planet ->
			val struck = gone[planet] ?: return@mapNotNull planet
			if (struck.fate === Fate.BROKEN) {
				debris += Belt("${planet.name} debris", planet.orbit.a * (1.0 - SPREAD), planet.orbit.a * (1.0 + SPREAD), false, flung = true)
				return@mapNotNull null
			}
			changed(planet, struck)
		}
		return StarSystem(star, before.name, planets, before.belts + debris, before.galaxy, before, loosed, gone.size)
	}

	private fun changed(planet: Body, struck: Struck): Body {
		val moons = planet.moons.mapNotNull { moon ->
			if (moon.build.giant) moon else struck.worlds.firstOrNull { it.first === moon }?.second?.let { path -> burnt(moon, path, near(planet.orbit.a), emptyList()) }
		}
		if (struck.fate !== Fate.STRIPPED) return burnt(planet, "${planet.path}w", struck.fate, moons)
		val mass = planet.mass * STRIPPED
		return Body(planet.path, planet.name, planet.build, planet.planetClass, mass, planet.radius, planet.orbit, moons, turning = planet.turning, warmth = planet.warmth, water = planet.water)
	}

	private fun burnt(world: Body, path: String, fate: Fate, moons: List<Body>): Body {
		val classes = before.galaxy.classes
		// (Melted, it's lava a hundred kilometres deep: thousands of years till it's hard.)
		val now = if (fate === Fate.MOLTEN) classes.own(PlanetClass.E) else classes.of(world.build, world.mass, COLD, 0.0, 0L, burnt = true)
		return Body(path, world.name, world.build, now, world.mass, world.radius, world.orbit, moons, turning = world.turning, water = 0.0)
	}

	companion object {
		/** An AU in light years. */
		const val AU = 1.5813e-5

		/** How near (AU) worlds are broken up, and how near they're melted. */
		const val BREAKS = 14.0
		const val MELTS = 100.0

		private const val SPREAD = 0.06
		private const val STRIPPED = 0.92
		private const val COLD = 40.0

		/** What comes to a world with ground [a] AU from it. */
		fun near(a: Double): Fate = if (a < BREAKS) Fate.BROKEN else if (a < MELTS) Fate.MOLTEN else Fate.SCORCHED
	}
}
