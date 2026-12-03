package net.kernelpanicsoft.astronautics.physics.galaxy

/**
 * A kind of galaxy: its [id], a description, and its [design] (its components: GalaxyDesign), which builds its shape
 * from a galaxy's seed. Every preset's shape spans about the unit radius. A custom one ([GalaxyPresets.custom]) is a
 * design of the player's own, often a preset's changed.
 */
class GalaxyPreset(val id: String, val description: String, val design: GalaxyDesign) {
	fun shape(seed: Long): GalaxyShape = design.shape(Hash.of(seed, 0x5AA9EL))

	val custom: Boolean get() = id == GalaxyPresets.CUSTOM
}

/** The built-in galaxy kinds, and the limits on a galaxy's size. */
object GalaxyPresets {
	/** About the Milky Way's star count: the most a galaxy may have. */
	const val MILKY_WAY_STARS = 2.0e11

	/** The Milky Way's radius in light years, at [MILKY_WAY_STARS] (a smaller galaxy keeps its stars' spacing). */
	const val MILKY_WAY_RADIUS_LY = 50_000.0

	/** A custom design's id. */
	const val CUSTOM = "custom"

	private fun c(kind: ComponentKind, weight: Double, vararg values: Pair<String, Double>) = DesignComponent(kind, weight, kind.values(*values))

	/** A barred spiral like ours: two major arms off a bar, two minor ones, a bulge and a thin disk. */
	val MILKY_WAY = GalaxyPreset("milky_way", "A barred spiral like ours: a bar, two major and two minor arms", GalaxyDesign(listOf(
		c(ComponentKinds.BARRED_DISK, 0.58, "bar_share" to 0.17, "bar_length" to 0.22, "bar_breadth" to 0.07, "bar_angle" to 25.0,
			"scale_length" to 0.2, "pitch" to 16.0, "arm_width" to 0.24, "contrast" to 0.85, "hollow" to 0.35),
		c(ComponentKinds.DISK, 0.30, "scale_length" to 0.2, "pitch" to 16.0, "arm_width" to 0.22, "contrast" to 0.5, "phase" to 115.0,
			"inner" to 0.25, "patchiness" to 0.8),
		c(ComponentKinds.BULGE, 0.12, "scale" to 0.025, "flattening" to 0.7),
	)))

	/** A grand-design spiral: two strong, open arms, no bar. */
	val GRAND_DESIGN = GalaxyPreset("grand_design", "A grand-design spiral: two strong open arms, no bar", GalaxyDesign(listOf(
		c(ComponentKinds.DISK, 0.85, "pitch" to 18.0, "arm_width" to 0.25, "contrast" to 0.8, "inner" to 0.08, "patchiness" to 0.35),
		c(ComponentKinds.BULGE, 0.15, "scale" to 0.03, "flattening" to 0.75),
	)))

	/** A barred spiral: a long bar, two arms from its ends. */
	val BARRED_SPIRAL = GalaxyPreset("barred_spiral", "A barred spiral: a long bar and two arms from its ends", GalaxyDesign(listOf(
		c(ComponentKinds.BARRED_DISK, 0.9, "bar_share" to 0.2, "bar_length" to 0.38, "bar_breadth" to 0.08, "scale_length" to 0.22,
			"pitch" to 21.0, "arm_width" to 0.25, "contrast" to 0.8, "patchiness" to 0.45, "hollow" to 0.6),
		c(ComponentKinds.BULGE, 0.10, "scale" to 0.03, "flattening" to 0.7),
	)))

	/** A flocculent spiral: many short, patchy arms. */
	val FLOCCULENT = GalaxyPreset("flocculent", "A flocculent spiral: many short, patchy arms", GalaxyDesign(listOf(
		c(ComponentKinds.DISK, 0.9, "thickness" to 0.014, "arms" to 7.0, "pitch" to 25.0, "arm_width" to 0.18, "contrast" to 0.5,
			"inner" to 0.06, "patchiness" to 1.0, "waviness" to 14.0, "spurs" to 0.8),
		c(ComponentKinds.BULGE, 0.1, "scale" to 0.03, "flattening" to 0.8),
	)))

	/** An elliptical: a smooth, flattened spheroid, no disk. */
	val ELLIPTICAL = GalaxyPreset("elliptical", "An elliptical: a smooth, flattened ball of old stars", GalaxyDesign(listOf(
		c(ComponentKinds.BULGE, 1.0, "scale" to 0.18, "flattening" to 0.65),
	)))

	/** A lenticular: a bulge and a disk with no arms. */
	val LENTICULAR = GalaxyPreset("lenticular", "A lenticular: a large bulge and a disk without arms", GalaxyDesign(listOf(
		c(ComponentKinds.DISK, 0.6, "scale_length" to 0.2, "thickness" to 0.02, "arms" to 0.0),
		c(ComponentKinds.BULGE, 0.4, "scale" to 0.06, "flattening" to 0.6),
	)))

	/** A ring galaxy: a core and a ring of stars round it. */
	val RING = GalaxyPreset("ring", "A ring galaxy: a core and a bright ring round it", GalaxyDesign(listOf(
		c(ComponentKinds.RING, 0.65, "radius" to 0.6, "width" to 0.06, "thickness" to 0.02),
		c(ComponentKinds.BULGE, 0.2, "scale" to 0.04, "flattening" to 0.8),
		c(ComponentKinds.DISK, 0.15, "scale_length" to 0.3, "thickness" to 0.02, "arms" to 0.0),
	)))

	/** An irregular: clumps of stars scattered through a thick, lopsided disk (placed by the seed). */
	val IRREGULAR = GalaxyPreset("irregular", "An irregular: clumps of stars in a thick, lopsided disk", GalaxyDesign(listOf(
		c(ComponentKinds.DISK, 0.4, "scale_length" to 0.3, "thickness" to 0.06, "arms" to 0.0),
		c(ComponentKinds.CLUMPS, 0.6, "count" to 14.0, "spread" to 0.7, "size" to 0.08, "flattening" to 0.5),
	)))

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

	/** A galaxy of the player's own [design]. */
	fun custom(design: GalaxyDesign): GalaxyPreset = GalaxyPreset(CUSTOM, "A galaxy of your own design", design)

	/** The preset a world saved: [id]'s, or its custom [design] (text); the Milky Way if neither reads. */
	fun of(id: String, design: String?): GalaxyPreset =
		byId(id) ?: design?.let(GalaxyDesign::decode)?.let(::custom) ?: MILKY_WAY
}
