package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.compile.FieldCompiler
import net.kernelpanicsoft.astronautics.physics.compile.FieldSet
import net.kernelpanicsoft.astronautics.physics.field.KerrHole
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.kernelpanicsoft.astronautics.physics.field.WarpBubble
import net.kernelpanicsoft.astronautics.physics.geodesic.CoordinateAcceleration
import net.kernelpanicsoft.astronautics.physics.geodesic.Geodesic
import net.kernelpanicsoft.astronautics.physics.integrate.FieldPhysics
import net.kernelpanicsoft.astronautics.physics.spacetime.Kerr
import net.kernelpanicsoft.astronautics.physics.spacetime.field.ComposedSpacetime
import net.kernelpanicsoft.astronautics.physics.spacetime.field.WarpEllipsoid
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

/** Matter in the compiled field (FieldPhysics) against the hand-written Kerr metric's geodesics, which it replaces. */
class FieldPhysicsTest {
	private fun physics(m: Double, a: Double) = FieldPhysics(FieldSet(listOf(SourceInstance(KerrHole, doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(m, 0.0, 0.0, a)))) { FieldCompiler.compile(it) })

	private val points = listOf(doubleArrayOf(10.0, 0.0, 0.0), doubleArrayOf(6.0, 3.0, 2.0), doubleArrayOf(-4.0, 7.0, -5.0), doubleArrayOf(3.0, -2.5, 1.5))
	private val velocities = listOf(doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(0.1, -0.2, 0.05), doubleArrayOf(-0.3, 0.1, 0.2), doubleArrayOf(0.0, 0.35, 0.0))

	private fun close(expected: Double, actual: Double, scale: Double) = abs(expected - actual) <= 1e-7 * (scale + abs(expected))

	@Test
	fun restsInSchwarzschildsPull() {
		val out = DoubleArray(3)
		assertTrue(physics(1.0, 0.0).acceleration(doubleArrayOf(10.0, 0.0, 0.0), DoubleArray(3), out))
		val expected = -(1.0 / 100.0) * (1.0 - 2.0 / 10.0)
		assertTrue(close(expected, out[0], 1e-3) && abs(out[1]) < 1e-12 && abs(out[2]) < 1e-12, "a = ${out.toList()}, want ($expected, 0, 0)")
	}

	@Test
	fun accelerationMatchesTheKerrMetric() {
		for (spin in listOf(0.0, 0.6, 0.95)) {
			val field = physics(1.0, spin)
			val old = CoordinateAcceleration(Kerr(1.0, spin))
			for (x in points) for (v in velocities) {
				val got = DoubleArray(3)
				val want = DoubleArray(3)
				val moved = field.acceleration(x, v, got)
				old.compute(doubleArrayOf(0.0, x[0], x[1], x[2]), v, want)
				val scale = sqrt(want.sumOf { it * it })
				assertTrue(moved && (0..2).all { close(want[it], got[it], scale) },
					"spin $spin at ${x.toList()} moving ${v.toList()}: field ${got.toList()}, metric ${want.toList()}")
			}
		}
	}

	@Test
	fun clocksMatchTheKerrMetric() {
		for (spin in listOf(0.0, 0.6)) {
			val field = physics(1.0, spin)
			val kerr = Kerr(1.0, spin)
			for (x in points) for (v in velocities) {
				val got = field.properTimeRate(x, v)
				val want = Geodesic.properTimeRate(kerr, doubleArrayOf(0.0, x[0], x[1], x[2]), v)
				assertTrue(close(want, got, 1e-3), "spin $spin at ${x.toList()} moving ${v.toList()}: field $got, metric $want")
			}
		}
	}

	@Test
	fun momentumGivesBackItsVelocity() {
		val field = physics(1.0, 0.7)
		val set = field.field
		for (x in points) for (v in velocities) {
			val p = DoubleArray(3)
			assertTrue(field.momentum(x, v, p))
			// v = (∂H/∂p) / (dt/dλ), dt/dλ = b·p − c from H at p = 0.
			val out = DoubleArray(7)
			set.evaluate(x, DoubleArray(3), out)
			val c = 2.0 * out[0]
			val b = doubleArrayOf(-out[4], -out[5], -out[6])
			set.evaluate(x, p, out)
			val t = b[0] * p[0] + b[1] * p[1] + b[2] * p[2] - c
			assertTrue((0..2).all { close(v[it], out[4 + it] / t, 1.0) }, "at ${x.toList()}: v ${v.toList()} came back ${(0..2).map { out[4 + it] / t }}")
		}
	}

	@Test
	fun movingBubbleMatchesTheAlcubierreMetric() {
		// A round bubble of radius 5 moving along x (the compiled type takes each axis over its length squared, as
		// FieldSourceInstances gives it), against the hand-written moving WarpEllipsoid, at points in and by its wall.
		for (speed in listOf(0.5, 2.0)) {
			val n = doubleArrayOf(1.0, 0.0, 0.0)
			val bubble = SourceInstance(WarpBubble, doubleArrayOf(0.0, 0.0, 0.0),
				doubleArrayOf(0.2, 0.0, 0.0, 0.0, 0.2, 0.0, 0.0, 0.0, 0.2) + n + doubleArrayOf(speed, 8.0), velocity = DoubleArray(3) { n[it] * speed })
			val field = FieldPhysics(FieldSet(listOf(bubble)) { FieldCompiler.compile(it) })
			val old = CoordinateAcceleration(ComposedSpacetime(listOf(
				WarpEllipsoid(0.0, 0.0, 0.0, doubleArrayOf(5.0, 0.0, 0.0, 0.0, 5.0, 0.0, 0.0, 0.0, 5.0), n, speed))))
			for (x in listOf(doubleArrayOf(4.9, 0.3, 0.2), doubleArrayOf(-5.1, 0.0, 0.4), doubleArrayOf(0.5, 4.95, -0.3), doubleArrayOf(2.0, 1.0, 0.5))) {
				for (v in listOf(doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(0.3, 0.1, 0.0))) {
					val got = DoubleArray(3)
					val want = DoubleArray(3)
					field.acceleration(x, v, got)
					old.compute(doubleArrayOf(0.0, x[0], x[1], x[2]), v, want)
					val scale = sqrt(want.sumOf { it * it })
					// (The compiled bubble's wall isn't bit for bit the hand-written one's: its statics agree to ~1e-5.)
					assertTrue((0..2).all { abs(want[it] - got[it]) <= 2e-3 * (scale + 1e-6) },
						"speed $speed at ${x.toList()} moving ${v.toList()}: field ${got.toList()}, metric ${want.toList()}")
				}
			}
		}
	}
}
