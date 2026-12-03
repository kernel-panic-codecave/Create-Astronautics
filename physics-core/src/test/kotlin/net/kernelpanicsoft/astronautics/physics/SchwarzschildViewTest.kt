package net.kernelpanicsoft.astronautics.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SchwarzschildViewTest {
	/**
	 * The truth, apart from the sweeps' integrals: light's orbit itself, u″ + u = 3u² (M 1) in φ, from the camera at
	 * [r] seen at [psi], stepped (RK4) till it's far off (u back to 0) or in (u past 1/2): its turn, or null.
	 */
	private fun orbit(r: Double, psi: Double): Double? {
		val b = r * sin(psi) / sqrt(1.0 - 2.0 / r)
		var u = 1.0 / r
		val f = 1.0 / (b * b) - u * u + 2.0 * u * u * u
		var du = (if (cos(psi) > 0.0) 1.0 else -1.0) * sqrt(f.coerceAtLeast(0.0))
		var phi = 0.0
		val h = 2e-5
		fun accel(x: Double) = 3.0 * x * x - x
		while (phi < 40.0) {
			val k1u = du; val k1v = accel(u)
			val k2u = du + 0.5 * h * k1v; val k2v = accel(u + 0.5 * h * k1u)
			val k3u = du + 0.5 * h * k2v; val k3v = accel(u + 0.5 * h * k2u)
			val k4u = du + h * k3v; val k4v = accel(u + h * k3u)
			val nu = u + h / 6.0 * (k1u + 2 * k2u + 2 * k3u + k4u)
			val ndu = du + h / 6.0 * (k1v + 2 * k2v + 2 * k3v + k4v)
			if (nu <= 0.0) {
				// (Far off between the steps: where u crosses 0.)
				return phi + h * u / (u - nu) - (PI - psi)
			}
			if (nu > 0.5) return null
			u = nu
			du = ndu
			phi += h
		}
		return null
	}

	/** The orbit stepped from the camera to [phiEnd]: its u there, or null if it's gone by then. */
	private fun orbitAt(r: Double, psi: Double, phiEnd: Double): Double? {
		val b = r * sin(psi) / sqrt(1.0 - 2.0 / r)
		var u = 1.0 / r
		var du = (if (cos(psi) > 0.0) 1.0 else -1.0) * sqrt((1.0 / (b * b) - u * u + 2.0 * u * u * u).coerceAtLeast(0.0))
		val steps = maxOf(1, (phiEnd / 2e-5).toInt())
		val h = phiEnd / steps
		fun accel(x: Double) = 3.0 * x * x - x
		repeat(steps) {
			val k1u = du; val k1v = accel(u)
			val k2u = du + 0.5 * h * k1v; val k2v = accel(u + 0.5 * h * k1u)
			val k3u = du + 0.5 * h * k2v; val k3v = accel(u + 0.5 * h * k2u)
			val k4u = du + h * k3v; val k4v = accel(u + h * k3u)
			u += h / 6.0 * (k1u + 2 * k2u + 2 * k3u + k4u)
			du += h / 6.0 * (k1v + 2 * k2v + 2 * k3v + k4v)
			if (u <= 0.0 || u >= 0.5) return null
		}
		return u
	}

	private val cameras = listOf(4.0, 6.0, 10.0, 30.0, 100.0, 2000.0)

	/** Where light is along its way (the disk's crossings come from this): exact and tabled, against the orbit. */
	@Test
	fun alongMatchesTheOrbit() {
		var worst = 0.0
		var where = ""
		for (r in listOf(6.0, 10.0, 30.0, 100.0)) {
			val edge = kotlin.math.asin(SchwarzschildView.EDGE * sqrt(1.0 - 2.0 / r) / r)
			for (psi in listOf(edge * 0.5, edge * 0.97, edge * 1.03, edge * 1.5, 0.9, 2.0)) for (phi in listOf(0.3, 1.0, 2.0, 3.0, 4.5)) {
				val truth = orbitAt(r, psi, phi) ?: continue
				val exact = SchwarzschildView.along(r, psi, phi) ?: continue
				assertTrue(abs(exact - truth) < 1e-4, "r $r ψ $psi φ $phi: exact u $exact, orbit $truth")
				val tabled = SchwarzschildView.alongTabled(r, psi, phi) ?: continue
				// (In radius, relative: what places the disk.)
				val error = abs(1.0 / tabled - 1.0 / truth) * truth
				if (error > worst) { worst = error; where = "r $r ψ $psi φ $phi: tabled r ${1 / tabled}, orbit ${1 / truth}" }
			}
		}
		println("Schwarzschild path tables: worst relative radius error $worst ($where)")
		assertTrue(worst < 5e-3, "path tables off by $worst at $where")
	}

	/** Lines of sight from near the shadow's edge (seen from [r]) to looking away from the hole. */
	private fun sights(r: Double): List<Double> {
		val edge = kotlin.math.asin(SchwarzschildView.EDGE * sqrt(1.0 - 2.0 / r) / r)
		return listOf(1.02, 1.1, 1.5, 3.0).map { edge * it }.filter { it < PI / 2 } + listOf(0.6, 1.2, 2.0, 2.8)
	}

	@Test
	fun exactMatchesTheOrbit() {
		for (r in cameras) for (psi in sights(r)) {
			val truth = orbit(r, psi) ?: continue
			val exact = SchwarzschildView.turn(r, psi)!!
			assertTrue(abs(exact - truth) < 1e-4 * maxOf(1.0, abs(truth)), "r $r ψ $psi: exact $exact, orbit $truth")
		}
	}

	@Test
	fun insideTheShadowIsCaptured() {
		for (r in cameras) {
			val edge = kotlin.math.asin(SchwarzschildView.EDGE * sqrt(1.0 - 2.0 / r) / r)
			assertNull(SchwarzschildView.turn(r, edge * 0.9), "r $r")
			assertNull(orbit(r, edge * 0.9), "r $r (orbit)")
		}
	}

	@Test
	fun tablesMatchTheExact() {
		var worst = 0.0
		var where = ""
		for (r in cameras) for (psi in sights(r)) {
			val exact = SchwarzschildView.turn(r, psi) ?: continue
			val tabled = SchwarzschildView.tabled(r, psi)!!
			val error = abs(tabled - exact)
			if (error > worst) { worst = error; where = "r $r ψ $psi: tabled $tabled, exact $exact" }
		}
		println("Schwarzschild tables: worst error $worst rad ($where)")
		assertTrue(worst < 1e-3, "tables off by $worst rad at $where")
	}
}
