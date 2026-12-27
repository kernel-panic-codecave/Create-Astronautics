package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.WeatherField
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A planet's weather (WeatherField): as much rain as the game's, passing in minutes, the same all round a globe and never sudden. */
class WeatherFieldTest {
	private val field = WeatherField(42L, 8_000_000.0, WeatherField.Climate.EARTH)

	@Test
	fun noiseIsSpreadAsReckoned() {
		val random = Random(1)
		val spread = sqrt((0 until 200_000).sumOf { WeatherField.noise(it / 1000L, random.nextDouble() * 500 - 250, random.nextDouble() * 500 - 250, random.nextDouble() * 500 - 250).let { n -> n * n } } / 200_000)
		println("Weather's noise spread $spread")
		assertEquals(WeatherField.SPREAD, spread, 0.01)
	}

	/** Rain and thunder over all the planet as often as its climate has them; the tropics wetter than the dry belts. */
	@Test
	fun rainsAsOftenAsItsClimate() {
		val random = Random(2)
		fun share(places: () -> Double): Triple<Double, Double, Double> {
			var rain = 0; var thunder = 0; var cloud = 0.0
			repeat(N) {
				val s = field.at(places(), random.nextDouble() * 2 * PI, MOMENTS[random.nextInt(MOMENTS.size)])
				if (s.rain > 0.2) rain++
				if (s.thunder * s.rain > 0.9) thunder++
				cloud += s.cloud
			}
			return Triple(rain / N.toDouble(), thunder / N.toDouble(), cloud / N)
		}
		val all = share { asin(random.nextDouble() * 2 - 1) }
		val belts = listOf(0, 15, 30, 45, 60, 75, 89).associateWith { share { toRadians(it.toDouble()) }.first }
		println("Weather over all: rain ${all.first}, thunder ${all.second}, cloud ${all.third}; rain by latitude $belts")
		assertEquals(0.16, all.first, 0.04)
		assertEquals(0.016, all.second, 0.008)
		assertEquals(0.55, all.third, 0.08)
		assertTrue(belts.getValue(0) > 2 * belts.getValue(30))
	}

	/** How long rain lasts at a place, and how long between: minutes, not days; and no step in it is sudden. */
	@Test
	fun showersPass() {
		val wet = ArrayList<Int>(); val dry = ArrayList<Int>()
		var most = 0.0
		for (place in 0 until 40) {
			val latitude = asin(place / 20.0 - 0.975); val longitude = place * 2.4
			var raining = false; var since = 0; var before = -1.0
			for (n in 0 until 20_000) {
				val s = field.at(latitude, longitude, n * 10.0)
				if (before >= 0.0) most = maxOf(most, abs(s.rain - before))
				before = s.rain
				if (s.rain > 0.2 != raining) { if (since > 0) (if (raining) wet else dry) += n - since; raining = !raining; since = n }
			}
		}
		wet.sort(); dry.sort()
		fun minutes(of: List<Int>) = listOf(0.1, 0.5, 0.9).map { of[(it * (of.size - 1)).toInt()] / 6.0 }
		println("Weather at a place: rain lasts ${minutes(wet)} minutes (tenth, middle, nine tenths), dry ${minutes(dry)}; at most $most in ten seconds")
		assertTrue(minutes(wet)[1] in 3.0..30.0)
		assertTrue(most < 0.5)
	}

	/** Nothing changes across the date line, over a pole, where winds meet or as one pattern goes over to the next; nor from one asking to another's. */
	@Test
	fun hasNoSeams() {
		val twin = WeatherField(42L, 8_000_000.0, WeatherField.Climate.EARTH)
		val random = Random(3)
		var most = 0.0
		fun near(a: WeatherField.State, b: WeatherField.State) { most = maxOf(most, abs(a.rain - b.rain), abs(a.cloud - b.cloud), abs(a.thunder - b.thunder)) }
		repeat(5_000) {
			val lat = asin(random.nextDouble() * 2 - 1); val lon = random.nextDouble() * 2 * PI; val t = MOMENTS[random.nextInt(MOMENTS.size)] + random.nextDouble() * 1.0e3
			assertEquals(field.at(lat, lon, t), twin.at(lat, lon, t))
			near(field.at(lat, 1.0e-9, t), field.at(lat, 2 * PI - 1.0e-9, t))
			near(field.at(PI / 2 - 1.0e-9, lon, t), field.at(PI / 2 - 1.0e-9, lon + PI, t))
			for (edge in listOf(25.0, 30.0, 35.0, 45.0, 55.0, 60.0, 65.0)) near(field.at(toRadians(edge) - 1.0e-9, lon, t), field.at(toRadians(edge) + 1.0e-9, lon, t))
			for (lasts in listOf(1200.0, 5000.0, 7500.0, 10_000.0, 24_000.0, 30_000.0)) floor(t / lasts).let { near(field.at(lat, lon, it * lasts - 1.0e-4), field.at(lat, lon, it * lasts + 1.0e-4)) }
		}
		println("Weather's seams: at most $most")
		assertTrue(most < 1.0e-3)
	}

	/** A climate without rain has none, and one all cloud no gap; asked often enough that it has to be cheap. */
	@Test
	fun otherClimates() {
		val random = Random(4)
		val mars = WeatherField(7L, 4.0e6, WeatherField.Climate(0.0, 0.0, 0.08)); val venus = WeatherField(8L, 7.0e6, WeatherField.Climate(0.0, 0.0, 1.0)); val none = WeatherField(9L, 1.0e6, WeatherField.Climate.NONE)
		repeat(20_000) {
			val lat = asin(random.nextDouble() * 2 - 1); val lon = random.nextDouble() * 2 * PI; val t = MOMENTS[random.nextInt(MOMENTS.size)]
			assertEquals(0.0, mars.at(lat, lon, t).rain)
			assertEquals(WeatherField.State(1.0, 0.0, 0.0), venus.at(lat, lon, t))
			assertEquals(WeatherField.State.CLEAR, none.at(lat, lon, t))
		}
		var sum = 0.0
		repeat(300_000) { sum += field.at(0.5, it * 1.0e-4, 1.0e5).rain }
		val start = System.nanoTime()
		repeat(300_000) { sum += field.at(0.5, it * 1.0e-4, 1.0e5).rain }
		println("Weather asked: ${(System.nanoTime() - start) / 300_000} ns ($sum)")
	}

	private companion object {
		/** Moments it's asked for at: a few, as its air's followed for all of a planet at one. */
		val MOMENTS = List(24) { it * 211_300.0 + 5_000.0 }

		const val N = 60_000
	}
}
