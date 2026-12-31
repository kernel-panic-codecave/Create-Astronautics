package net.kernelpanicsoft.astronautics.physics

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What a warp drive's power does (docs/space.md: warp drives by size): it keeps a bubble's wall up, so how high a warp it reaches goes by how much
 * there is of it for each block of wall ([reaches]). And how much farther a warp takes a ship out where nothing curves space ([medium]).
 */
object WarpPower {
	/** How much power a drive of so many tiers has, one tier's being 1 (as a beacon's base, each tier's far bigger than the last); and a compact one. */
	private val TIERS = doubleArrayOf(0.0, 1.0, 5.0, 20.0, 60.0)
	const val COMPACT = 0.2

	/** As much wall (square blocks) as one tier takes to warp 5: a small ship's bubble. */
	private const val WALL = 1500.0

	/** The most any reaches. */
	private const val MOST = 9.99

	/** Past a system's edge, how far (astronomical units) till a warp goes half as much farther as it ever does. */
	const val OPENS = 1000.0

	fun of(tiers: Int): Double = TIERS[tiers.coerceIn(TIERS.indices)]

	/** The highest warp [power] keeps a bubble of [wall] square blocks up at. */
	fun reaches(power: Double, wall: Double): Double {
		if (power <= 0.0) return 0.0
		val root = sqrt(power * WALL / wall.coerceAtLeast(1.0))
		return (10.0 * root / (1.0 + root)).coerceAtMost(MOST)
	}

	/** How much wall (square blocks) a bubble of semi-axes [a], [b], [c] has (Thomsen's: within a hundredth). */
	fun wall(a: Double, b: Double, c: Double): Double {
		val p = 1.6075
		return 4.0 * PI * (((a * b).pow(p) + (a * c).pow(p) + (b * c).pow(p)) / 3.0).pow(1.0 / p)
	}

	/** How long one bead of exotic matter and one of degenerate last one tier's drive, run as high as it reaches (seconds). */
	private const val LASTS = 600.0

	/**
	 * How many beads of each a drive of so much [power] takes a second at [warp], as high as it [reaches] being all it can do: by how fast that takes it, so a
	 * bead's as far at any warp, and as the root of its power, so it's about as far for a small drive as for a big one (some five light years between stars).
	 */
	fun takes(power: Double, warp: Double, reaches: Double): Double =
		if (warp <= 0.0 || reaches <= 0.0) 0.0 else reaches.coerceAtMost(MOST).let { most -> sqrt(power) / LASTS * (WarpScale.speed(minOf(warp, most)) / WarpScale.speed(most)) }

	/** How many times as far a warp takes a ship [out] astronomical units past the edge of the nearest star's system: once inside it, up to [most] times between the stars. */
	fun medium(out: Double, most: Double): Double = 1.0 + (most - 1.0).coerceAtLeast(0.0) * out.coerceAtLeast(0.0).let { it / (it + OPENS) }
}
