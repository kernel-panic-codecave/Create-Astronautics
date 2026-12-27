package net.kernelpanicsoft.astronautics.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertTrue

class SchwarzschildDeflectionTest {
	@Test
	fun `far out it's Einstein's, 4M over b, and the next term`() {
		for (b in listOf(200.0, 1000.0)) {
			val expected = 4.0 / b + 15.0 * PI / 4.0 / (b * b)
			val got = SchwarzschildDeflection.alpha(b)
			assertTrue(abs(got - expected) < 0.01 * expected, "b $b: $got, expected about $expected")
		}
	}

	@Test
	fun `by the shadow's edge it runs up as a logarithm`() {
		val edge = SchwarzschildDeflection.EDGE
		for (x in listOf(1e-3, 1e-4)) {
			val expected = -ln(x) - 0.40023
			val got = SchwarzschildDeflection.alpha(edge * (1.0 + x))
			assertTrue(abs(got - expected) < 0.02, "b/b_c − 1 = $x: $got, expected about $expected")
		}
	}

	@Test
	fun `it falls steadily from the edge outward`() {
		var last = Double.MAX_VALUE
		for (i in 1..200) {
			val b = SchwarzschildDeflection.EDGE * (1.0 + 0.05 * i)
			val a = SchwarzschildDeflection.alpha(b)
			assertTrue(a < last, "not falling at b $b")
			last = a
		}
	}
}
