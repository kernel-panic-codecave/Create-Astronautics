package net.kernelpanicsoft.astronautics.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How high a warp a drive reaches by its tiers and its ship's size, and how long the way between two stars is by it. */
class WarpPowerTest {
	private val small = WarpPower.wall(10.3, 7.7, 15.4)
	private val capital = WarpPower.wall(93.0, 37.0, 56.0)

	@Test
	fun aRoundBubblesWall() = assertEquals(4.0 * PI * 49.0, WarpPower.wall(7.0, 7.0, 7.0), 1e-6)

	@Test
	fun moreTiersAndSmallerShipsGoHigher() {
		for (wall in listOf(small, capital)) {
			val each = (0..4).map { WarpPower.reaches(WarpPower.of(it), wall) }
			println("Warp by tiers, $wall of wall: ${each.map { "%.1f".format(it) }}, compact ${"%.1f".format(WarpPower.reaches(WarpPower.COMPACT, wall))}")
			assertTrue(each.zipWithNext().all { (a, b) -> b > a } && each[0] == 0.0 && each[4] < 10.0)
		}
		assertTrue(abs(WarpPower.reaches(WarpPower.of(1), small) - 5.0) < 0.3, "A small ship on one tier")
		assertTrue(WarpPower.reaches(WarpPower.of(4), capital) > 5.0, "A capital ship on four")
		assertTrue(WarpPower.reaches(WarpPower.COMPACT, small) in 2.5..3.5, "A small ship on a compact drive")
		assertTrue(WarpPower.reaches(WarpPower.COMPACT, capital) < 1.0, "A capital ship on a compact drive goes past light")
	}

	/** How far a bead of each takes a small ship between the stars at each tier's highest: some light years, whichever it is; and as far at half that. */
	@Test
	fun aBeadIsAsFarByAny() {
		fun far(power: Double, share: Double = 1.0): Double {
			val top = WarpPower.reaches(power, small)
			// (Years of light's: 63 241 astronomical units, 99.7 seconds of light each.)
			return WarpScale.speed(top * share) * 250.0 / WarpPower.takes(power, top * share, top) / 99.7 / 63_241.0
		}
		val each = (1..4).map { far(WarpPower.of(it)) }
		println("Light years to a bead of each, by tiers: ${each.map { "%.1f".format(it) }}, compact ${"%.1f".format(far(WarpPower.COMPACT))}")
		assertTrue(each.all { it in 3.0..12.0 } && abs(far(5.0, 0.5) / far(5.0) - 1.0) < 1e-9)
		assertEquals(0.0, WarpPower.takes(1.0, 0.0, 5.0))
		// (One by itself, on no ship, is told it reaches 10.)
		assertTrue(WarpPower.takes(1.0, 9.0, 10.0) in 0.0..1.0 / 600.0)
	}

	/** Four light years (73 days of light's own at the game's scale), a tick at a time, from one system's edge to the next's: minutes at a high warp, most of an hour on a compact drive. */
	@Test
	fun betweenTwoStars() {
		val year = 63_241.0
		fun takes(warp: Double): Double {
			var at = 0.0
			var ticks = 0
			while (at < 4.0 * year) {
				// (An astronomical unit's some hundred seconds of light.)
				at += WarpScale.speed(warp) * WarpPower.medium(minOf(at, 4.0 * year - at), 250.0) / 99.7 * 0.05
				ticks++
			}
			return ticks / 20.0
		}
		for (warp in listOf(3.0, 5.0, 7.0, 9.0)) println("Four light years at warp $warp: ${takes(warp)} s")
		assertTrue(takes(9.0) in 40.0..180.0 && takes(5.0) in 300.0..1200.0 && takes(3.0) in 2000.0..6000.0)
	}
}
