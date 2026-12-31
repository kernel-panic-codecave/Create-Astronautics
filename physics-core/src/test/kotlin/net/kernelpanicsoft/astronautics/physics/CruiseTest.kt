package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Cruise
import net.kernelpanicsoft.astronautics.physics.galaxy.Dash
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/** Going somewhere at warp (Cruise): past what's in the way, and there. */
class CruiseTest {
	private val tick = 0.05

	private fun length(a: DoubleArray) = sqrt(a.sumOf { it * it })

	/** Flown from [from] to [to] at [speed] at the most past worlds (each its middle, and how near and how wide it's passed): how long it takes, and how near it comes to each. */
	private fun fly(from: DoubleArray, to: DoubleArray, speed: Double, worlds: List<Triple<DoubleArray, Double, Double>>): Pair<Double, List<Double>> {
		val cruise = Cruise()
		val r = from.copyOf()
		val nearest = DoubleArray(worlds.size) { Double.POSITIVE_INFINITY }
		var t = 0.0
		while (t < 10_000) {
			val off = DoubleArray(3) { to[it] - r[it] }
			if (length(off) < 1e4) return t to nearest.toList()
			val order = cruise.next(off, worlds.map { (at, keep, wide) -> Dash.Round(DoubleArray(3) { at[it] - r[it] }, keep, wide, false) })
			val step = min(Cruise.speed(order.far), speed) * tick
			for ((n, world) in worlds.withIndex()) {
				val at = DoubleArray(3) { world.first[it] - r[it] }
				val on = (0..2).sumOf { at[it] * order.way[it] }.coerceIn(0.0, step)
				nearest[n] = min(nearest[n], length(DoubleArray(3) { at[it] - order.way[it] * on }))
			}
			for (k in 0..2) r[k] += order.way[k] * step
			t += tick
		}
		error("it's never there: ${r.toList()}")
	}

	@Test
	fun `past what is in the way`() {
		val earth = 1.2e6
		val sun = 1.4e8
		// (From low orbit, where it's going the other side of the Earth and then of the Sun.)
		val worlds = listOf(Triple(doubleArrayOf(0.0, 0.0, 0.0), 1.035 * earth, 2.0 * earth), Triple(doubleArrayOf(3e10, 1e7, 0.0), 3.0 * sun, 5.0 * sun))
		for (warp in listOf(3e8, 4.5e11)) {
			val (t, nearest) = fly(doubleArrayOf(-1.04 * earth, 0.0, 1e3), doubleArrayOf(7e10, 0.0, 3e9), warp, worlds)
			println("Cruise: at $warp blocks a second there after $t s, ${nearest[0] / earth} of the Earth's radii from its middle and ${nearest[1] / sun} of the Sun's")
			assertTrue(nearest[0] > 1.0399 * earth && nearest[1] > 2.9 * sun, "it came $nearest near")
			assertTrue(t < 7.2e10 / warp + 120.0, "it took $t s")
		}
	}

	@Test
	fun `how long it is is about right`() {
		val au = 3e10
		val far = 4.2 * 63_241.0 * au
		val opens = 1000 * au
		for (warp in listOf(3.0, 5.0, 9.0)) {
			val speed = WarpScale.speed(warp) * 3e8
			// (Straight there, slowed as it's to be.)
			var x = 0.0
			var t = 0.0
			while (far - x > 1e4) {
				val medium = WarpPower.medium(min(x, far - x) / au, 250.0)
				x += min(speed * medium, Cruise.speed(far - x)) * tick
				t += tick
			}
			val told = Cruise.takes(far, speed, 250.0, opens)
			println("Cruise: 4.2 light years at warp $warp take $t s, told $told s")
			assertTrue(abs(told / t - 1.0) < 0.15, "told $told s, it's $t s")
		}
	}
}
