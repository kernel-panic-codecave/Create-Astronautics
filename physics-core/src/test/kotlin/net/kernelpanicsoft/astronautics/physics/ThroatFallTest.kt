package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.wormhole.Throat
import net.kernelpanicsoft.astronautics.physics.wormhole.ThroatFall
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

class ThroatFallTest {
	private val throat = Throat(20.0, 160.0, 50.0)

	private fun length(a: DoubleArray) = sqrt(a.sumOf { it * it })

	/** Straight in goes straight through, in its length over its speed. */
	@Test
	fun straightThrough() {
		val h = throat.halfLength
		val fall = ThroatFall(throat, -h, doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 60.0, 0.0), 5.0)
		val out = fall.at(5.0 + 2.0 * h / 60.0)
		assertTrue(abs(out.l - h) < 1e-6 && abs(out.n[1] - 1.0) < 1e-12 && abs(out.v[1] - 60.0) < 1e-9, "${out.l} of $h")
	}

	/** Off to the side: its sweep and which end it leaves by as light's are (Throat.pass: the same geodesics), its speed kept. */
	@Test
	fun sweepsAsLightDoes() {
		val h = throat.halfLength
		val speed = 60.0
		for (b in listOf(5.0, 15.0, 19.0, 25.0, 40.0)) {
			val sin = b / throat.mouth
			val fall = ThroatFall(throat, -h, doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(speed * sqrt(1.0 - sin * sin), speed * sin, 0.0), 0.0)
			var t = 0.05
			while (abs(fall.at(t).l) < h) t += 0.01
			var early = t - 0.01
			repeat(60) { val mid = 0.5 * (early + t); if (abs(fall.at(mid).l) < h) early = mid else t = mid }
			val out = fall.at(t)
			val light = throat.pass(b)
			assertTrue((out.l > 0.0) == (light.side > 0), "h $b leaves by the wrong end")
			assertTrue(abs(out.angle - light.sweep) < 1e-3 * (1.0 + light.sweep), "h $b sweeps ${out.angle}, light ${light.sweep}")
			assertTrue(abs(length(out.v) - speed) < 1e-3 * speed, "h $b going ${length(out.v)}")
		}
	}

	/** Asked for out of order it's the same. */
	@Test
	fun anyOrder() {
		fun make() = ThroatFall(throat, -30.0, doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(12.0, 3.0, 20.0), 0.0)
		val once = make().at(3.0)
		val fall = make()
		fall.at(4.0)
		fall.at(1.0)
		val again = fall.at(3.0)
		assertTrue(abs(once.l - again.l) < 1e-4 && acos((0..2).sumOf { once.n[it] * again.n[it] }.coerceIn(-1.0, 1.0)) < 1e-4)
	}
}
