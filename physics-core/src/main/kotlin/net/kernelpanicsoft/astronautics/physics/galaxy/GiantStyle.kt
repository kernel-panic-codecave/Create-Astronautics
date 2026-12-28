package net.kernelpanicsoft.astronautics.physics.galaxy

/**
 * How a gas or ice giant looks ([Giant]): what colour each of its [gases] is, how they mix in its three decks of cloud
 * ([high], [belts] and [deep]) and the [haze] over them, how [clear] the gas between is, and its [bands], [winds],
 * [turbulence] and [storms]. For giants of any of [classes] (their ids) that any of [found] fits, by their equilibrium
 * temperature as they've no ground; of several that fit one, one by [weight] ([GiantStyles.of]). What gases a giant has,
 * and how much of each, is its class's ([PlanetClass.gases]).
 *
 * Within what a style says, each giant's own: by its seed, and by how cold it is ([cools]).
 */
class GiantStyle(
	val id: String,
	val classes: List<String>,
	val found: List<PlanetClass.Found>,
	val gases: Map<String, Gas>,
	val high: Deck,
	val belts: Deck,
	val deep: Deck,
	val haze: Deck,
	val clear: List<Double>,
	val cools: Cools = Cools(),
	val bands: Bands = Bands(),
	val winds: Winds = Winds(),
	val turbulence: Turbulence = Turbulence(),
	val storms: Storms = Storms(),
	val weight: Double = 1.0,
) {
	/** The same style under the id [id]. */
	fun called(id: String) = GiantStyle(id, classes, found, gases, high, belts, deep, haze, clear, cools, bands, winds, turbulence, storms, weight)

	override fun toString(): String = id

	/** What's wrong with it, if anything: a gas mixed in that it has no colour for there. */
	fun wrong(): String? = Layer.entries.firstNotNullOfOrNull { layer ->
		val deck = deck(layer)
		(listOf(deck.gas) + deck.stirred.map { it.gas }).firstOrNull { gases[it]?.colours?.containsKey(layer) != true }?.let { "no colour for $it in ${layer.id}" }
	}

	fun deck(layer: Layer): Deck = when (layer) { Layer.HIGH -> high; Layer.BELTS -> belts; Layer.DEEP -> deep; Layer.HAZE -> haze }

	/** Where its gases show. */
	enum class Layer(val id: String) { HIGH("high"), BELTS("belts"), DEEP("deep"), HAZE("haze") }

	/** What a gas (or what comes of it) looks like in each layer in full light (red, green and blue, 0 to 1); and at what [share] of a class's gases there's as much of it as the style says: more or less by its class's. Null: always. */
	data class Gas(val colours: Map<Layer, List<Double>>, val share: Double? = null)

	/** A layer made of [gas], [depth] deep straight down, others [stirred] into it one after another. */
	data class Deck(val gas: String, val depth: Vary, val stirred: List<Stir> = emptyList())

	/** [much] (0 to 1) of [gas] stirred into what's there. */
	data class Stir(val gas: String, val much: Vary)

	/** An amount: [base], and as much more as [cold] for the coldest and [seed] by the giant's own luck. */
	data class Vary(val base: Double = 0.0, val cold: Double = 0.0, val seed: Double = 0.0) {
		fun of(cold: Double, luck: Double): Double = base + this.cold * cold + seed * luck
	}

	/** How cold a giant is, 0 to 1: none at [from] (K) and all at [to]; [seed]: either way by its own luck. */
	data class Cools(val from: Double = 125.0, val to: Double = 85.0, val seed: Double = 0.0) {
		fun of(temperature: Double, luck: Double): Double = ((from - temperature) / (from - to) + seed * (luck - 0.5)).coerceIn(0.0, 1.0)
	}

	/** Anywhere from [min] to [max], by a giant's seed. */
	data class Span(val min: Double, val max: Double) {
		constructor(only: Double) : this(only, only)

		fun of(random: SeededRandom): Double = if (min < max) random.range(min, max) else min
	}

	/**
	 * Its bands: how [wide] (radians of latitude); how [blended] at their edges (of their width); how open the high clouds
	 * are over its pale zones and its belts, 0 to 1; and from what latitude, over how much, they're lost in its [poles].
	 */
	data class Bands(val wide: Span = Span(0.17, 0.26), val blended: Double = 0.10, val zones: Span = Span(0.06, 0.16), val belts: Span = Span(0.7, 1.0), val poles: Double = 0.95, val fading: Double = 0.35)

	/** Its winds: the fastest's [speed] (blocks a second), so much more if it's [cold]; those that blow west, over those east ([back]); how far from its equator the fast ones blow ([middle], radians), and the rest over them ([away]). */
	data class Winds(val speed: Span = Span(120.0, 200.0), val cold: Double = 0.0, val back: Double = 0.6, val middle: Double = 0.45, val away: Double = 0.25)

	/** How far its eddies [curl] its clouds and its winds draw them out ([shear]); how [rough] even its calmest bands are, 0 to 1; how [fine] the streaks along them. */
	data class Turbulence(val curl: Double = 0.16, val shear: Double = 0.22, val rough: Double = 0.35, val fine: Double = 1.0)

	/**
	 * Its oval storms, from [least] to [most] of them: how [wide] the first is (radians), the others over it ([lesser]),
	 * how high over their width ([tall]), how far from its equator ([latitude], radians), how they wind its clouds
	 * ([winding]), and what the first ([great]) and the others look like.
	 */
	data class Storms(
		val least: Int = 1, val most: Int = 3, val wide: Span = Span(0.11, 0.17), val lesser: Span = Span(0.35, 0.6), val tall: Span = Span(0.5, 0.65),
		val latitude: Span = Span(0.3, 0.75), val winding: Span = Span(3.0, 5.0), val great: Tint = PALE, val others: Tint = PALE,
	)

	/** [much] of the colour [into] in [from]. */
	data class Tint(val from: Shade, val into: Shade, val much: Span)

	/** A colour: that of a [layer] of the giant's own, or a [given] one. */
	data class Shade(val layer: Layer? = null, val given: List<Double>? = null)

	companion object {
		private val PALE = Tint(Shade(Layer.HIGH), Shade(given = listOf(1.0, 1.0, 1.0)), Span(0.3))

		private fun id(name: String) = "astronautics:$name"
		private fun found(build: BodyBuild, above: Double = Double.NEGATIVE_INFINITY, upTo: Double = Double.POSITIVE_INFINITY) =
			listOf(PlanetClass.Found(listOf(build.id), PlanetClass.Band(above, upTo)))
		private val GIANTS = listOf(PlanetClass.J.id, PlanetClass.T.id)

		private fun gas(high: List<Double>? = null, belts: List<Double>? = null, deep: List<Double>? = null, haze: List<Double>? = null, share: Double? = null) =
			Gas(listOfNotNull(high?.let { Layer.HIGH to it }, belts?.let { Layer.BELTS to it }, deep?.let { Layer.DEEP to it }, haze?.let { Layer.HAZE to it }).toMap(), share)
		private fun deck(gas: String, depth: Double, vararg stirred: Stir) = Deck(id(gas), Vary(depth), stirred.toList())

		/** The game's: a giant whose every layer's one gas's, [decks] deep, its haze [haze]. */
		private fun plain(name: String, above: Double, upTo: Double, gas: String, looks: Gas, decks: List<Double>, haze: Double, clear: List<Double>, speed: Span) =
			GiantStyle(id(name), GIANTS, found(BodyBuild.GAS_GIANT, above, upTo), mapOf(id(gas) to looks), deck(gas, decks[0]), deck(gas, decks[1]), deck(gas, decks[2]), deck(gas, haze), clear, winds = Winds(speed))

		/** Jupiter's kind: ammonia's cream clouds over belts of rusty sulfides; colder, more golden under more haze, as Saturn. */
		val JOVIAN = GiantStyle(id("jovian"), GIANTS, found(BodyBuild.GAS_GIANT, upTo = 150.0),
			mapOf(
				id("ammonia") to gas(high = listOf(0.88, 0.80, 0.66), haze = listOf(0.97, 0.85, 0.66), share = 0.0003),
				id("hydrocarbons") to gas(high = listOf(0.90, 0.75, 0.40), belts = listOf(0.64, 0.42, 0.13), haze = listOf(0.95, 0.81, 0.50)),
				id("ammonium_hydrosulfide") to gas(belts = listOf(0.50, 0.17, 0.03)),
				id("sulfur") to gas(belts = listOf(0.55, 0.28, 0.07)),
				id("water") to gas(deep = listOf(0.26, 0.16, 0.11)),
			),
			high = deck("ammonia", 5.0, Stir(id("hydrocarbons"), Vary(cold = 0.75, seed = 0.25))),
			belts = deck("ammonium_hydrosulfide", 8.0, Stir(id("sulfur"), Vary(seed = 1.0)), Stir(id("hydrocarbons"), Vary(cold = 0.8))),
			deep = deck("water", 30.0),
			haze = Deck(id("ammonia"), Vary(0.16, cold = 0.40), listOf(Stir(id("hydrocarbons"), Vary(cold = 1.0)))),
			clear = listOf(0.03, 0.06, 0.12), winds = Winds(cold = 200.0),
			storms = Storms(great = Tint(Shade(given = listOf(0.62, 0.24, 0.11)), Shade(Layer.BELTS), Span(0.0, 0.6))))

		/** Too warm for ammonia's clouds: water's, white. */
		val WATERY = GiantStyle(id("watery"), GIANTS, found(BodyBuild.GAS_GIANT, 150.0, 350.0),
			mapOf(
				id("water") to gas(high = listOf(0.92, 0.94, 0.96), belts = listOf(0.52, 0.62, 0.74), deep = listOf(0.10, 0.18, 0.32), haze = listOf(0.95, 0.97, 1.0)),
				id("sulfur") to gas(belts = listOf(0.66, 0.60, 0.52)),
			),
			high = deck("water", 6.0), belts = deck("water", 5.0, Stir(id("sulfur"), Vary(seed = 1.0))), deep = deck("water", 25.0), haze = deck("water", 0.08),
			clear = listOf(0.05, 0.12, 0.30), winds = Winds(Span(150.0, 300.0)))

		/** Too warm for any cloud, till rock's: clear and blue, deep down. */
		val CLOUDLESS = plain("cloudless", 350.0, 900.0, "hydrogen", gas(listOf(0.36, 0.48, 0.70), listOf(0.12, 0.22, 0.48), listOf(0.03, 0.06, 0.16), listOf(0.70, 0.82, 1.0)),
			listOf(0.25, 1.0, 20.0), 0.10, listOf(0.08, 0.20, 0.52), Span(400.0, 900.0))

		/** Sodium's and potassium's vapour: nearly black, and glowing dully. */
		val ALKALINE = plain("alkaline", 900.0, 1400.0, "sodium", gas(listOf(0.30, 0.24, 0.24), listOf(0.13, 0.09, 0.11), listOf(0.05, 0.03, 0.04), listOf(0.62, 0.52, 0.55)),
			listOf(0.8, 3.0, 20.0), 0.25, listOf(0.06, 0.12, 0.22), Span(800.0, 1500.0))

		/** Clouds of rock and iron. */
		val ROCKY = plain("rock_clouds", 1400.0, Double.POSITIVE_INFINITY, "silicates", gas(listOf(0.72, 0.68, 0.58), listOf(0.42, 0.30, 0.22), listOf(0.22, 0.10, 0.06), listOf(0.86, 0.80, 0.70)),
			listOf(3.0, 6.0, 25.0), 0.30, listOf(0.05, 0.10, 0.20), Span(1000.0, 2000.0))

		/** An ice giant's: methane, bluer the colder; red doesn't come back out of it. */
		private fun icy(name: String, above: Double, upTo: Double, least: Int, most: Int): GiantStyle {
			val blue = listOf(Stir(id("methane"), Vary(cold = 1.0)))
			fun deck(depth: Vary) = Deck(id("hydrogen_sulfide"), depth, blue)
			val dark = Tint(Shade(Layer.BELTS), Shade(Layer.DEEP), Span(0.5))
			return GiantStyle(id(name), GIANTS, found(BodyBuild.ICE_GIANT, above, upTo),
				mapOf(
					id("hydrogen_sulfide") to gas(listOf(0.62, 0.86, 0.88), listOf(0.36, 0.68, 0.72), listOf(0.10, 0.34, 0.40), listOf(0.70, 0.97, 1.0)),
					id("methane") to gas(listOf(0.42, 0.66, 0.92), listOf(0.13, 0.30, 0.66), listOf(0.03, 0.10, 0.34), listOf(0.55, 0.85, 1.0), share = 0.003),
				),
				deck(Vary(0.35)), deck(Vary(2.5)), deck(Vary(14.0)), deck(Vary(0.35, cold = -0.2)), listOf(0.10, 0.16, 0.38),
				Cools(62.0, 48.0, 0.4), Bands(Span(0.55, 0.8)), Winds(Span(250.0, 500.0)), Turbulence(fine = 0.45), Storms(least, most, great = dark, others = dark))
		}

		/** Uranus's kind: pale, few bands, hardly a storm. */
		val URANIAN = icy("uranian", 55.0, Double.POSITIVE_INFINITY, 0, 1)

		/** Neptune's: colder, bluer, a dark storm or two. */
		val NEPTUNIAN = icy("neptunian", Double.NEGATIVE_INFINITY, 55.0, 1, 2)

		/** The game's own. */
		val ALL = listOf(JOVIAN, WATERY, CLOUDLESS, ALKALINE, ROCKY, URANIAN, NEPTUNIAN)
	}
}

/** The styles giants are of: [given], or the game's own ([GiantStyle.ALL]) for one that none of them fits. */
class GiantStyles(given: List<GiantStyle>) {
	/** By id, so the same whatever order they came in. */
	val all: List<GiantStyle> = given.sortedBy { it.id }

	/** The style of a giant of [planetClass], [build] and [mass] (Earth masses) at [temperature] (its equilibrium one, K): of those that fit it, one by their weights and [pick], its own hash. */
	fun of(planetClass: PlanetClass, build: BodyBuild, mass: Double, temperature: Double, pick: Long): GiantStyle {
		fun fitting(styles: List<GiantStyle>) = styles.filter { style -> style.found.any { it.fits(build, mass, temperature, 0.0) } }
		val fits = fitting(all.filter { planetClass.id in it.classes }).ifEmpty { fitting(GiantStyle.ALL) }.ifEmpty { listOf(GiantStyle.JOVIAN) }
		if (fits.size == 1) return fits.single()
		var left = SeededRandom(Hash.of(pick, 0x57)).nextDouble() * fits.sumOf { it.weight }
		for (style in fits) { left -= style.weight; if (left < 0.0) return style }
		return fits.last()
	}

	companion object {
		/** The game's own alone. */
		val OWN = GiantStyles(GiantStyle.ALL)
	}
}
