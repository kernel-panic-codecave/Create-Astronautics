package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.geodesic.CoordinateAcceleration
import net.kernelpanicsoft.astronautics.physics.spacetime.field.ComposedSpacetime
import net.kernelpanicsoft.astronautics.physics.spacetime.field.FieldSample
import net.kernelpanicsoft.astronautics.physics.spacetime.field.MorrisThorneMouth
import java.util.Random
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/** A Morris–Thorne wormhole mouth ([MorrisThorneMouth]): its metric's derivatives, and its pull. */
class WormholeTest {
	private val mouth = MorrisThorneMouth(1.0, -2.0, 0.5, throat = 1.5, redshift = 0.3)

	/** The derivatives it gives match central differences of its values, at points outside the throat. */
	@Test
	fun derivatives() {
		val random = Random(7)
		var worst = 0.0
		repeat(200) {
			val n = DoubleArray(3) { random.nextGaussian() }.let { v -> val l = sqrt(v.sumOf { it * it }); v.map { it / l } }
			val r = 1.6 + 6.0 * random.nextDouble()
			val x = doubleArrayOf(1.0 + n[0] * r, -2.0 + n[1] * r, 0.5 + n[2] * r)
			val at = FieldSample().also { it.clear(); mouth.contribute(0.0, x[0], x[1], x[2], it) }
			val h = 1e-5
			for (k in 0..2) {
				val plus = FieldSample().also { it.clear(); mouth.contribute(0.0, x[0] + if (k == 0) h else 0.0, x[1] + if (k == 1) h else 0.0, x[2] + if (k == 2) h else 0.0, it) }
				val minus = FieldSample().also { it.clear(); mouth.contribute(0.0, x[0] - if (k == 0) h else 0.0, x[1] - if (k == 1) h else 0.0, x[2] - if (k == 2) h else 0.0, it) }
				for (c in 0 until 16) {
					val numeric = (plus.value[c] - minus.value[c]) / (2 * h)
					worst = maxOf(worst, abs(numeric - at.d[k + 1][c]))
				}
			}
		}
		println("== wormhole mouth: worst derivative error %.2e".format(worst))
		assertTrue(worst < 1e-6, "derivatives off by $worst")
	}

	/** Something at rest beside a mouth with redshift falls toward it; with none, it isn't pulled (the shape alone). */
	@Test
	fun pull() {
		val at = doubleArrayOf(0.0, 1.0 + 4.0, -2.0, 0.5)
		val a = DoubleArray(3)
		CoordinateAcceleration(ComposedSpacetime(listOf(mouth))).compute(at, DoubleArray(3), a)
		println("== wormhole mouth: acceleration at rest 4 blocks out %.4e, %.4e, %.4e".format(a[0], a[1], a[2]))
		assertTrue(a[0] < 0.0 && abs(a[1]) < 1e-12 && abs(a[2]) < 1e-12, "not pulled straight toward the mouth: ${a.toList()}")
		val flat = MorrisThorneMouth(1.0, -2.0, 0.5, throat = 1.5, redshift = 0.0)
		CoordinateAcceleration(ComposedSpacetime(listOf(flat))).compute(at, DoubleArray(3), a)
		assertTrue(a.all { abs(it) < 1e-12 }, "pulled without a redshift: ${a.toList()}")
	}
}
