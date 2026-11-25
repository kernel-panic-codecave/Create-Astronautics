package net.kernelpanicsoft.relativity.physics

import net.kernelpanicsoft.relativity.physics.compile.FieldCompiler
import net.kernelpanicsoft.relativity.physics.compile.FieldSet
import net.kernelpanicsoft.relativity.physics.field.KerrHole
import net.kernelpanicsoft.relativity.physics.field.SourceInstance
import net.kernelpanicsoft.relativity.physics.integrate.LightPath
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * Prototype (run with EIKONAL=1): the lens as a wavefront solve instead of a marched table. A non-spinning hole keeps
 * every light ray in a plane through it, so a 2D solve in the camera's plane tests the method: arrival time T and launch
 * angle θ on a polar grid round the hole (log r, azimuth φ unwrapped to ±[TURNS]·π so each winding order is its own sheet:
 * image order n is first arrival on its sheet). Semi-Lagrangian sweeping: a node's T is the least, over its 8 neighbour
 * edges, of the edge's interpolated T plus the light's travel time across (the compiled field's metric at the nodes), θ
 * carried from the minimiser. Scored against LightPath through the same compiled field: every point along a fan of
 * traced rays, at its own unwrapped φ, by its launch angle (px).
 *
 * Verdict (2026-11-24): far from the lens's gate. Schwarzschild, 384 x 2304 nodes: median ~10 px; flat space (EIKONAL_MASS
 * = 0.001) still ~17 px, so the scheme is first order at best (its launch error ~ a cell's angular size, ~7-15 px here),
 * and 3D for the general case. Kept for reference; the marched table (0.02 px median, ~100k rays) stays.
 */
class EikonalPrototypeTest {
	private val m = System.getenv("EIKONAL_MASS")?.toDouble() ?: 1.0
	private val camera = doubleArrayOf(15.0, 0.0, 0.0)
	private val pixel = Math.toRadians(70.0) / 1080.0

	/** The lower metric's planar parts at a node: g00, g0x, g0y, gxx, gxy, gyy. */
	private fun lowerMetric(field: FieldSet, x: Double, y: Double): DoubleArray {
		val out = DoubleArray(7)
		val at = doubleArrayOf(x, y, 0.0)
		field.evaluate(at, DoubleArray(3), out)
		val c = 2.0 * out[0]
		val b = doubleArrayOf(-out[4], -out[5], -out[6])
		val g = Array(3) { DoubleArray(3) }
		for (k in 0..2) {
			field.evaluate(at, DoubleArray(3) { if (it == k) 1.0 else 0.0 }, out)
			for (i in 0..2) g[i][k] = out[4 + i] + b[i]
		}
		val gi = invert(g)
		val gib = DoubleArray(3) { i -> gi[i][0] * b[0] + gi[i][1] * b[1] + gi[i][2] * b[2] }
		val schur = c - (b[0] * gib[0] + b[1] * gib[1] + b[2] * gib[2])
		// (Block inverse of [[c, bᵀ], [b, G]]: g_00 = 1/S, g_0i = −(G⁻¹b)_i / S, g_ij = G⁻¹ + G⁻¹b bᵀG⁻¹ / S.)
		return doubleArrayOf(1.0 / schur, -gib[0] / schur, -gib[1] / schur,
			gi[0][0] + gib[0] * gib[0] / schur, gi[0][1] + gib[0] * gib[1] / schur, gi[1][1] + gib[1] * gib[1] / schur)
	}

	/** Coordinate time light takes over displacement ([dx], [dy]) with lower metric [g]: the future root of ds² = 0. */
	private fun travel(g: DoubleArray, dx: Double, dy: Double): Double {
		val a = g[0]
		val beta = g[1] * dx + g[2] * dy
		val gamma = g[3] * dx * dx + 2.0 * g[4] * dx * dy + g[5] * dy * dy
		val disc = beta * beta - a * gamma
		if (!(a < 0.0) || disc < 0.0) return Double.POSITIVE_INFINITY
		return (beta + sqrt(disc)) / -a
	}

	private fun invert(m: Array<DoubleArray>): Array<DoubleArray> {
		val a = m[0][0]; val b = m[0][1]; val c = m[0][2]
		val d = m[1][0]; val e = m[1][1]; val f = m[1][2]
		val g = m[2][0]; val h = m[2][1]; val i = m[2][2]
		val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
		return arrayOf(
			doubleArrayOf((e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det),
			doubleArrayOf((f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det),
			doubleArrayOf((d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det),
		)
	}

	private class Grid(val nr: Int, val nphi: Int, val umin: Double, val umax: Double, val turns: Double) {
		val du = (umax - umin) / (nr - 1)
		val phimax = turns * PI
		val dphi = 2.0 * phimax / (nphi - 1)
		fun r(i: Int) = exp(umin + i * du)
		fun phi(j: Int) = -phimax + j * dphi
		fun index(i: Int, j: Int) = i * nphi + j
	}

	@Test
	fun schwarzschildMultiImage() {
		assumeTrue(System.getenv("EIKONAL") != null, "prototype: EIKONAL=1 to run")
		val sizes = System.getenv("EIKONAL_SIZES")?.split(",")?.map { it.trim().split("x").let { (a, b) -> a.toInt() to b.toInt() } } ?: listOf(192 to 1152, 384 to 2304)
		for ((nr, nphi) in sizes) run(nr, nphi)
	}

	private fun run(nr: Int, nphi: Int) {
		val field = FieldSet(listOf(SourceInstance(KerrHole, doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(m, 0.0, 0.0, 0.0)))) { FieldCompiler.compile(it) }
		val grid = Grid(nr, nphi, ln(2.1 * m), ln(60.0), 3.0)
		val n = nr * nphi
		val started = System.nanoTime()
		// The metric at every node (each physical place once: the sheets share it, by φ mod 2π).
		val metric = Array(n) { k ->
			val i = k / nphi
			val j = k % nphi
			lowerMetric(field, grid.r(i) * cos(grid.phi(j)), grid.r(i) * sin(grid.phi(j)))
		}
		val px = DoubleArray(n) { grid.r(it / nphi) * cos(grid.phi(it % nphi)) }
		val py = DoubleArray(n) { grid.r(it / nphi) * sin(grid.phi(it % nphi)) }
		val time = DoubleArray(n) { Double.POSITIVE_INFINITY }
		// The launch angle (interpolated as an angle difference, so its wrap at ±π, right where rays aim at the hole, is
		// harmless). And the factoring: on the camera's own sheet, T and θ are interpolated as the straight-line ones
		// (T0 = distance from the camera, θ0 = its direction: exact, singular at the camera) plus a smooth correction, so
		// the source's kink isn't smeared (factored eikonal) and only the light's deflection is carried.
		val launch = DoubleArray(n)
		val fixed = BooleanArray(n)
		fun wrap(a: Double): Double {
			var x = a
			while (x > PI) x -= 2.0 * PI
			while (x <= -PI) x += 2.0 * PI
			return x
		}
		// (T0: the travel time in the camera's own metric held fixed: Kerr–Schild's is strongly anisotropic there (its shift
		// ~2M/r), so a Euclidean T0 left T − T0 a cone at the camera, the kink factoring exists to take out.)
		val cameraMetric = lowerMetric(field, camera[0], camera[1])
		fun t0(x: Double, y: Double) = travel(cameraMetric, camera[0] - x, camera[1] - y)
		fun theta0(x: Double, y: Double) = atan2(y - camera[1], x - camera[0])
		val factored = BooleanArray(n) { abs(grid.phi(it % nphi)) < PI - 2.0 * grid.dphi }
		// The source: nodes on the camera's own sheet within 0.6 blocks, their launch angles shot exactly (LightPath:
		// secant on θ until the light reaches the node; even 0.6 blocks bends it a few pixels by a hole), their times
		// straight (second order in the bend).
		val shooter = LightPath(field, rtol = 1e-10, atol = 1e-12)
		var seedShift = 0.0
		fun landing(theta: Double, distance: Double): Double {
			val path = shooter.trace(LightPath.Trace(camera.copyOf(), doubleArrayOf(cos(theta), sin(theta), 0.0), arriving = true), distance + 0.05, maxSegment = 0.01)
			val q = DoubleArray(3)
			val r = DoubleArray(3)
			for (i in 1 until path.size) {
				path.point(i, q)
				if (t0(q[0], q[1]) < distance) continue
				path.point(i - 1, r)
				return atan2(r[1] - camera[1] + (q[1] - r[1]) * 0.5, r[0] - camera[0] + (q[0] - r[0]) * 0.5)
			}
			return theta
		}
		for (k in 0 until n) {
			if (abs(grid.phi(k % nphi)) > PI) continue
			val dx = camera[0] - px[k]
			val dy = camera[1] - py[k]
			val distance = sqrt(dx * dx + dy * dy)
			if (distance > (System.getenv("EIKONAL_SEED")?.toDouble() ?: 0.6)) continue
			// (Second order: the metric between the camera's and the node's, not the node's alone.)
			val between = DoubleArray(6) { 0.5 * (cameraMetric[it] + metric[k][it]) }
			time[k] = travel(between, dx, dy)
			val want = atan2(-dy, -dx)
			var theta = want
			if (distance > 1e-6) for (iteration in 0 until 4) theta = wrap(theta + wrap(want - landing(theta, distance)))
			launch[k] = theta
			fixed[k] = true
			seedShift = maxOf(seedShift, abs(wrap(theta - want)))
		}
		println("  seeds: largest shot correction ${"%.4f".format(seedShift / pixel)} px")
		val offsets = arrayOf(intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, 1), intArrayOf(-1, 1), intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, -1), intArrayOf(1, -1))
		val g = DoubleArray(6)
		var updates = 0L
		fun update(i: Int, j: Int): Double {
			val k = grid.index(i, j)
			if (fixed[k]) return 0.0
			var best = time[k]
			var bestLaunch = launch[k]
			for (e in 0 until 8) {
				val a = offsets[e]
				val b = offsets[(e + 1) % 8]
				val i1 = i + a[0]; val j1 = j + a[1]; val i2 = i + b[0]; val j2 = j + b[1]
				if (i1 !in 0 until nr || i2 !in 0 until nr || j1 !in 0 until nphi || j2 !in 0 until nphi) continue
				val k1 = grid.index(i1, j1)
				val k2 = grid.index(i2, j2)
				val t1 = time[k1]
				val t2 = time[k2]
				if (t1 == Double.POSITIVE_INFINITY && t2 == Double.POSITIVE_INFINITY) continue
				for (q in 0..5) g[q] = 0.5 * metric[k][q] + 0.25 * (metric[k1][q] + metric[k2][q])
				val factor = factored[k] && factored[k1] && factored[k2]
				val u1 = if (factor) t1 - t0(px[k1], py[k1]) else t1
				val u2 = if (factor) t2 - t0(px[k2], py[k2]) else t2
				fun f(s: Double): Double {
					val yx = (1.0 - s) * px[k1] + s * px[k2]
					val yy = (1.0 - s) * py[k1] + s * py[k2]
					val u = if (t1 == Double.POSITIVE_INFINITY) (if (s < 1.0) Double.POSITIVE_INFINITY else u2)
					else if (t2 == Double.POSITIVE_INFINITY) (if (s > 0.0) Double.POSITIVE_INFINITY else u1)
					else (1.0 - s) * u1 + s * u2
					val t = if (factor) u + t0(yx, yy) else u
					return t + travel(g, yx - px[k], yy - py[k])
				}
				// (Golden section on s in [0, 1], then the ends.)
				var lo = 0.0
				var hi = 1.0
				val phiG = 0.6180339887
				var x1 = hi - phiG * (hi - lo)
				var x2 = lo + phiG * (hi - lo)
				var f1 = f(x1)
				var f2 = f(x2)
				for (it in 0 until 18) {
					if (f1 < f2) { hi = x2; x2 = x1; f2 = f1; x1 = hi - phiG * (hi - lo); f1 = f(x1) }
					else { lo = x1; x1 = x2; f1 = f2; x2 = lo + phiG * (hi - lo); f2 = f(x2) }
				}
				var s = 0.5 * (lo + hi)
				var v = f(s)
				val v0 = f(0.0)
				val v1 = f(1.0)
				if (v0 < v) { v = v0; s = 0.0 }
				if (v1 < v) { v = v1; s = 1.0 }
				updates++
				if (v < best) {
					best = v
					val w = when {
						t1 == Double.POSITIVE_INFINITY -> 1.0
						t2 == Double.POSITIVE_INFINITY -> 0.0
						else -> s
					}
					// (θ is constant along the light: the upstream point's, interpolated as its deflection where factored.)
					bestLaunch = if (factor) {
						val a1 = wrap(launch[k1] - theta0(px[k1], py[k1]))
						val a2 = wrap(launch[k2] - theta0(px[k2], py[k2]))
						val yx = (1.0 - w) * px[k1] + w * px[k2]
						val yy = (1.0 - w) * py[k1] + w * py[k2]
						wrap(theta0(yx, yy) + a1 + w * wrap(a2 - a1))
					} else wrap(launch[k1] + w * wrap(launch[k2] - launch[k1]))
				}
			}
			val change = if (time[k] == Double.POSITIVE_INFINITY) (if (best < Double.POSITIVE_INFINITY) 1.0 else 0.0) else time[k] - best
			time[k] = best
			launch[k] = bestLaunch
			return change
		}
		var sweeps = 0
		while (sweeps < 80) {
			var most = 0.0
			val order = sweeps % 4
			val iRange = if (order % 2 == 0) (0 until nr) else (nr - 1 downTo 0)
			val jRange = if (order < 2) (0 until nphi) else (nphi - 1 downTo 0)
			for (i in iRange) for (j in jRange) most = maxOf(most, update(i, j))
			sweeps++
			if (most < 1e-10 && sweeps >= 4) break
		}
		val solveMillis = (System.nanoTime() - started) / 1e6

		// The truth: a fan of rays from the camera, dense toward the hole (it's at θ = π from the camera).
		val light = LightPath(field, rtol = 1e-9, atol = 1e-11)
		val errors = Array(3) { ArrayList<Double>() }
		val bins = doubleArrayOf(4.0, 8.0, 15.0, 30.0, 60.0)
		val byRadius = Array(3) { Array(bins.size) { ArrayList<Double>() } }
		val angles = (0 until 2000).map { PI + 0.9 * (it / 1999.0 * 2.0 - 1.0) } + (0 until 400).map { -PI + 2.0 * PI * it / 400.0 }
		val point = DoubleArray(3)
		for ((index, theta) in angles.withIndex()) {
			val trace = index == 1200 || index == 1600
			val path = light.trace(LightPath.Trace(camera.copyOf(), doubleArrayOf(cos(theta), sin(theta), 0.0), arriving = true), 180.0, maxSegment = 0.25)
			var phiPrev = atan2(camera[1], camera[0])
			var unwrapped = phiPrev
			for (p in 1 until path.size) {
				path.point(p, point)
				val r = sqrt(point[0] * point[0] + point[1] * point[1])
				val phi = atan2(point[1], point[0])
				var step = phi - phiPrev
				if (step > PI) step -= 2.0 * PI
				if (step < -PI) step += 2.0 * PI
				unwrapped += step
				phiPrev = phi
				if (r < 2.25 * m || r > 58.0 || abs(unwrapped) > grid.phimax - grid.dphi) continue
				val dc = sqrt((point[0] - camera[0]) * (point[0] - camera[0]) + (point[1] - camera[1]) * (point[1] - camera[1]))
				if (dc < 1.0) continue
				// (Bilinear in log r, φ.)
				val fu = (ln(r) - grid.umin) / grid.du
				val fphi = (unwrapped + grid.phimax) / grid.dphi
				val i0 = fu.toInt().coerceIn(0, nr - 2)
				val j0 = fphi.toInt().coerceIn(0, nphi - 2)
				val wu = fu - i0
				val wp = fphi - j0
				val corners = intArrayOf(grid.index(i0, j0), grid.index(i0 + 1, j0), grid.index(i0, j0 + 1), grid.index(i0 + 1, j0 + 1))
				if (corners.any { time[it] == Double.POSITIVE_INFINITY }) continue
				val ws = doubleArrayOf((1 - wu) * (1 - wp), wu * (1 - wp), (1 - wu) * wp, wu * wp)
				// (Read as it's carried: the deflection where factored, plus the point's own straight-line direction.)
				val factor = corners.all { factored[it] }
				val reference = if (factor) theta0(point[0], point[1]) else launch[corners[0]]
				var sum = 0.0
				for (c in 0..3) sum += ws[c] * wrap(launch[corners[c]] - (if (factor) theta0(px[corners[c]], py[corners[c]]) else reference))
				var err = wrap(reference + sum) - theta
				while (err > PI) err -= 2.0 * PI
				while (err < -PI) err += 2.0 * PI
				val order = (abs(unwrapped) / PI).toInt().coerceAtMost(2)
				errors[order] += abs(err) / pixel
				if (trace && p % 8 == 0) println("    ray θ=${"%.3f".format(theta)}: at r ${"%.2f".format(r)} φ ${"%.3f".format(unwrapped)} from camera ${"%.2f".format(dc)}: ${"%.2f".format(err / pixel)} px")
				byRadius[order][bins.indexOfFirst { r < it }.coerceAtLeast(0)] += abs(err) / pixel
			}
		}
		fun q(list: List<Double>, p: Double) = list.sorted().getOrNull(((list.size - 1) * p).toInt())?.let { "%.2f".format(it) } ?: "-"
		println("Eikonal $nr x $nphi (${n / 1000}k nodes): ${sweeps} sweeps, ${updates / 1_000_000} M edge updates, solve ${"%.0f".format(solveMillis)} ms (CPU, one thread)")
		for (order in 0..2) {
			val e = errors[order]
			println("  order $order: ${e.size} points, launch error (px) median ${q(e, 0.5)}, 90% ${q(e, 0.9)}, 99% ${q(e, 0.99)}, max ${q(e, 1.0)}; over 1 px ${e.count { it > 1.0 }}")
			println("    by r: " + bins.indices.joinToString { b -> "<${bins[b].toInt()}: ${q(byRadius[order][b], 0.5)} (${byRadius[order][b].size})" })
		}
	}
}
