package net.kernelpanicsoft.relativity.physics.galaxy

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A kind of galaxy: its [id], a description, and how to build its shape from a galaxy's seed (irregular ones place
 * their clumps by it). Every preset's shape spans about the unit radius.
 */
class GalaxyPreset(val id: String, val description: String, private val build: (SeededRandom) -> GalaxyShape) {
	fun shape(seed: Long): GalaxyShape = build(SeededRandom(Hash.of(seed, 0x5AA9EL)))
}

/** The built-in galaxy kinds, and the limits on a galaxy's size. */
object GalaxyPresets {
	/** About the Milky Way's star count: the most a galaxy may have. */
	const val MILKY_WAY_STARS = 2.0e11

	/** The Milky Way's radius in light years, at [MILKY_WAY_STARS] (a smaller galaxy keeps its stars' spacing). */
	const val MILKY_WAY_RADIUS_LY = 50_000.0

	/** A barred spiral like ours: two major arms off a bar, two minor ones, a bulge and a thin disk. */
	val MILKY_WAY = GalaxyPreset("milky_way", "A barred spiral like ours: a bar, two major and two minor arms") { random ->
		// (Two strong arms from the bar's ends, two weaker between them: each set a disk of its own.)
		val bar = Bar(0.22, 0.07, 0.02, 25.0 * PI / 180.0)
		GalaxyShape(listOf(
			0.48 to ExponentialDisk(0.2, 0.012, armsFrom(bar, 16.0 * PI / 180.0, 0.24, 0.85, ArmRoughness(random.nextLong()), hollow = 0.35)),
			0.30 to ExponentialDisk(0.2, 0.012, SpiralArms(2, 16.0 * PI / 180.0, 0.22, 0.5, phase = bar.angle + PI / 2.0, inner = 0.25,
				roughness = ArmRoughness(random.nextLong(), patchiness = 0.8))),
			0.12 to Spheroid(0.025, 0.7),
			0.10 to bar,
		))
	}

	/** A grand-design spiral: two strong, open arms, no bar. */
	val GRAND_DESIGN = GalaxyPreset("grand_design", "A grand-design spiral: two strong open arms, no bar") { random ->
		GalaxyShape(listOf(
			0.85 to ExponentialDisk(0.22, 0.012, SpiralArms(2, 18.0 * PI / 180.0, 0.25, 0.8, inner = 0.08,
				roughness = ArmRoughness(random.nextLong(), patchiness = 0.35))),
			0.15 to Spheroid(0.03, 0.75),
		))
	}

	/** A barred spiral: a long bar, two arms from its ends. */
	val BARRED_SPIRAL = GalaxyPreset("barred_spiral", "A barred spiral: a long bar and two arms from its ends") { random ->
		val bar = Bar(0.38, 0.08, 0.025, 0.0)
		GalaxyShape(listOf(
			0.72 to ExponentialDisk(0.22, 0.012, armsFrom(bar, 21.0 * PI / 180.0, 0.25, 0.8, ArmRoughness(random.nextLong(), patchiness = 0.45))),
			0.10 to Spheroid(0.03, 0.7),
			0.18 to bar,
		))
	}

	/** A flocculent spiral: many short, patchy arms. */
	val FLOCCULENT = GalaxyPreset("flocculent", "A flocculent spiral: many short, patchy arms") { random ->
		GalaxyShape(listOf(
			0.9 to ExponentialDisk(0.22, 0.014, SpiralArms(7, 25.0 * PI / 180.0, 0.18, 0.5, inner = 0.06,
				roughness = ArmRoughness(random.nextLong(), patchiness = 1.0, waviness = 0.25, spurChance = 0.8))),
			0.1 to Spheroid(0.03, 0.8),
		))
	}

	/** An elliptical: a smooth, flattened spheroid, no disk. */
	val ELLIPTICAL = GalaxyPreset("elliptical", "An elliptical: a smooth, flattened ball of old stars") {
		GalaxyShape(listOf(1.0 to Spheroid(0.18, 0.65)))
	}

	/** A lenticular: a bulge and a disk with no arms. */
	val LENTICULAR = GalaxyPreset("lenticular", "A lenticular: a large bulge and a disk without arms") {
		GalaxyShape(listOf(
			0.6 to ExponentialDisk(0.2, 0.02),
			0.4 to Spheroid(0.06, 0.6),
		))
	}

	/** A ring galaxy: a core and a ring of stars round it. */
	val RING = GalaxyPreset("ring", "A ring galaxy: a core and a bright ring round it") {
		GalaxyShape(listOf(
			0.65 to Ring(0.6, 0.06, 0.02),
			0.2 to Spheroid(0.04, 0.8),
			0.15 to ExponentialDisk(0.3, 0.02),
		))
	}

	/** An irregular: clumps of stars scattered through a thick, lopsided disk (placed by the seed). */
	val IRREGULAR = GalaxyPreset("irregular", "An irregular: clumps of stars in a thick, lopsided disk") { random ->
		val parts = ArrayList<Pair<Double, ShapeComponent>>()
		parts += 0.4 to ExponentialDisk(0.3, 0.06)
		repeat(14) {
			val r = 0.7 * sqrt(random.nextDouble())
			val a = 2.0 * PI * random.nextDouble()
			parts += (0.6 / 14) * random.range(0.4, 1.6) to
				Clump(r * cos(a), random.gaussian() * 0.03, r * sin(a), random.range(0.04, 0.12), random.range(0.3, 0.7))
		}
		GalaxyShape(parts)
	}

	/**
	 * Two arms leaving [bar]'s ends (one from each, at its angle, beginning at its length), of [pitch], [width],
	 * [contrast], made untidy by [roughness]; the disk inside them thinned by [hollow] (the bar's swept it).
	 */
	fun armsFrom(bar: Bar, pitch: Double, width: Double, contrast: Double, roughness: ArmRoughness, hollow: Double = 0.6): SpiralArms =
		SpiralArms(2, pitch, width, contrast, phase = bar.angle, inner = bar.length, start = bar.length, hollow = hollow, roughness = roughness)

	val ALL: List<GalaxyPreset> = listOf(MILKY_WAY, GRAND_DESIGN, BARRED_SPIRAL, FLOCCULENT, ELLIPTICAL, LENTICULAR, RING, IRREGULAR)

	private val byId = ALL.associateBy { it.id }

	/** The preset named [id], if any. */
	fun byId(id: String): GalaxyPreset? = byId[id]
}
