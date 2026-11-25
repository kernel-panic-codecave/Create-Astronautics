package net.kernelpanicsoft.relativity.physics

import net.kernelpanicsoft.relativity.physics.compile.FieldCompiler
import net.kernelpanicsoft.relativity.physics.compile.FieldSet
import net.kernelpanicsoft.relativity.physics.field.KerrHole
import net.kernelpanicsoft.relativity.physics.field.SourceInstance
import net.kernelpanicsoft.relativity.physics.integrate.LightPath
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * Prototype (run with EIKONAL3D=1): primary images in 3D by a first-arrival wavefront solve (a 3D eikonal has no sheets
 * for later images: space minus a ball has no loops to unwrap). Grid centred on the camera: ln ρ (distance from it),
 * polar angle α from its axis toward the hole, azimuth β round it (periodic). Factored: a node's straight-line launch is
 * its own direction (α, β) and T0 the travel time in the camera's own metric; only the deflection is carried. Marched
 * outward shell by shell: each node the least, over the 8 triangles of the previous shell's 3 x 3 patch round it, of the
 * triangle's interpolated T plus the light's travel time across (barycentric minimum), then two lateral passes in the
 * shell. Primary rays nearly always move outward from the camera; those bent back past 90 degrees (by the shadow's edge)
 * are reported apart. Scored against LightPath: a fan of rays, primaries (winding < π about the hole), launch error (px).
 * EIKONAL3D_SPIN, EIKONAL3D_SIZES (e.g. 48x96x192,64x128x256).
 */
class EikonalPrimaries3DTest {
	private val m = 1.0
	private val spin = System.getenv("EIKONAL3D_SPIN")?.toDouble() ?: 0.0
	private val camera = doubleArrayOf(15.0, 0.0, 1.0)
	private val pixel = Math.toRadians(70.0) / 1080.0

	/** The lower metric at x: g00, g0x, g0y, g0z, gxx, gxy, gxz, gyy, gyz, gzz. */
	private fun lowerMetric(field: FieldSet, x: DoubleArray): DoubleArray {
		val out = DoubleArray(7)
		field.evaluate(x, DoubleArray(3), out)
		val c = 2.0 * out[0]
		val b = doubleArrayOf(-out[4], -out[5], -out[6])
		val g = Array(3) { DoubleArray(3) }
		for (k in 0..2) {
			field.evaluate(x, DoubleArray(3) { if (it == k) 1.0 else 0.0 }, out)
			for (i in 0..2) g[i][k] = out[4 + i] + b[i]
		}
		val gi = invert(g)
		val gib = DoubleArray(3) { i -> gi[i][0] * b[0] + gi[i][1] * b[1] + gi[i][2] * b[2] }
		val schur = c - (b[0] * gib[0] + b[1] * gib[1] + b[2] * gib[2])
		fun s(i: Int, j: Int) = gi[i][j] + gib[i] * gib[j] / schur
		return doubleArrayOf(1.0 / schur, -gib[0] / schur, -gib[1] / schur, -gib[2] / schur, s(0, 0), s(0, 1), s(0, 2), s(1, 1), s(1, 2), s(2, 2))
	}

	/** Coordinate time light takes over displacement [d] with lower metric [g]: the future root of ds² = 0. */
	private fun travel(g: DoubleArray, dx: Double, dy: Double, dz: Double): Double {
		val a = g[0]
		val beta = g[1] * dx + g[2] * dy + g[3] * dz
		val gamma = g[4] * dx * dx + g[7] * dy * dy + g[9] * dz * dz + 2.0 * (g[5] * dx * dy + g[6] * dx * dz + g[8] * dy * dz)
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

	@Test
	fun primaries() {
		assumeTrue(System.getenv("EIKONAL3D") != null, "prototype: EIKONAL3D=1 to run")
		val sizes = System.getenv("EIKONAL3D_SIZES")?.split(",")?.map { s -> s.trim().split("x").map { it.toInt() } } ?: listOf(listOf(48, 96, 192), listOf(64, 128, 256))
		for (size in sizes) run(size[0], size[1], size[2])
	}

	private fun run(nu: Int, na: Int, nb: Int) {
		val field = FieldSet(listOf(SourceInstance(KerrHole, doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(m, 0.0, 0.0, spin * m)))) { FieldCompiler.compile(it) }
		// The camera's frame: its axis toward the hole, two across.
		val axis = doubleArrayOf(-camera[0], -camera[1], -camera[2]).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }
		val e1 = doubleArrayOf(axis[1] * 1.0 - axis[2] * 0.0, axis[2] * 0.0 - axis[0] * 1.0, 0.0).let { v -> // axis × z, then made unit
			val c = doubleArrayOf(axis[1] * 1.0 - axis[2] * 0.0, axis[2] * 0.0 - axis[0] * 1.0, axis[0] * 0.0 - axis[1] * 0.0)
			val l = sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2]); DoubleArray(3) { c[it] / l } }
		val e2 = doubleArrayOf(axis[1] * e1[2] - axis[2] * e1[1], axis[2] * e1[0] - axis[0] * e1[2], axis[0] * e1[1] - axis[1] * e1[0])
		val umin = ln(0.1)
		val umax = ln(60.0)
		val du = (umax - umin) / (nu - 1)
		// (α from just off the axis to just off its back: the poles are left out, their rays aren't the hole's interest.)
		val amin = 0.5 * PI / na
		val da = (PI - 2.0 * amin) / (na - 1)
		val db = 2.0 * PI / nb
		fun dir(i: Int, j: Int): DoubleArray {
			val a = amin + i * da
			val b = j * db
			return DoubleArray(3) { k -> cos(a) * axis[k] + sin(a) * (cos(b) * e1[k] + sin(b) * e2[k]) }
		}
		val dirs = Array(na * nb) { dir(it / nb, it % nb) }
		val cameraMetric = lowerMetric(field, camera)
		fun t0(x: DoubleArray) = travel(cameraMetric, camera[0] - x[0], camera[1] - x[1], camera[2] - x[2])
		val started = System.nanoTime()
		val layer = na * nb
		// Per node: position, metric, T, launch direction (unit).
		val pos = Array(nu * layer) { k -> val r = exp(umin + (k / layer) * du); val d = dirs[k % layer]; DoubleArray(3) { camera[it] + r * d[it] } }
		val metric = Array(nu * layer) { k ->
			val p = pos[k]
			// (Inside the horizon: none; its nodes stay unreached.)
			if (sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]) < 2.05 * m) null else lowerMetric(field, p)
		}
		val time = DoubleArray(nu * layer) { Double.POSITIVE_INFINITY }
		val launch = Array(nu * layer) { DoubleArray(3) }
		// The first shell: launches shot exactly (secant on the direction), times with the camera-node metric's mean.
		val shooter = LightPath(field, rtol = 1e-10, atol = 1e-12)
		val r0 = exp(umin)
		for (k in 0 until layer) {
			val g = metric[k] ?: continue
			val p = pos[k]
			val mean = DoubleArray(10) { 0.5 * (cameraMetric[it] + g[it]) }
			time[k] = travel(mean, camera[0] - p[0], camera[1] - p[1], camera[2] - p[2])
			val want = dirs[k]
			var d = want.copyOf()
			for (iteration in 0 until 3) {
				val path = shooter.trace(LightPath.Trace(camera.copyOf(), d, arriving = true), r0 * 1.05, maxSegment = r0 / 50)
				val q = DoubleArray(3)
				var landed = want
				for (s in 1 until path.size) {
					path.point(s, q)
					val off = DoubleArray(3) { q[it] - camera[it] }
					val l = sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2])
					if (l >= r0) { landed = DoubleArray(3) { off[it] / l }; break }
				}
				d = DoubleArray(3) { d[it] + (want[it] - landed[it]) }.let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { v[it] / l } }
			}
			launch[k] = d
		}
		var triangles = 0L
		val bar = DoubleArray(3)
		// The best over one triangle (nodes ka, kb, kc) for node k: barycentric minimum by coordinate golden sections.
		fun triangle(k: Int, ka: Int, kb: Int, kc: Int, best: DoubleArray): Boolean {
			val ta = time[ka]; val tb = time[kb]; val tc = time[kc]
			if (ta == Double.POSITIVE_INFINITY || tb == Double.POSITIVE_INFINITY || tc == Double.POSITIVE_INFINITY) return false
			val g0 = metric[k] ?: return false
			val ga = metric[ka] ?: return false
			val pa = pos[ka]; val pb = pos[kb]; val pc = pos[kc]; val px = pos[k]
			val ua = ta - t0(pa); val ub = tb - t0(pb); val uc = tc - t0(pc)
			val g = DoubleArray(10) { 0.5 * (g0[it] + ga[it]) }
			fun f(s: Double, t: Double): Double {
				val w = 1.0 - s - t
				val y = DoubleArray(3) { w * pa[it] + s * pb[it] + t * pc[it] }
				val u = w * ua + s * ub + t * uc
				return u + t0(y) + travel(g, y[0] - px[0], y[1] - px[1], y[2] - px[2])
			}
			var s = 1.0 / 3.0
			var t = 1.0 / 3.0
			for (pass in 0 until 3) {
				// (Along s with t held, then t with s held, each over its feasible range.)
				for (axisIndex in 0..1) {
					var lo = 0.0
					var hi = if (axisIndex == 0) 1.0 - t else 1.0 - s
					val phiG = 0.6180339887
					fun at(v: Double) = if (axisIndex == 0) f(v, t) else f(s, v)
					var x1 = hi - phiG * (hi - lo)
					var x2 = lo + phiG * (hi - lo)
					var f1 = at(x1)
					var f2 = at(x2)
					for (it in 0 until 10) {
						if (f1 < f2) { hi = x2; x2 = x1; f2 = f1; x1 = hi - phiG * (hi - lo); f1 = at(x1) }
						else { lo = x1; x1 = x2; f1 = f2; x2 = lo + phiG * (hi - lo); f2 = at(x2) }
					}
					if (axisIndex == 0) s = 0.5 * (lo + hi) else t = 0.5 * (lo + hi)
				}
			}
			triangles++
			val v = f(s, t)
			if (v >= best[0]) return false
			best[0] = v
			bar[0] = 1.0 - s - t; bar[1] = s; bar[2] = t
			return true
		}
		fun take(k: Int, ka: Int, kb: Int, kc: Int) {
			// (θ constant along the light: the upstream point's, its deflection carried, its own straight direction added.)
			val y = DoubleArray(3) { bar[0] * pos[ka][it] + bar[1] * pos[kb][it] + bar[2] * pos[kc][it] }
			val off = DoubleArray(3) { y[it] - camera[it] }
			val l = sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2])
			val straight = DoubleArray(3) { off[it] / l }
			val da0 = DoubleArray(3) { launch[ka][it] - dirs[ka % layer][it] }
			val db0 = DoubleArray(3) { launch[kb][it] - dirs[kb % layer][it] }
			val dc0 = DoubleArray(3) { launch[kc][it] - dirs[kc % layer][it] }
			val v = DoubleArray(3) { straight[it] + bar[0] * da0[it] + bar[1] * db0[it] + bar[2] * dc0[it] }
			val vl = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
			launch[k] = DoubleArray(3) { v[it] / vl }
		}
		fun index(s: Int, i: Int, j: Int) = s * layer + i * nb + ((j % nb) + nb) % nb
		// Outward, shell by shell.
		for (s in 1 until nu) {
			for (pass in 0 until 3) {
				for (i in 0 until na) for (j in 0 until nb) {
					val k = index(s, i, j)
					if (metric[k] == null) continue
					val best = doubleArrayOf(time[k])
					var winner: IntArray? = null
					// (The previous shell's 3 x 3 patch round it, 8 triangles about its middle; in the later passes the
					// shell's own neighbours too, paired with the previous shell's middle.)
					val ring = arrayOf(intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, 1), intArrayOf(-1, 1), intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, -1), intArrayOf(1, -1))
					val centre = index(s - 1, i, j)
					for (e in 0 until 8) {
						val a = ring[e]; val b = ring[(e + 1) % 8]
						if (i + a[0] !in 0 until na || i + b[0] !in 0 until na) continue
						val ka = index(s - 1, i + a[0], j + a[1])
						val kb = index(s - 1, i + b[0], j + b[1])
						if (triangle(k, centre, ka, kb, best)) winner = intArrayOf(centre, ka, kb)
						if (pass > 0) {
							val sa = index(s, i + a[0], j + a[1])
							val sb = index(s, i + b[0], j + b[1])
							if (triangle(k, centre, sa, sb, best)) winner = intArrayOf(centre, sa, sb)
						}
					}
					if (winner != null) {
						time[k] = best[0]
						take(k, winner[0], winner[1], winner[2])
					}
				}
			}
		}
		val solveMillis = (System.nanoTime() - started) / 1e6

		// The truth: a fan packed toward the hole, primaries only (swept < π about it).
		val light = LightPath(field, rtol = 1e-9, atol = 1e-11)
		val errors = ArrayList<Double>()
		val edges = doubleArrayOf(0.1, 0.15, 0.2, 0.3, 0.45, PI)
		val byAngle = Array(edges.size) { ArrayList<Double>() }
		var backward = 0
		val random = java.util.Random(4)
		val point = DoubleArray(3)
		val prev = DoubleArray(3)
		repeat(1500) { n ->
			val a = if (n < 1100) 0.45 * random.nextDouble() else PI * random.nextDouble()
			val b = 2.0 * PI * random.nextDouble()
			val d = DoubleArray(3) { k -> cos(a) * axis[k] + sin(a) * (cos(b) * e1[k] + sin(b) * e2[k]) }
			val path = light.trace(LightPath.Trace(camera.copyOf(), d, arriving = true), 120.0, maxSegment = 0.25)
			var swept = 0.0
			var lastRho = 0.0
			path.point(0, prev)
			for (p in 1 until path.size) {
				path.point(p, point)
				val lf = sqrt(prev[0] * prev[0] + prev[1] * prev[1] + prev[2] * prev[2])
				val lt = sqrt(point[0] * point[0] + point[1] * point[1] + point[2] * point[2])
				swept += acos(((prev[0] * point[0] + prev[1] * point[1] + prev[2] * point[2]) / (lf * lt)).coerceIn(-1.0, 1.0))
				System.arraycopy(point, 0, prev, 0, 3)
				if (swept >= PI) break
				val off = DoubleArray(3) { point[it] - camera[it] }
				val rho = sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2])
				if (rho < lastRho) { backward++; break }
				lastRho = rho
				if (rho < 1.0 || rho > 58.0) continue
				val nd = DoubleArray(3) { off[it] / rho }
				val alpha = acos((nd[0] * axis[0] + nd[1] * axis[1] + nd[2] * axis[2]).coerceIn(-1.0, 1.0))
				var beta = kotlin.math.atan2(nd[0] * e2[0] + nd[1] * e2[1] + nd[2] * e2[2], nd[0] * e1[0] + nd[1] * e1[1] + nd[2] * e1[2])
				if (beta < 0) beta += 2.0 * PI
				val fu = (ln(rho) - umin) / du
				val fa = (alpha - amin) / da
				val fb = beta / db
				val i0 = fu.toInt().coerceIn(0, nu - 2); val a0 = fa.toInt().coerceIn(0, na - 2); val b0 = fb.toInt()
				val wu = fu - i0; val wa = (fa - a0).coerceIn(0.0, 1.0); val wb = fb - b0
				var ok = true
				val v = DoubleArray(3) { off[it] / rho }
				for (c in 0 until 8) {
					val k = index(i0 + (c and 1), a0 + ((c shr 1) and 1), b0 + ((c shr 2) and 1))
					if (time[k] == Double.POSITIVE_INFINITY) { ok = false; break }
					val w = (if (c and 1 == 1) wu else 1 - wu) * (if ((c shr 1) and 1 == 1) wa else 1 - wa) * (if ((c shr 2) and 1 == 1) wb else 1 - wb)
					for (q in 0..2) v[q] += w * (launch[k][q] - dirs[k % layer][q])
				}
				if (!ok) continue
				val vl = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
				val e = acos(((v[0] * d[0] + v[1] * d[1] + v[2] * d[2]) / vl).coerceIn(-1.0, 1.0)) / pixel
				errors += e
				byAngle[edges.indexOfFirst { a < it }] += e
			}
		}
		errors.sort()
		fun q(p: Double) = errors.getOrNull(((errors.size - 1) * p).toInt())?.let { "%.2f".format(it) } ?: "-"
		println("Eikonal 3D, spin $spin, $nu x $na x $nb (${nu * layer / 1000}k nodes): ${triangles / 1_000_000} M triangle updates, solve ${"%.0f".format(solveMillis)} ms (CPU, one thread)")
		for (b in edges.indices) byAngle[b].sort()
		println("  by launch angle from the hole: " + edges.indices.joinToString { b -> "<${"%.2f".format(edges[b])}: ${byAngle[b].getOrNull(byAngle[b].size / 2)?.let { "%.2f".format(it) } ?: "-"} (${byAngle[b].size})" })
		println("  primaries: ${errors.size} points, launch error (px) median ${q(0.5)}, 90% ${q(0.9)}, 99% ${q(0.99)}, max ${q(1.0)}; over 1 px ${errors.count { it > 1.0 }}; rays turning back toward the camera (left out) $backward")
	}
}
