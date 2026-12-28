package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.BodyBuild
import net.kernelpanicsoft.astronautics.physics.galaxy.Giant
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyle
import net.kernelpanicsoft.astronautics.physics.galaxy.GiantStyles
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import kotlin.math.abs
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

/** Giants' air ([Giant]): the same for one seed, its bands and curls within bounds, thicker the deeper. */
class GiantTest {
	private val kinds = listOf(false to 122.0, false to 90.0, false to 250.0, false to 600.0, false to 1100.0, false to 1700.0, true to 63.0, true to 51.0)

	private fun style(ice: Boolean, warm: Double, seed: Long = 0) = GiantStyles.OWN.of(PlanetClass.J, if (ice) BodyBuild.ICE_GIANT else BodyBuild.GAS_GIANT, 100.0, warm, seed)

	private fun Giant(seed: Long, ice: Boolean, warm: Double) = Giant(seed, style(ice, warm, seed), warm)

	/** The game's own styles: whole, and one for any giant. */
	@Test
	fun ownStylesCoverAll() {
		for (style in GiantStyle.ALL) assertTrue(style.wrong() == null, "${style.id}: ${style.wrong()}")
		for (build in listOf(BodyBuild.GAS_GIANT, BodyBuild.ICE_GIANT)) for (warm in 5..4000) assertTrue(GiantStyle.ALL.count { s -> s.found.any { it.fits(build, 100.0, warm.toDouble(), 0.0) } } == 1, "$build at $warm K")
	}

	/** What a class is made of tells: with more methane an ice giant's bluer, with none it isn't blue at all; without ammonia, no high clouds. */
	@Test
	fun gasesTell() {
		val air = PlanetClass.J.gases
		fun ice(methane: Double) = Giant(3, GiantStyle.URANIAN, 58.0, air + ("astronautics:methane" to methane)).zone[0]
		assertTrue(ice(0.0) > ice(0.003) && ice(0.003) > ice(0.01), "red back from it: ${ice(0.0)}, ${ice(0.003)}, ${ice(0.01)}")
		assertTrue(Giant(3, GiantStyle.JOVIAN, 122.0, air - "astronautics:ammonia").decks[0] == 0.0)
	}

	/** A pack's style shares its giants with the game's by weight, and only its own classes'. */
	@Test
	fun stylesShareByWeight() {
		val own = GiantStyle.JOVIAN
		val green = GiantStyle("pack:green", listOf(PlanetClass.J.id), own.found, own.gases, own.high, own.belts, own.deep, own.haze, own.clear, weight = 3.0)
		val styles = GiantStyles(GiantStyle.ALL + green)
		fun share(planetClass: PlanetClass) = (1L..4000L).count { styles.of(planetClass, BodyBuild.GAS_GIANT, 100.0, 120.0, it) == green } / 4000.0
		assertTrue(abs(share(PlanetClass.J) - 0.75) < 0.03 && share(PlanetClass.T) == 0.0, "${share(PlanetClass.J)} of class J, ${share(PlanetClass.T)} of T")
	}

	@Test
	fun sameForOneSeedAndWithinBounds() {
		for ((ice, warm) in kinds) for (seed in 1L..20L) {
			val giant = Giant(seed, ice, warm)
			assertContentEquals(giant.bands, Giant(seed, ice, warm).bands)
			for (i in 0 until Giant.BANDS) {
				val (open, stain, wind, rough) = giant.bands.slice(i * 4 until i * 4 + 4)
				assertTrue(open in 0f..1f && stain in 0f..1f && abs(wind) <= 1f && rough in 0f..1f, "$ice $warm $seed at $i: $open $stain $wind $rough")
			}
			assertTrue(giant.storms.size <= Giant.STORMS)
			assertTrue((giant.zone + giant.belt + giant.deep).all { it in 0.0..1.0 })
		}
	}

	@Test
	fun curlsMoveCloudsAStepFromTheirBand() {
		val swirls = Giant(7, false, 122.0).swirls(256)
		val moved = (swirls.indices step 4).map { abs(swirls[it]) }
		assertTrue(moved.max() < 0.4f, "a cloud's come ${moved.max()} radians")
		assertTrue(moved.average() > 0.002, "clouds hardly curled: ${moved.average()}")
	}

	@Test
	fun thickerTheDeeper() {
		for ((ice, warm) in kinds) {
			val giant = Giant(3, ice, warm)
			assertTrue(giant.thickness(-6.0) > 10.0 * giant.thickness(-4.6))
			assertTrue(giant.about(-5.0, 1.0, 5.5).sum() < giant.about(0.5, 1.0, 5.5).sum())
			// (Its star's light comes straight to its top, hardly under its clouds, and not at all by night.)
			assertTrue(giant.straight(10.0, 1.0).all { it > 0.99 } && giant.straight(-4.0, 1.0).all { it < 0.01 } && giant.straight(10.0, -0.5).all { it < 0.01 })
		}
		assertTrue(abs(Giant.pressure(-4.60517) - 100.0) < 1e-3 && abs(Giant.pressure(2.0) - exp(-2.0)) < 1e-12)
	}
}
