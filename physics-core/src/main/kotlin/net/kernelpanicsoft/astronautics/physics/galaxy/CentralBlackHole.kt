package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.pow

/**
 * A galaxy's central (supermassive) black hole, at its centre: its [mass] in suns. The Milky Way's is 4.3 million; a
 * galaxy's grows with its size as its radius does (the cube root of its stars: a smaller galaxy a scaled-down Milky
 * Way) and with its share of bulge (an elliptical's, all bulge, is about four and a half times as massive for its size).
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

		/** The central black hole of a galaxy of [stars] stars with [bulge] of them bulge. */
		fun of(stars: Double, bulge: Double): CentralBlackHole =
			CentralBlackHole(MILKY_WAY_MASS * (stars / GalaxyPresets.MILKY_WAY_STARS).pow(1.0 / 3.0) * maxOf(bulge, LEAST_BULGE) / MILKY_WAY_BULGE)
	}
}
