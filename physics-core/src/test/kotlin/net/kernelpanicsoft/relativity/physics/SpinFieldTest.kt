package net.kernelpanicsoft.relativity.physics

import net.kernelpanicsoft.relativity.physics.geodesic.HamiltonianRay
import net.kernelpanicsoft.relativity.physics.geodesic.NullRay
import net.kernelpanicsoft.relativity.physics.lens.field.HoleModule
import net.kernelpanicsoft.relativity.physics.lens.field.OrbitField
import net.kernelpanicsoft.relativity.physics.lens.field.V3
import net.kernelpanicsoft.relativity.physics.spacetime.field.ComposedSpacetime
import net.kernelpanicsoft.relativity.physics.spacetime.field.KerrSource
import kotlin.math.atan2
import kotlin.test.Test

/**
 * Frame dragging in the lens's orbit field ([OrbitField], a hole's spin) against Kerr ([KerrSource], followed by
 * physics-core's tracer): equatorial light passing a spinning hole on its prograde and retrograde sides, how much spin
 * changes its deflection in each. Fits [OrbitField.DRAG_COUPLING] (sign and factor), then the model's error in pixels
 * of a 2256-px-wide screen at 70 degrees. Prints; asserts nothing.
 */
class SpinFieldTest {
	private val pixel = Math.toRadians(70.0) / 2256.0
	private val far = 400.0

	/** Kerr's deflection (radians, in the equatorial plane) of light starting at (-far, y, 0) heading +x; NaN if captured. */
	private fun kerr(m: Double, a: Double, y: Double): Double {
		val ray = HamiltonianRay(ComposedSpacetime(listOf(KerrSource(0.0, 0.0, 0.0, m, a))), rtol = 1e-10, atol = 1e-12)
		val path = ray.trace(doubleArrayOf(-far, y, 0.0), doubleArrayOf(1.0, 0.0, 0.0), 2.5 * far, maxSegment = 1.0)
		if (path.end == NullRay.End.CAPTURED) return Double.NaN
		val p = path.points
		val a1 = p[p.size - 2]
		val a2 = p[p.size - 1]
		return atan2(a2[1] - a1[1], a2[0] - a1[0])
	}

	/** The orbit field's deflection of the same light, the hole's spin a along +z, frame dragging at [coupling]. */
	private fun model(rs: Double, a: Double, y: Double, coupling: Double): Double {
		OrbitField.DRAG_COUPLING = coupling
		val field = OrbitField(listOf(HoleModule(V3.ZERO, rs, V3(0.0, 0.0, a))), emptyList())
		val traced = field.trace(V3(-far, y, 0.0), V3(1.0, 0.0, 0.0), reach = far)
		val e = traced.escape ?: return Double.NaN
		return atan2(e.y, e.x)
	}

	@Test
	fun dragging() {
		val m = 1.0
		val rs = 2.0 * m
		val a = 0.9 * m
		val impacts = listOf(3.0, 4.0, 6.0, 10.0, 20.0, 40.0)
		data class Row(val b: Double, val kerrSpin: Double, val modelSpin: Double, val kerrTotal: Double, val modelBase: Double)
		val rows = ArrayList<Row>()
		for (bRs in impacts) for (side in listOf(1.0, -1.0)) {
			val y = side * bRs * rs
			val k = kerr(m, a, y)
			val k0 = kerr(m, 0.0, y)
			val m1 = model(rs, a, y, 1.0)
			val m0 = model(rs, a, y, 0.0)
			rows += Row(side * bRs, k - k0, m1 - m0, k, m0)
		}
		OrbitField.DRAG_COUPLING = 1.0
		println("== spin's own effect on the deflection (radians); b in r_s, + one side of the hole, - the other")
		for (r in rows) println("  b %+5.1f: Kerr %+.6f, orbit field at coupling 1 %+.6f, ratio %.3f".format(r.b, r.kerrSpin, r.modelSpin, r.kerrSpin / r.modelSpin))
		// The coupling that fits the weak-field rays best (b >= 6 r_s), by least squares.
		val weak = rows.filter { kotlin.math.abs(it.b) >= 6.0 && it.kerrSpin.isFinite() && it.modelSpin.isFinite() }
		val coupling = weak.sumOf { it.kerrSpin * it.modelSpin } / weak.sumOf { it.modelSpin * it.modelSpin }
		println("== fitted coupling %.4f".format(coupling))
		println("== the model's error with it (px), against the model without spin")
		for (r in rows) {
			val withSpin = r.modelBase + coupling * r.modelSpin
			println("  b %+5.1f: with frame dragging %.1f px, without %.1f px".format(r.b, (withSpin - r.kerrTotal) / pixel, (r.modelBase - r.kerrTotal) / pixel))
		}
	}

	/** The model's deflection with the coupling profile [c] (c0, c1, c2). */
	private fun profiled(rs: Double, a: Double, y: Double, c: DoubleArray): Double {
		OrbitField.DRAG_COUPLING = c[0]
		OrbitField.DRAG_NEAR1 = c[1]
		OrbitField.DRAG_NEAR2 = c[2]
		val field = OrbitField(listOf(HoleModule(V3.ZERO, rs, V3(0.0, 0.0, a))), emptyList())
		val traced = field.trace(V3(-far, y, 0.0), V3(1.0, 0.0, 0.0), reach = far)
		val e = traced.escape ?: return Double.NaN
		return atan2(e.y, e.x)
	}

	/** The smallest |impact| (r_s) on side [side] whose light escapes, by bisection on [deflection] (NaN: captured). */
	private fun edge(side: Double, deflection: (Double) -> Double): Double {
		var lo = 0.3
		var hi = 6.0
		repeat(26) {
			val mid = 0.5 * (lo + hi)
			if (deflection(side * mid).isNaN()) lo = mid else hi = mid
		}
		return hi
	}

	/**
	 * Fits a distance-dependent coupling c0 + c1 (r_s / r) + c2 (r_s / r)² (Gauss–Newton on the deflections of equatorial
	 * light from 2.4 r_s out, both sides, spins 0.5 and 0.9), then prints its error in pixels and the shadow's edges on
	 * each side against Kerr's. Asserts nothing.
	 */
	@Test
	fun profile() {
		val m = 1.0
		val rs = 2.0 * m
		val impacts = listOf(2.4, 2.6, 2.8, 3.0, 3.3, 3.6, 4.0, 4.5, 5.0, 6.0, 8.0, 10.0, 14.0, 20.0, 40.0)
		class Ray(val a: Double, val y: Double, val kerr: Double)
		val rays = ArrayList<Ray>()
		for (spin in listOf(0.5, 0.9)) for (bRs in impacts) for (side in listOf(1.0, -1.0)) {
			val y = side * bRs * rs
			val k = kerr(m, spin * m, y)
			if (k.isFinite()) rays += Ray(spin * m, y, k)
		}
		fun residuals(c: DoubleArray): DoubleArray = rays.parallelStream().mapToDouble { r ->
			val d = profiled(rs, r.a, r.y, c)
			// (Captured by the model where Kerr's escapes: a large miss, bounded.)
			if (d.isNaN()) 0.5 else Math.IEEEremainder(d - r.kerr, 2.0 * Math.PI).coerceIn(-0.5, 0.5)
		}.toArray()
		fun cost(c: DoubleArray) = residuals(c).sumOf { it * it }
		var c = doubleArrayOf(-1.22, 0.0, 0.0)
		var best = cost(c)
		println("== start cost %.6f".format(best))
		var lambda = 1e-3
		for (iteration in 0 until 30) {
			val r0 = residuals(c)
			val jac = Array(3) { p ->
				val h = 1e-3
				val cp = c.copyOf().also { it[p] += h }
				val rp = residuals(cp)
				DoubleArray(r0.size) { (rp[it] - r0[it]) / h }
			}
			val jtj = Array(3) { i -> DoubleArray(3) { j -> jac[i].indices.sumOf { jac[i][it] * jac[j][it] } } }
			val jtr = DoubleArray(3) { i -> -jac[i].indices.sumOf { jac[i][it] * r0[it] } }
			var improved = false
			repeat(8) {
				if (improved) return@repeat
				val a = Array(3) { i -> DoubleArray(3) { j -> jtj[i][j] * (if (i == j) 1.0 + lambda else 1.0) } }
				val step = solve3(a, jtr)
				val trial = DoubleArray(3) { c[it] + step[it] }
				val t = cost(trial)
				if (t < best) {
					c = trial
					best = t
					lambda *= 0.3
					improved = true
				} else lambda *= 10.0
			}
			if (!improved) break
		}
		println("== fitted profile c0 %.4f, c1 %.4f, c2 %.4f; cost %.6f".format(c[0], c[1], c[2], best))
		for (spin in listOf(0.5, 0.9)) {
			for (bRs in impacts) {
				val line = listOf(1.0, -1.0).joinToString("; ") { side ->
					val y = side * bRs * rs
					val k = kerr(m, spin * m, y)
					val fitted = profiled(rs, spin * m, y, c)
					val constant = profiled(rs, spin * m, y, doubleArrayOf(-1.22, 0.0, 0.0))
					val none = profiled(rs, spin * m, y, doubleArrayOf(0.0, 0.0, 0.0))
					fun px(d: Double) = if (d.isNaN() || k.isNaN()) (if (d.isNaN() == k.isNaN()) "both captured" else "capture differs") else "%.1f".format(Math.abs(Math.IEEEremainder(d - k, 2.0 * Math.PI)) / pixel)
					"%+.0f side: profile %s, constant %s, none %s px".format(side, px(fitted), px(constant), px(none))
				}
				println("  spin %.1f, b %5.1f r_s: %s".format(spin, bRs, line))
			}
			for (side in listOf(1.0, -1.0)) {
				val kerrEdge = edge(side) { y -> kerr(m, spin * m, y * rs) }
				val modelEdge = edge(side) { y -> profiled(rs, spin * m, y * rs, c) }
				println("  spin %.1f, shadow edge on the %+.0f side: Kerr %.3f r_s, model %.3f r_s".format(spin, side, kerrEdge, modelEdge))
			}
		}
		OrbitField.DRAG_COUPLING = -1.22
		OrbitField.DRAG_NEAR1 = 0.0
		OrbitField.DRAG_NEAR2 = 0.0
	}

	/** The model's deflection with the displaced pull (DISPLACE, FADE_RADIUS, FADE_POWER = [c]) and the constant drag. */
	private fun displacedModel(rs: Double, a: Double, y: Double, c: DoubleArray): Double {
		OrbitField.DRAG_COUPLING = -1.22
		OrbitField.DRAG_NEAR1 = 0.0
		OrbitField.DRAG_NEAR2 = 0.0
		OrbitField.DISPLACE = c[0]
		OrbitField.FADE_RADIUS = c[1]
		OrbitField.FADE_POWER = c[2]
		val field = OrbitField(listOf(HoleModule(V3.ZERO, rs, V3(0.0, 0.0, a))), emptyList())
		field.viewer = V3(-far, 0.0, 0.0)
		val traced = field.trace(V3(-far, y, 0.0), V3(1.0, 0.0, 0.0), reach = far)
		val e = traced.escape ?: return Double.NaN
		return atan2(e.y, e.x)
	}

	/**
	 * Fits the displaced-pull model (a Kerr shadow as a Schwarzschild one moved sideways near the hole, frame dragging
	 * far off): displacement scale, fade radius, fade power, against Kerr as [profile] does; prints errors and the
	 * shadow's edges. Asserts nothing.
	 */
	@Test
	fun displaced() {
		val m = 1.0
		val rs = 2.0 * m
		val impacts = listOf(1.6, 1.8, 2.0, 2.2, 2.4, 2.6, 2.8, 3.0, 3.3, 3.6, 4.0, 4.5, 5.0, 6.0, 8.0, 10.0, 14.0, 20.0, 40.0)
		class Ray(val a: Double, val y: Double, val kerr: Double)
		val rays = ArrayList<Ray>()
		for (spin in listOf(0.5, 0.9)) for (bRs in impacts) for (side in listOf(1.0, -1.0)) {
			val y = side * bRs * rs
			rays += Ray(spin * m, y, kerr(m, spin * m, y))
		}
		// (Capture mismatches count as a fixed miss; both captured, none.)
		fun residuals(c: DoubleArray): DoubleArray = rays.parallelStream().mapToDouble { r ->
			val d = displacedModel(rs, r.a, r.y, c)
			if (d.isNaN() && r.kerr.isNaN()) 0.0 else if (d.isNaN() || r.kerr.isNaN()) 0.3 else Math.IEEEremainder(d - r.kerr, 2.0 * Math.PI).coerceIn(-0.5, 0.5)
		}.toArray()
		fun cost(c: DoubleArray) = residuals(c).sumOf { it * it }
		var c = doubleArrayOf(2.0, 3.0, 4.0)
		var best = cost(c)
		println("== displaced: start cost %.6f".format(best))
		// (Coarse grid first: the cost's steps from captures aren't smooth.)
		for (d in listOf(1.0, 1.5, 2.0, 2.5)) for (fr in listOf(2.0, 3.0, 4.0, 6.0)) for (fp in listOf(2.0, 3.0, 4.0, 6.0)) {
			val t = cost(doubleArrayOf(d, fr, fp))
			if (t < best) { best = t; c = doubleArrayOf(d, fr, fp) }
		}
		println("== displaced: grid best %.2f, %.2f, %.2f cost %.6f".format(c[0], c[1], c[2], best))
		var lambda = 1e-2
		for (iteration in 0 until 20) {
			val r0 = residuals(c)
			val jac = Array(3) { p ->
				val h = 1e-3 * maxOf(1.0, c[p])
				val cp = c.copyOf().also { it[p] += h }
				val rp = residuals(cp)
				DoubleArray(r0.size) { (rp[it] - r0[it]) / h }
			}
			val jtj = Array(3) { i -> DoubleArray(3) { j -> jac[i].indices.sumOf { jac[i][it] * jac[j][it] } } }
			val jtr = DoubleArray(3) { i -> -jac[i].indices.sumOf { jac[i][it] * r0[it] } }
			var improved = false
			repeat(8) {
				if (improved) return@repeat
				val a = Array(3) { i -> DoubleArray(3) { j -> jtj[i][j] * (if (i == j) 1.0 + lambda else 1.0) } }
				val step = solve3(a, jtr)
				val trial = DoubleArray(3) { c[it] + step[it] }
				if (trial[1] <= 0.3 || trial[2] <= 0.5) { lambda *= 10.0; return@repeat }
				val t = cost(trial)
				if (t < best) { c = trial; best = t; lambda *= 0.3; improved = true } else lambda *= 10.0
			}
			if (!improved) break
		}
		println("== displaced: fitted scale %.4f, fade radius %.4f r_s, fade power %.4f; cost %.6f".format(c[0], c[1], c[2], best))
		for (spin in listOf(0.5, 0.9)) {
			for (bRs in impacts) {
				val line = listOf(1.0, -1.0).joinToString("; ") { side ->
					val y = side * bRs * rs
					val k = kerr(m, spin * m, y)
					val d = displacedModel(rs, spin * m, y, c)
					val px = if (d.isNaN() || k.isNaN()) (if (d.isNaN() == k.isNaN()) "both captured" else "capture differs") else "%.1f".format(Math.abs(Math.IEEEremainder(d - k, 2.0 * Math.PI)) / pixel)
					"%+.0f side %s px".format(side, px)
				}
				println("  spin %.1f, b %5.1f r_s: %s".format(spin, bRs, line))
			}
			for (side in listOf(1.0, -1.0)) {
				val kerrEdge = edge(side) { y -> kerr(m, spin * m, y * rs) }
				val modelEdge = edge(side) { y -> displacedModel(rs, spin * m, y * rs, c) }
				println("  spin %.1f, shadow edge on the %+.0f side: Kerr %.3f r_s, model %.3f r_s".format(spin, side, kerrEdge, modelEdge))
			}
		}
		OrbitField.DISPLACE = 0.0
		OrbitField.DRAG_COUPLING = -1.22
	}

	/**
	 * The exact Kerr acceleration ([OrbitField.kerrAcceleration]): at spin 0 the same as the Schwarzschild term at random
	 * points; with spin, equatorial and inclined light's deflection against the Kerr tracer, in pixels, and the shadow's
	 * edges. Prints, and asserts the spin-0 agreement.
	 */
	@Test
	fun exact() {
		val m = 1.0
		val rs = 2.0 * m
		val field = OrbitField(emptyList(), emptyList())
		val random = java.util.Random(5)
		var worst = 0.0
		repeat(200) {
			val d = V3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalized() * (2.2 + 20.0 * random.nextDouble())
			val v = V3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian())
			val kerr = field.kerrAcceleration(d, v, m, 0.0)
			val r = d.length
			val hv = d cross v
			val schwarzschild = d * (-1.5 * rs * (hv dot hv) / (r * r * r * r * r))
			worst = maxOf(worst, (kerr - schwarzschild).length / maxOf(schwarzschild.length, 1e-12))
		}
		println("== exact Kerr at spin 0 against the Schwarzschild term: worst relative difference %.2e".format(worst))
		kotlin.test.assertTrue(worst < 1e-9, "spin 0 differs from the Schwarzschild term by $worst")
		fun exactModel(a: Double, y: Double, tilt: Double): Double {
			// (Spin along +z tilted by [tilt] toward +x.)
			val spin = V3(kotlin.math.sin(tilt), 0.0, kotlin.math.cos(tilt)) * a
			val traced = OrbitField(listOf(HoleModule(V3.ZERO, rs, spin)), emptyList()).trace(V3(-far, y, 0.0), V3(1.0, 0.0, 0.0), reach = far)
			val e = traced.escape ?: return Double.NaN
			return atan2(e.y, e.x)
		}
		fun kerrTilted(a: Double, y: Double, tilt: Double): Double {
			// (The tracer's spin is along +z: the light rotated instead, by -tilt about y.)
			val c = kotlin.math.cos(-tilt)
			val sn = kotlin.math.sin(-tilt)
			fun rot(p: DoubleArray) = doubleArrayOf(c * p[0] + sn * p[2], p[1], -sn * p[0] + c * p[2])
			val ray = HamiltonianRay(ComposedSpacetime(listOf(KerrSource(0.0, 0.0, 0.0, m, a))), rtol = 1e-10, atol = 1e-12)
			val path = ray.trace(rot(doubleArrayOf(-far, y, 0.0)), rot(doubleArrayOf(1.0, 0.0, 0.0)), 2.5 * far, maxSegment = 1.0)
			if (path.end == NullRay.End.CAPTURED) return Double.NaN
			val p = path.points
			val back = doubleArrayOf(c * 0 + 0.0, 0.0, 0.0)
			back.hashCode()
			// (Back by +tilt.)
			fun unrot(q: DoubleArray) = doubleArrayOf(c * q[0] - sn * q[2], q[1], sn * q[0] + c * q[2])
			val a1 = unrot(p[p.size - 2])
			val a2 = unrot(p[p.size - 1])
			return atan2(a2[1] - a1[1], a2[0] - a1[0])
		}
		for (spin in listOf(0.5, 0.9)) for (tilt in listOf(0.0, 0.8)) {
			val impacts = listOf(1.4, 1.6, 2.0, 2.4, 2.8, 3.2, 3.6, 4.0, 5.0, 6.0, 8.0, 12.0, 20.0)
			for (bRs in impacts) {
				val line = listOf(1.0, -1.0).joinToString("; ") { side ->
					val y = side * bRs * rs
					val k = kerrTilted(spin * m, y, tilt)
					val d = exactModel(spin * m, y, tilt)
					val px = if (d.isNaN() || k.isNaN()) (if (d.isNaN() == k.isNaN()) "both captured" else "capture differs") else "%.2f".format(Math.abs(Math.IEEEremainder(d - k, 2.0 * Math.PI)) / pixel)
					"%+.0f side %s px".format(side, px)
				}
				println("  spin %.1f, tilt %.1f, b %5.1f r_s: %s".format(spin, tilt, bRs, line))
			}
			for (side in listOf(1.0, -1.0)) {
				val kerrEdge = edge(side) { y -> kerrTilted(spin * m, y * rs, tilt) }
				val modelEdge = edge(side) { y -> exactModel(spin * m, y * rs, tilt) }
				println("  spin %.1f, tilt %.1f, shadow edge on the %+.0f side: Kerr %.4f r_s, exact model %.4f r_s".format(spin, tilt, side, kerrEdge, modelEdge))
			}
		}
	}

	/**
	 * The ground test's spinning view (groundAroundHole side_spin): a camera 15 blocks from a hole of m 1, spin 0.9 (axis
	 * up), floor 7 below, looking at it 10 degrees down; where a grid of its rays meets the floor (or that they're
	 * captured), by the exact-Kerr orbit field and by the Kerr tracer, physics axes (z up). Prints how far apart.
	 */
	@Test
	fun groundView() {
		val m = 1.0
		val a = 0.9
		val camera = V3(-15.0, 0.0, 0.0)
		val floor = -7.0
		val field = OrbitField(listOf(HoleModule(V3.ZERO, 2.0 * m, V3(0.0, 0.0, a * m))), emptyList())
		field.exactKerr = true
		val ray = HamiltonianRay(ComposedSpacetime(listOf(KerrSource(0.0, 0.0, 0.0, m, a * m))), rtol = 1e-9, atol = 1e-11)
		fun hitPoints(points: List<DoubleArray>): DoubleArray? {
			for (k in 1 until points.size) {
				val p = points[k - 1]
				val q = points[k]
				if (p[2] > floor && q[2] <= floor) {
					val f = (p[2] - floor) / (p[2] - q[2])
					return doubleArrayOf(p[0] + f * (q[0] - p[0]), p[1] + f * (q[1] - p[1]))
				}
			}
			return null
		}
		var worst = 0.0
		var differ = 0
		var compared = 0
		val lines = ArrayList<String>()
		for (i in -6..6) for (j in -4..4) {
			val yaw = Math.toRadians(i * 5.0)
			val pitch = Math.toRadians(-10.0 + j * 5.0)
			val d = V3(kotlin.math.cos(pitch) * kotlin.math.cos(yaw), kotlin.math.cos(pitch) * kotlin.math.sin(yaw), kotlin.math.sin(pitch))
			val traced = field.trace(camera, d, reach = 200.0, record = true, recordEvery = 0.05)
			val modelHit = hitPoints(traced.points.map { doubleArrayOf(it.x, it.y, it.z) })
			val path = ray.trace(doubleArrayOf(camera.x, camera.y, camera.z), doubleArrayOf(d.x, d.y, d.z), 300.0, maxSegment = 0.05)
			val kerrHit = hitPoints(path.points)
			val modelCaptured = traced.escape == null && modelHit == null
			val kerrCaptured = path.end == NullRay.End.CAPTURED && kerrHit == null
			if (modelHit != null && kerrHit != null) {
				compared++
				val dist = kotlin.math.hypot(modelHit[0] - kerrHit[0], modelHit[1] - kerrHit[1])
				worst = maxOf(worst, dist)
				if (dist > 0.05) lines += "  yaw %+3d pitch %+3d: model (%.2f, %.2f), Kerr (%.2f, %.2f), %.2f apart".format(i * 5, -10 + j * 5, modelHit[0], modelHit[1], kerrHit[0], kerrHit[1], dist)
			} else if ((modelHit == null) != (kerrHit == null) || modelCaptured != kerrCaptured) {
				differ++
				lines += "  yaw %+3d pitch %+3d: model %s, Kerr %s".format(i * 5, -10 + j * 5, modelHit?.toList() ?: (if (modelCaptured) "captured" else "no floor"), kerrHit?.toList() ?: (if (kerrCaptured) "captured" else "no floor"))
			}
		}
		println("== ground view, spin 0.9: %d rays hit the floor in both, worst %.3f blocks apart; %d differ in what they reach".format(compared, worst, differ))
		lines.take(25).forEach { println(it) }
	}

	private fun solve3(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
		val m = Array(3) { i -> doubleArrayOf(a[i][0], a[i][1], a[i][2], b[i]) }
		for (col in 0 until 3) {
			val pivot = (col until 3).maxBy { Math.abs(m[it][col]) }
			val t = m[col]; m[col] = m[pivot]; m[pivot] = t
			for (row in 0 until 3) if (row != col) {
				val f = m[row][col] / m[col][col]
				for (k in col until 4) m[row][k] -= f * m[col][k]
			}
		}
		return DoubleArray(3) { m[it][3] / m[it][it] }
	}
}
