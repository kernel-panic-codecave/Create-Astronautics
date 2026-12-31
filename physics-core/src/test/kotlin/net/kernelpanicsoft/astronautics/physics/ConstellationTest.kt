package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Constellation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Satellites put up together: enough of them in sight everywhere, always; and those over one side staying there. */
class ConstellationTest {
	private val earth = 1273.2

	@Test
	fun everywhere() {
		// (As a sum of its own had them, but for their patterns.)
		for ((high, most) in listOf(6176.0 to 10, 2000.0 to 13)) {
			val it = Constellation.everywhere(earth, earth + high, 3) ?: error("none found")
			assertEquals(most, it.count, "$high up")
			// (At other places and times than it was found by.)
			val places = Constellation.places(5000)
			val low = (0 until 200).minOf { k -> it.inSight(places, earth, 2 * PI * k / 200).let { all -> all.count { n -> n >= 3 } / all.size.toDouble() } }
			println("$high up: $it, at least $low of it with three in sight")
			assertTrue(low > 0.995, "$high up, at worst $low of it has three in sight")
		}
	}

	@Test
	fun orbits() {
		val it = Constellation(10, 5, 2, 0.9, 5000.0)
		for (n in 0 until 10) {
			val a = it.orbit(n, 3.0e8, 100.0, 5000.0)
			val r = DoubleArray(3); a.at(9000.0, r, null)
			val b = DoubleArray(3); it.orbit(n, 3.0e8, 100.0, 9000.0).at(9000.0, b, null)
			assertTrue((0..2).all { k -> abs(r[k] - b[k]) < 1e-3 }, "slot $n isn't where its orbit takes it")
			assertEquals(5000.0, sqrt(r.sumOf { x -> x * x }), 1e-3)
		}
	}

	@Test
	fun overOnePlace() {
		val gm = 3.0e8; val day = 32_400.0
		val radius = Constellation.still(gm, day)
		val it = Constellation.over(radius / 5.85, radius, 3, 0.7)
		val r = DoubleArray(3)
		for (t in listOf(0.0, 10_000.0, 200_000.0)) {
			it.orbit(1, gm, 0.0, t).at(t, r, null)
			val a = 0.7 + 2 * PI * t / day
			assertTrue(r[0] * cos(a) - r[2] * sin(a) > radius * (1 - 1e-9), "after $t s it's not over where it was")
		}
	}
}
