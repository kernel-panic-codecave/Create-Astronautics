package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.WindField
import java.util.Random
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A planet's winds (WindField): blowing the way each latitude's do, round lows and highs as they should, and the air followed back along them. */
class WindFieldTest {
	private val field = WindField(42L)

	private fun way(latitude: Double, longitude: Double) = doubleArrayOf(cos(latitude) * cos(longitude), sin(latitude), cos(latitude) * sin(longitude))

	/** The wind's east and north at a place. */
	private fun wind(latitude: Double, longitude: Double, t: Double, eddies: Array<WindField.Eddy> = field.eddies(t)): Pair<Double, Double> {
		val p = way(latitude, longitude); val v = DoubleArray(3)
		field.wind(p[0], p[1], p[2], t, eddies, v)
		assertEquals(0.0, p[0] * v[0] + p[1] * v[1] + p[2] * v[2], 1.0e-12, "along the ground")
		return -sin(longitude) * v[0] + cos(longitude) * v[2] to -sin(latitude) * cos(longitude) * v[0] + cos(latitude) * v[1] - sin(latitude) * sin(longitude) * v[2]
	}

	@Test
	fun blowsAsItsLatitudesDo() {
		fun mean(degrees: Double) = (0 until 40).flatMap { t -> (0 until 24).map { wind(toRadians(degrees), it * PI / 12, t * 9_000.0).first } }.average()
		println("Winds, east: " + listOf(-75.0, -45.0, 0.0, 45.0, 75.0).associateWith { mean(it) })
		assertTrue(mean(0.0) < 0.0 && mean(45.0) > 0.0 && mean(-45.0) > 0.0 && mean(75.0) < mean(45.0))
	}

	/** Round a low the wind goes anticlockwise in the north and clockwise in the south; round a high the other way. */
	@Test
	fun turnsRoundLowsAndHighs() {
		for (half in listOf(1.0, -1.0)) for (turns in listOf(2.0e-4, -1.0e-4)) {
			val at = way(half * 0.8, 1.0)
			val eddy = arrayOf(WindField.Eddy(at[0], at[1], at[2], 0.12, half * turns))
			// (What it adds, east of it and west of it.)
			val east = wind(half * 0.8, 1.1, 0.0, eddy).second - wind(half * 0.8, 1.1, 0.0, emptyArray()).second
			val west = wind(half * 0.8, 0.9, 0.0, eddy).second - wind(half * 0.8, 0.9, 0.0, emptyArray()).second
			assertTrue(east * half * turns > 0.0 && west * half * turns < 0.0, "half $half, turning $turns: $east, $west")
		}
	}

	/** Air's followed back to where the winds had it, without a step from one corner of the grid, or one moment, to the next. */
	@Test
	fun followsItsAirBack() {
		val random = Random(3)
		var most = 0.0; var moved = 0.0
		fun of(p: DoubleArray, t: Double, which: Int): Pair<Long, DoubleArray> { val far = DoubleArray(3); return field.from(p[0], p[1], p[2], t, which, far, DoubleArray(3), DoubleArray(1)) to far }
		fun off(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
		repeat(500) {
			val p = way(asin(random.nextDouble() * 2 - 1), random.nextDouble() * 2 * PI)
			val q = p.copyOf().also { v -> v[it % 3] += 1.0e-9 }
			val t = random.nextInt(400) * 1200.0
			for (which in 0..1) {
				val (round, from) = of(p, t, which)
				most = maxOf(most, off(from, of(q, t, which).second))
				val (before, was) = of(p, t - 1.0e-3, which)
				if (before == round) most = maxOf(most, off(from, was))
				moved = maxOf(moved, off(from, p))
			}
		}
		println("Air followed back: at most $moved round, at most $most from one place or moment to the next")
		assertTrue(most < 1.0e-4 && moved > 0.1)
	}

	private fun toRadians(degrees: Double) = degrees * PI / 180.0
}
