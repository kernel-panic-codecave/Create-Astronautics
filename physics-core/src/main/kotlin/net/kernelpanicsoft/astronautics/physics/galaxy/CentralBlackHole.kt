package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.pow

/**
 * A galaxy's central (supermassive) black hole, at its centre: its [mass] in suns. The Milky Way's is 4.3 million; a
 * galaxy's grows with its size ([GROWTH] of its radius) and its share of bulge (an elliptical's, all bulge, is about four
 * and a half times as massive for its size), and is never under [LEAST_MASS]. In step with the radius itself, a small
 * galaxy's would be no supermassive one, its tides tearing a ship apart far outside its horizon.
 */
class CentralBlackHole(val mass: Double) {
	/** Its Schwarzschild radius in light years (2GM/c²: 2.95 km a sun). */
	val schwarzschildRadius: Double get() = mass * SCHWARZSCHILD_LY_PER_SUN

	companion object {
		/** The Milky Way's (Sagittarius A*), in suns. */
		const val MILKY_WAY_MASS = 4.3e6

		/** The Milky Way's share of bulge stars (its bulge and bar, as its preset has them). */
		const val MILKY_WAY_BULGE = 0.2186

		/** The least share of bulge counted (a galaxy without one still has a modest hole). */
		const val LEAST_BULGE = 0.02

		/** 2GM/c² for a sun, in light years (2,953 m). */
		const val SCHWARZSCHILD_LY_PER_SUN = 2953.0 / 9.4607e15

		/** How steeply its mass grows with the galaxy's radius: from the smallest galaxies to the Milky Way, some fourfold. */
		const val GROWTH = 0.25

		/** The least one's mass, in suns: supermassive still, and a ship whole at its horizon. */
		const val LEAST_MASS = 1.0e6

		/** The central black hole of a galaxy [radius] light years in radius, with [bulge] of its stars bulge. */
		fun of(radius: Double, bulge: Double): CentralBlackHole = CentralBlackHole(maxOf(LEAST_MASS,
			MILKY_WAY_MASS * (radius / GalaxyPresets.MILKY_WAY_RADIUS_LY).pow(GROWTH) * maxOf(bulge, LEAST_BULGE) / MILKY_WAY_BULGE))
	}
}
