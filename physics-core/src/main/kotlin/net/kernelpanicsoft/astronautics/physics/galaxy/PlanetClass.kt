package net.kernelpanicsoft.astronautics.physics.galaxy

import net.kernelpanicsoft.astronautics.physics.land.Land.Volcanism
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A body's conditions (as the starship-era survey classes, by [letter]): what it's like to be there, its air's
 * [pressure] at its sea (Earth's atmospheres; none for an airless one or a giant, which has no ground), and which bodies
 * are it: any [found] fits. Of several classes that fit, the highest [priority]'s, and of those as high, one by [weight]
 * ([PlanetClasses.of]). [usual] is what warmth is usual for it ([warmth]); [gases] what its air's made of, each gas's id and
 * its share; [hazards] what's against anyone in it; [volcanoes] how many it has, and of what kind; [ores] how much of each ore its worlds have over the usual (1, for any
 * that's not there; 0: none), by its tag (`c:ores/iron`), before each world's own luck ([Body.richness]). How its worlds look, their ground, air and all, is their style's
 * (the mod's PlanetStyles), not this.
 *
 * Its [id] is its file's (`astronautics:m`), which what it's called goes by too (the language's); two of the same id are the same class.
 */
class PlanetClass(
	val id: String,
	val letter: String,
	val pressure: Double = 0.0,
	val found: List<Found> = emptyList(),
	val priority: Int = 0,
	val weight: Double = 1.0,
	val usual: Usual? = null,
	val gases: Map<String, Double> = emptyMap(),
	val hazards: Set<Hazard> = emptySet(),
	val volcanoes: Volcanism = Volcanism.NONE,
	val ores: Map<String, Double> = emptyMap(),
) {
	/** The same class under the id [id]. */
	fun called(id: String) = PlanetClass(id, letter, pressure, found, priority, weight, usual, gases, hazards, volcanoes, ores)

	override fun equals(other: Any?): Boolean = other is PlanetClass && other.id == id
	override fun hashCode(): Int = id.hashCode()
	override fun toString(): String = id

	/** What there is against anyone out in a class's conditions. */
	enum class Hazard(val id: String) { AIRLESS("airless"), THIN_AIR("thin_air"), UNBREATHABLE("unbreathable"), TOXIC("toxic"), CRUSHING("crushing"), HEAT("heat"), COLD("cold"), RADIATION("radiation") }

	/** Whether anyone could live there as they are. */
	val habitable: Boolean get() = hazards.isEmpty()

	/** From over [above] to [upTo] (so bands side by side share no value). */
	data class Band(val above: Double = Double.NEGATIVE_INFINITY, val upTo: Double = Double.POSITIVE_INFINITY) {
		operator fun contains(value: Double): Boolean = value > above && value <= upTo

		companion object {
			val ANY = Band()
		}
	}

	/** A named band of the ground's temperature ([surface], K). */
	enum class Zone(val id: String, val band: Band) {
		SCORCHING("scorching", Band(above = 700.0)),
		HOT("hot", Band(330.0, 700.0)),
		HABITABLE("habitable", Band(265.0, 330.0)),
		COLD("cold", Band(150.0, 265.0)),
		FROZEN("frozen", Band(upTo = 150.0)),
	}

	/** Bodies of any of [builds] (their ids), their ground's [temperature] (K, [surface]), [mass] (Earth masses) and [water] (0 to 1) all in these. */
	data class Found(val builds: List<String> = SOLID, val temperature: Band = Band.ANY, val mass: Band = Band.ANY, val water: Band = Band.ANY) {
		fun fits(build: BodyBuild, mass: Double, surface: Double, water: Double): Boolean =
			build.id in builds && surface in temperature && mass in this.mass && water in this.water
	}

	/** The ground temperatures (K) a class's worlds come in: as [cold] as they get, the [usual], as [hot] as they get. */
	data class Usual(val cold: Double, val usual: Double, val hot: Double)

	/**
	 * How warm a world of this class and [mass] at [temperature] (its equilibrium one, K) is for it: from −1, as cold as
	 * they come, to 1, as hot; 0 the usual (Earth's, for class M). 0 for those whose air or lack of it has more say in it
	 * than their star (no [usual]).
	 */
	fun warmth(mass: Double, temperature: Double): Double {
		val (cold, usual, hot) = usual ?: return 0.0
		val surface = surface(mass, temperature)
		return (if (surface < usual) (surface - usual) / (usual - cold) else (surface - usual) / (hot - usual)).coerceIn(-1.0, 1.0)
	}

	companion object {
		/** The builds with ground. */
		val SOLID = listOf(BodyBuild.ROCKY.id, BodyBuild.DWARF.id)

		private val GIANT = listOf(BodyBuild.GAS_GIANT.id, BodyBuild.ICE_GIANT.id)

		/** The least mass (Earth masses) that keeps air: under it, bare, whatever the temperature. */
		private const val AIRLESS = 0.08

		private val AIRY = Band(above = AIRLESS)

		private fun own(letter: Char) = "astronautics:${letter.lowercase()}"

		private fun air(vararg gases: Pair<String, Double>) = gases.associate { (gas, share) -> "astronautics:$gas" to share }

		private fun ores(vararg ores: Pair<String, Double>) = ores.associate { (ore, much) -> "c:ores/$ore" to much }

		private val GIANT_AIR = air("hydrogen" to 0.8567, "helium" to 0.14, "methane" to 0.003, "ammonia" to 0.0003)

		// The game's own. Their files are generated from these; a galaxy made with no others uses them as they are.
		val D = PlanetClass(own('D'), "D",
			found = listOf(Found(mass = Band(upTo = AIRLESS)), Found(temperature = Zone.SCORCHING.band, mass = Band(AIRLESS, 1.5))),
			hazards = setOf(Hazard.AIRLESS, Hazard.RADIATION),
			volcanoes = Volcanism(arcs = 0.02, lone = 0.02, chains = 0.0, shields = 0.7, active = 0.0, lakes = false),
			// (What fell on it: iron, nickel and what goes with them; nothing water would have gathered, nor life.)
			ores = ores("coal" to 0.0, "iron" to 1.6, "nickel" to 1.8, "gold" to 1.3, "platinum" to 1.6, "copper" to 0.6, "zinc" to 0.7, "redstone" to 0.6, "lapis" to 0.3, "emerald" to 0.3, "diamond" to 0.5))
		// (None's found so: what a star's blast has melted, Wreck.)
		val E = PlanetClass(own('E'), "E",
			hazards = setOf(Hazard.AIRLESS, Hazard.HEAT, Hazard.RADIATION),
			volcanoes = Volcanism(arcs = 0.3, lone = 0.1, chains = 0.0, shields = 0.8, size = 1.3, active = 0.9, lakes = false),
			// (Its heavy metals sunk or boiled up through it, and what the blast itself made; nothing water or life would have.)
			ores = ores("coal" to 0.0, "gold" to 1.8, "platinum" to 1.8, "uranium" to 2.0, "copper" to 1.4, "nickel" to 1.4, "redstone" to 0.5, "lapis" to 0.0, "emerald" to 0.2))
		val H = PlanetClass(own('H'), "H", 0.1,
			listOf(Found(temperature = Zone.HOT.band, mass = AIRY)), usual = Usual(330.0, 420.0, 700.0),
			gases = air("carbon_dioxide" to 0.7, "nitrogen" to 0.3), hazards = setOf(Hazard.THIN_AIR, Hazard.UNBREATHABLE, Hazard.HEAT),
			volcanoes = Volcanism(arcs = 0.2, lone = 0.04, chains = 0.0, shields = 0.5, active = 0.3, lakes = false),
			// (Its seas dried up: copper and salts left behind.)
			ores = ores("coal" to 0.0, "copper" to 1.7, "redstone" to 1.4, "gold" to 1.2, "uranium" to 1.4, "lapis" to 0.6))
		val J = PlanetClass(own('J'), "J", found = listOf(Found(GIANT, mass = Band(upTo = 4000.0))),
			gases = GIANT_AIR, hazards = setOf(Hazard.UNBREATHABLE, Hazard.CRUSHING))
		val K = PlanetClass(own('K'), "K", 0.05,
			listOf(Found(temperature = Band(220.0, 265.0), mass = AIRY, water = Band(upTo = 0.5)), Found(temperature = Band(150.0, 220.0), mass = AIRY, water = Band(upTo = 0.3))),
			usual = Usual(150.0, 215.0, 265.0),
			gases = air("carbon_dioxide" to 0.95, "nitrogen" to 0.03, "argon" to 0.02), hazards = setOf(Hazard.THIN_AIR, Hazard.UNBREATHABLE, Hazard.COLD),
			volcanoes = Volcanism(arcs = 0.06, lone = 0.03, chains = 0.0, shields = 0.9, size = 1.7, active = 0.0, lakes = false),
			// (Rust: iron all through it.)
			ores = ores("coal" to 0.0, "iron" to 2.0, "nickel" to 1.3, "redstone" to 1.3, "copper" to 0.8, "lapis" to 0.4, "diamond" to 0.7, "emerald" to 0.5))
		val L = PlanetClass(own('L'), "L", 0.8,
			listOf(Found(temperature = Zone.HABITABLE.band, mass = AIRY, water = Band(upTo = 0.35)), Found(temperature = Band(220.0, 265.0), mass = AIRY, water = Band(above = 0.5))),
			usual = Usual(220.0, 280.0, 330.0),
			gases = air("nitrogen" to 0.83, "oxygen" to 0.16, "argon" to 0.01),
			volcanoes = Volcanism(arcs = 0.2, chains = 0.15, active = 0.25),
			// (Life, but little, and not for long.)
			ores = ores("coal" to 0.4, "tin" to 1.3, "silver" to 1.2))
		val M = PlanetClass(own('M'), "M", 1.0,
			listOf(Found(temperature = Zone.HABITABLE.band, mass = AIRY, water = Band(0.35, 0.85))), usual = Usual(265.0, 311.0, 330.0),
			gases = air("nitrogen" to 0.78, "oxygen" to 0.21, "argon" to 0.01),
			volcanoes = Volcanism())
		// (Ahead of H, whose heat it shares: the bigger and wetter of them.)
		val N = PlanetClass(own('N'), "N", 90.0,
			listOf(Found(temperature = Band(400.0, 700.0), mass = Band(above = 0.6), water = Band(above = 0.4))), priority = 1,
			gases = air("carbon_dioxide" to 0.965, "nitrogen" to 0.034, "sulfur_dioxide" to 0.001), hazards = setOf(Hazard.UNBREATHABLE, Hazard.TOXIC, Hazard.CRUSHING, Hazard.HEAT),
			volcanoes = Volcanism(arcs = 0.15, lone = 0.1, chains = 0.0, shields = 0.85, size = 1.6, active = 0.6, lakes = false),
			// (Lava and sulfur: what comes up with them, and what's made under great weight.)
			ores = ores("coal" to 0.0, "diamond" to 1.8, "gold" to 1.3, "copper" to 1.4, "zinc" to 1.4, "lead" to 1.5, "redstone" to 1.5, "lapis" to 0.5))
		val O = PlanetClass(own('O'), "O", 1.2,
			listOf(Found(temperature = Zone.HABITABLE.band, mass = AIRY, water = Band(above = 0.85))), usual = Usual(265.0, 311.0, 330.0),
			gases = air("nitrogen" to 0.75, "oxygen" to 0.24, "argon" to 0.01),
			volcanoes = Volcanism(lone = 0.03, chains = 0.8, shields = 0.3, active = 0.5),
			// (Vents on its sea's floor; no forests to bury.)
			ores = ores("coal" to 0.4, "copper" to 1.4, "zinc" to 1.4, "gold" to 1.2, "lapis" to 1.4))
		val P = PlanetClass(own('P'), "P", 0.6,
			listOf(Found(temperature = Band(150.0, 220.0), mass = AIRY, water = Band(above = 0.3)), Found(temperature = Zone.FROZEN.band, mass = AIRY)),
			usual = Usual(50.0, 150.0, 220.0),
			gases = air("nitrogen" to 0.98, "methane" to 0.02), hazards = setOf(Hazard.UNBREATHABLE, Hazard.COLD),
			volcanoes = Volcanism(arcs = 0.12, lone = 0.01, chains = 0.1, active = 0.2),
			// (Old, deep rock, laid bare by its ice.)
			ores = ores("coal" to 0.0, "diamond" to 1.6, "lapis" to 1.4, "emerald" to 1.4, "uranium" to 1.4, "iron" to 0.8, "redstone" to 0.7))
		val T = PlanetClass(own('T'), "T", found = listOf(Found(GIANT, mass = Band(above = 4000.0))),
			gases = GIANT_AIR, hazards = setOf(Hazard.UNBREATHABLE, Hazard.CRUSHING, Hazard.RADIATION))
		val Y = PlanetClass(own('Y'), "Y", 3.0,
			listOf(Found(temperature = Zone.SCORCHING.band, mass = Band(above = 1.5))),
			gases = air("carbon_dioxide" to 0.6, "sulfur_dioxide" to 0.4), hazards = setOf(Hazard.UNBREATHABLE, Hazard.TOXIC, Hazard.HEAT, Hazard.RADIATION),
			volcanoes = Volcanism(arcs = 0.45, lone = 0.12, chains = 0.0, shields = 0.5, size = 1.4, active = 0.9, lakes = false),
			// (All of it melted over and over: heavy metals, brought up by lava; nothing water or life would have made.)
			ores = ores("coal" to 0.0, "gold" to 1.5, "copper" to 1.6, "lead" to 1.4, "platinum" to 1.4, "redstone" to 1.6, "lapis" to 0.0, "emerald" to 0.3))

		/** The game's own classes. */
		val ALL = listOf(D, E, H, J, K, L, M, N, O, P, T, Y)

		/** The temperature (K) of the ground of a world of [mass] (Earth masses) with air: its [equilibrium] one raised by its air, more for bigger worlds. */
		fun surface(mass: Double, equilibrium: Double): Double = equilibrium + 33.0 * minOf(mass, 4.0)

		/** A body's equilibrium temperature (K) at [distance] AU from a star of [luminosity] suns (no albedo). */
		fun equilibrium(luminosity: Double, distance: Double): Double = 278.0 * luminosity.pow(0.25) / sqrt(maxOf(distance, 1e-6))
	}
}

/** The classes a galaxy's bodies are of: [given], and any of the game's own ([PlanetClass.ALL]) they leave out. */
class PlanetClasses(given: List<PlanetClass>) {
	/** By id, so the same whatever order they came in. */
	val all: List<PlanetClass> = (given + PlanetClass.ALL).distinctBy { it.id }.sortedBy { it.id }

	private val byId = all.associateBy { it.id }

	/** The class called [id], or null. */
	operator fun get(id: String): PlanetClass? = byId[id]

	/** [planetClass], one of the game's own, as it is here (a pack may have changed it). */
	fun own(planetClass: PlanetClass): PlanetClass = byId.getValue(planetClass.id)

	/**
	 * The class of a body of [build] and [mass] (Earth masses) at [temperature] (its equilibrium temperature, K), with
	 * [water] in [0, 1) (how wet it formed: its roll): of those it fits, the highest priority's; of several as high, one
	 * by their weights and [pick], the body's own hash. One with ground its star's end has [burnt] is a bare cinder, whatever it was. (One that fits none, as a pack's changes may leave it, is what
	 * the game's own would have it.)
	 */
	fun of(build: BodyBuild, mass: Double, temperature: Double, water: Double, pick: Long, burnt: Boolean = false): PlanetClass {
		if (burnt && !build.giant) return own(PlanetClass.D)
		val surface = PlanetClass.surface(mass, temperature)
		fun fitting(classes: List<PlanetClass>) = classes.filter { c -> c.found.any { it.fits(build, mass, surface, water) } }
		val fits = fitting(all).ifEmpty { fitting(PlanetClass.ALL).map(::own) }.ifEmpty { listOf(own(if (build.giant) PlanetClass.J else PlanetClass.D)) }
		val highest = fits.maxOf { it.priority }
		val drawn = fits.filter { it.priority == highest }
		if (drawn.size == 1) return drawn.single()
		var left = SeededRandom(pick).nextDouble() * drawn.sumOf { it.weight }
		for (c in drawn) { left -= c.weight; if (left < 0.0) return c }
		return drawn.last()
	}

	companion object {
		/** The game's own alone. */
		val OWN = PlanetClasses(emptyList())
	}
}
