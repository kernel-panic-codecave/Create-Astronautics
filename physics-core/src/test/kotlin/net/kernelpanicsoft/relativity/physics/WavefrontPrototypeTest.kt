package net.kernelpanicsoft.relativity.physics

import net.kernelpanicsoft.relativity.physics.compile.FieldCompiler
import net.kernelpanicsoft.relativity.physics.compile.FieldSet
import net.kernelpanicsoft.relativity.physics.field.KerrHole
import net.kernelpanicsoft.relativity.physics.field.SourceInstance
import net.kernelpanicsoft.relativity.physics.integrate.LightPath
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * Prototype (run with WAVEFRONT=1): wavefront construction (seismology's adaptive ray front) for the lens. Rays leave
 * the camera on a cube of launch directions (a quadtree per face), each traced exactly (LightPath) and sampled at equal
 * path length: the front. Each ray's samples are kept as its deflection D = X − camera − s·d (the straight line from the
 * camera factored out: flat space exact at any cell size). A cell splits in four while its centre or edge-midpoint rays
 * miss what its corners predict by more than [tolerance] pixels of launch (the miss through the cell's own Jacobian),
 * or straddles the shadow, down to [deepest]. A world point's images: the cells whose tube (4 rays x 2 samples, the
 * factored map) contains it, solved by Newton; scored against LightPath (launch error in px, per image order).
 * WAVEFRONT_SPIN, WAVEFRONT_TOLERANCE (px), WAVEFRONT_DEEPEST (quadtree level).
 */
class WavefrontPrototypeTest {
	private val m = 1.0
	private val spin = System.getenv("WAVEFRONT_SPIN")?.toDouble() ?: 0.0
	private val tolerance = System.getenv("WAVEFRONT_TOLERANCE")?.toDouble() ?: 0.5
	private val deepest = System.getenv("WAVEFRONT_DEEPEST")?.toInt() ?: 11
	private val camera = doubleArrayOf(15.0, 0.0, 1.0)
	private val pixel = Math.toRadians(70.0) / 1080.0
	private val reach = 60.0
	private val ds = System.getenv("WAVEFRONT_DS")?.toDouble() ?: 0.25
	private val unit = 1 shl 13
	private val base = 3
	private val ringMost = System.getenv("WAVEFRONT_RING_MOST")?.toDouble() ?: Double.POSITIVE_INFINITY
	private val edgeDeepest = System.getenv("WAVEFRONT_EDGE")?.toInt() ?: deepest
	private val curved = System.getenv("WAVEFRONT_STRAIGHT") == null
	private val pinch = System.getenv("WAVEFRONT_PINCH")?.toDouble() ?: 50.0

	private class Ray(val samples: FloatArray, val count: Int, val captured: Boolean, val winding: Double) {
		/** With [hermite]: the deflection's derivatives by the launch's face coordinates a and b, per sample (3 each). */
		var da: FloatArray? = null
		var db: FloatArray? = null
	}

	/** Cubic Hermite across cells (each ray's derivatives by its launch) in place of bilinear: WAVEFRONT_HERMITE=1. */
	private val hermite = System.getenv("WAVEFRONT_HERMITE") != null

	/**
	 * The corners' (00, 10, 01, 11) weights at (u, v): their values', then (with [hermite]) their a and b derivatives'
	 * (per unit of cell): tensor cubic Hermite, the twist taken as 0.
	 */
	private fun patch(u: Double, v: Double): Array<DoubleArray> {
		if (!hermite) return arrayOf(doubleArrayOf((1 - u) * (1 - v), u * (1 - v), (1 - u) * v, u * v), DoubleArray(4), DoubleArray(4))
		fun h0(t: Double) = 2 * t * t * t - 3 * t * t + 1
		fun h1(t: Double) = -2 * t * t * t + 3 * t * t
		fun g0(t: Double) = t * t * t - 2 * t * t + t
		fun g1(t: Double) = t * t * t - t * t
		val hu = doubleArrayOf(h0(u), h1(u)); val hv = doubleArrayOf(h0(v), h1(v))
		val gu = doubleArrayOf(g0(u), g1(u)); val gv = doubleArrayOf(g0(v), g1(v))
		val value = DoubleArray(4); val du = DoubleArray(4); val dv = DoubleArray(4)
		for (q in 0..3) {
			val i = q and 1; val j = q shr 1
			value[q] = hu[i] * hv[j]; du[q] = gu[i] * hv[j]; dv[q] = hu[i] * gv[j]
		}
		return arrayOf(value, du, dv)
	}

	/** Launch direction on face [f] at face coordinates [a], [b] in [0, 1]. */
	private fun direction(f: Int, a: Double, b: Double): DoubleArray {
		val axis = f / 2
		val d = DoubleArray(3)
		d[axis] = if (f % 2 == 0) 1.0 else -1.0
		d[(axis + 1) % 3] = 2.0 * a - 1.0
		d[(axis + 2) % 3] = 2.0 * b - 1.0
		val l = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
		return DoubleArray(3) { d[it] / l }
	}

	private fun faceOf(d: DoubleArray): Triple<Int, Double, Double> {
		val ab = doubleArrayOf(abs(d[0]), abs(d[1]), abs(d[2]))
		val axis = if (ab[0] >= ab[1] && ab[0] >= ab[2]) 0 else if (ab[1] >= ab[2]) 1 else 2
		val f = 2 * axis + if (d[axis] < 0) 1 else 0
		val t = 1.0 / ab[axis]
		return Triple(f, (d[(axis + 1) % 3] * t + 1.0) / 2.0, (d[(axis + 2) % 3] * t + 1.0) / 2.0)
	}

	private fun key(f: Int, ia: Int, ib: Int) = (f.toLong() shl 40) or (ia.toLong() shl 20) or ib.toLong()

	@Test
	fun wavefront() {
		assumeTrue(System.getenv("WAVEFRONT") != null, "prototype: WAVEFRONT=1 to run")
		val field = FieldSet(listOf(SourceInstance(KerrHole, doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(m, 0.0, 0.0, spin * m)))) { FieldCompiler.compile(it) }
		val light = LightPath(field, rtol = 1e-10, atol = 1e-12)
		val rays = ConcurrentHashMap<Long, Ray>()

		// One ray: traced back from the camera, resampled every ds of path, stopped once well past reach and leaving.
		fun sampleRay(d: DoubleArray): Ray {
			// (On a block past the photon orbit: the tube must reach every point the light passes before it's lost.)
			val path = light.trace(LightPath.Trace(camera.copyOf(), d, arriving = true), 3.0 * reach, maxSegment = 0.1, maxSteps = 50_000, pastDoom = 1.0)
			val out = ArrayList<Float>()
			val a = DoubleArray(3)
			val b = DoubleArray(3)
			path.point(0, a)
			var walked = 0.0
			var next = 0.0
			var lastRho = 0.0
			loop@ for (i in 1 until path.size) {
				path.point(i, b)
				val len = sqrt((0..2).sumOf { (b[it] - a[it]) * (b[it] - a[it]) })
				while (next <= walked + len) {
					val t = if (len > 0) (next - walked) / len else 0.0
					val p = DoubleArray(3) { a[it] + (b[it] - a[it]) * t }
					val rho = sqrt((0..2).sumOf { (p[it] - camera[it]) * (p[it] - camera[it]) })
					if (rho > reach + 3.0 && rho > lastRho) break@loop
					lastRho = rho
					// (Stored as the deflection from the straight line.)
					for (k in 0..2) out += (p[k] - camera[k] - next * d[k]).toFloat()
					next += ds
				}
				walked += len
				System.arraycopy(b, 0, a, 0, 3)
			}
			return Ray(out.toFloatArray(), out.size / 3, path.end != LightPath.End.LENGTH && lastRho <= reach + 3.0, path.winding.maxOrNull() ?: 0.0)
		}
		fun trace(f: Int, ia: Int, ib: Int): Ray {
			val a = ia.toDouble() / unit
			val b = ib.toDouble() / unit
			val d = direction(f, a, b)
			val ray = sampleRay(d)
			if (!hermite) return ray
			// (Its derivatives by launch, by central differences of neighbours a hair away: the Jacobi fields' stand-in.)
			val e = 1e-5
			fun derivative(da: Double, db: Double): FloatArray {
				val plusD = direction(f, a + da, b + db)
				val minusD = direction(f, a - da, b - db)
				val plus = sampleRay(plusD)
				val minus = sampleRay(minusD)
				val n = minOf(ray.count, plus.count, minus.count)
				return FloatArray(3 * ray.count) { i ->
					val j = i / 3; val k = i % 3
					if (j >= n) 0f
					else {
						// (The deflection's own derivative: each neighbour's position less this ray's straight line.)
						val xp = plus.samples[i] + j * ds * plusD[k]
						val xm = minus.samples[i] + j * ds * minusD[k]
						(((xp - xm) / (2 * e)) - j * ds * (plusD[k] - minusD[k]) / (2 * e)).toFloat()
					}
				}
			}
			ray.da = derivative(e, 0.0)
			ray.db = derivative(0.0, e)
			return ray
		}
		fun ensure(keys: Collection<IntArray>) {
			keys.filter { !rays.containsKey(key(it[0], it[1], it[2])) }.distinctBy { key(it[0], it[1], it[2]) }
				.parallelStream().forEach { rays[key(it[0], it[1], it[2])] = trace(it[0], it[1], it[2]) }
		}
		fun ray(f: Int, ia: Int, ib: Int) = rays.getValue(key(f, ia, ib))
		fun position(f: Int, ia: Int, ib: Int, j: Int, out: DoubleArray): DoubleArray {
			val r = ray(f, ia, ib)
			val d = direction(f, ia.toDouble() / unit, ib.toDouble() / unit)
			for (k in 0..2) out[k] = camera[k] + j * ds * d[k] + r.samples[3 * j + k]
			return out
		}

		// A cell (face, ia, ib, size): how far (px of launch) its centre and edge midpoints miss its corners' prediction.
		fun cellError(f: Int, ia: Int, ib: Int, s: Int): Double {
			val h = s / 2
			val at = arrayOf(intArrayOf(ia, ib), intArrayOf(ia + s, ib), intArrayOf(ia, ib + s), intArrayOf(ia + s, ib + s),
				intArrayOf(ia + h, ib + h), intArrayOf(ia + h, ib), intArrayOf(ia + s, ib + h), intArrayOf(ia + h, ib + s), intArrayOf(ia, ib + h))
			val rs = at.map { ray(f, it[0], it[1]) }
			val anyCaptured = rs.any { it.captured }
			if (anyCaptured && !rs.all { it.captured }) return Double.POSITIVE_INFINITY
			val n = rs.minOf { it.count }
			// (The miss at each check point as a fraction of the cell, its corners' weights: centre, then the edges.)
			val checks = arrayOf(doubleArrayOf(0.5, 0.5), doubleArrayOf(0.5, 0.0), doubleArrayOf(1.0, 0.5), doubleArrayOf(0.5, 1.0), doubleArrayOf(0.0, 0.5))
			val a0 = ia.toDouble() / unit
			val b0 = ib.toDouble() / unit
			val size = s.toDouble() / unit
			val angA = acos(dot(direction(f, a0, b0 + size / 2), direction(f, a0 + size, b0 + size / 2)).coerceIn(-1.0, 1.0))
			val angB = acos(dot(direction(f, a0 + size / 2, b0), direction(f, a0 + size / 2, b0 + size)).coerceIn(-1.0, 1.0))
			var worst = 0.0
			val dCentre = direction(f, a0 + size / 2, b0 + size / 2)
			for (j in 1 until n) {
				val sj = j * ds
				val rho = sqrt((0..2).sumOf { k -> (sj * dCentre[k] + rs[4].samples[3 * j + k]).let { it * it } })
				if (rho > reach || rho < 0.5) continue
				// (Inside the photon sphere the light's falling in (captured rays stall at the horizon at lengths of their
				// own): what's there is barely seen. Judged outside it.)
				// (The field's own test: inside the innermost photon orbit heading in, at any spin.)
				val here = DoubleArray(3) { k -> camera[k] + sj * dCentre[k] + rs[4].samples[3 * j + k] }
				val heading = DoubleArray(3) { k -> ds * dCentre[k] + rs[4].samples[3 * (j + 1).coerceAtMost(n - 1) + k] - rs[4].samples[3 * j + k] }
				if (j + 1 >= n || field.doomed(here, heading)) continue
				fun dev(r: Int, k: Int) = rs[r].samples[3 * j + k].toDouble()
				// The cell's Jacobian (straight part exact, deflection by its corners), per unit of cell.
				val ja = DoubleArray(3) { k -> sj * (direction(f, a0 + size, b0 + size / 2)[k] - direction(f, a0, b0 + size / 2)[k]) + 0.5 * (dev(1, k) - dev(0, k) + dev(3, k) - dev(2, k)) }
				val jb = DoubleArray(3) { k -> sj * (direction(f, a0 + size / 2, b0 + size)[k] - direction(f, a0 + size / 2, b0)[k]) + 0.5 * (dev(2, k) - dev(0, k) + dev(3, k) - dev(1, k)) }
				val aa = dot(ja, ja); val ab = dot(ja, jb); val bb = dot(jb, jb)
				val det = aa * bb - ab * ab
				if (!(det > 1e-30)) return Double.POSITIVE_INFINITY
				// (At a caustic (the axis behind the hole, where each ring of launches focuses) the tube pinches: no cell's
				// small enough there, and the image is stretched along the pinch. Skipped where it stretches > [pinch].)
				val tr = aa + bb
				val lmin = 0.5 * (tr - sqrt((tr * tr - 4 * det).coerceAtLeast(0.0)))
				val lmax = tr - lmin
				if (lmax > pinch * pinch * lmin) continue
				for ((c, w) in checks.withIndex()) {
					val u = w[0]; val v = w[1]
					val pw = patch(u, v)
					val miss = DoubleArray(3) { k ->
						var predicted = 0.0
						for (q in 0..3) {
							predicted += pw[0][q] * dev(q, k)
							if (hermite) predicted += size * (pw[1][q] * rs[q].da!![3 * j + k] + pw[2][q] * rs[q].db!![3 * j + k])
						}
						dev(4 + c, k) - predicted
					}
					val ma = dot(ja, miss); val mb = dot(jb, miss)
					val du = (bb * ma - ab * mb) / det
					val dv = (aa * mb - ab * ma) / det
					worst = maxOf(worst, sqrt(du * du * angA * angA + dv * dv * angB * angB) / pixel)
				}
			}
			return worst
		}

		// Refinement, a wave of cells at a time (their new rays traced in parallel).
		val started = System.nanoTime()
		val leaves = ArrayList<IntArray>()
		var wave = ArrayList<IntArray>()
		val s0 = unit shr base
		for (f in 0 until 6) for (x in 0 until (1 shl base)) for (y in 0 until (1 shl base)) wave += intArrayOf(f, x * s0, y * s0, s0)
		var unresolved = 0
		val whereUnresolved = java.util.TreeMap<String, Int>()
		while (wave.isNotEmpty()) {
			val need = ArrayList<IntArray>()
			for (c in wave) {
				val (f, ia, ib, s) = c
				val h = s / 2
				for (p in arrayOf(intArrayOf(ia, ib), intArrayOf(ia + s, ib), intArrayOf(ia, ib + s), intArrayOf(ia + s, ib + s),
					intArrayOf(ia + h, ib + h), intArrayOf(ia + h, ib), intArrayOf(ia + s, ib + h), intArrayOf(ia + h, ib + s), intArrayOf(ia, ib + h)))
					need += intArrayOf(f, p[0], p[1])
			}
			ensure(need)
			val next = ArrayList<IntArray>()
			for (c in wave) {
				val (f, ia, ib, s) = c
				val level = Integer.numberOfTrailingZeros(unit) - Integer.numberOfTrailingZeros(s)
				val error = cellError(f, ia, ib, s)
				// (The shadow's edge (some corners fall in, some don't) may go deeper: order 1's thin ring is there.)
				// (And so may cells whose light winds past π: order 1's ring.)
				val wound = error > tolerance && level < edgeDeepest && error != Double.POSITIVE_INFINITY && run {
					val h = s / 2
					arrayOf(intArrayOf(ia, ib), intArrayOf(ia + s, ib), intArrayOf(ia, ib + s), intArrayOf(ia + s, ib + s), intArrayOf(ia + h, ib + h))
						.any { ray(f, it[0], it[1]).let { r -> !r.captured && r.winding > PI && r.winding < ringMost } }
				}
				if (error > tolerance && (level < deepest || wound || (error == Double.POSITIVE_INFINITY && level < edgeDeepest))) {
					val h = s / 2
					next += intArrayOf(f, ia, ib, h); next += intArrayOf(f, ia + h, ib, h)
					next += intArrayOf(f, ia, ib + h, h); next += intArrayOf(f, ia + h, ib + h, h)
				} else {
					if (error > tolerance) {
						unresolved++
						// (Where: the cell's centre launch's angle from the hole, why (shadow edge / degenerate / miss), the miss.)
						val dc = direction(f, (ia + s / 2).toDouble() / unit, (ib + s / 2).toDouble() / unit)
						val off = acos(dot(dc, doubleArrayOf(-camera[0], -camera[1], -camera[2])) / sqrt(dot(camera, camera)))
						val why = if (error == Double.POSITIVE_INFINITY) "inf" else if (error > 10 * tolerance) "big" else "near"
						val bin = "%s off %.2f".format(why, (off / 0.05).toInt() * 0.05)
						whereUnresolved[bin] = (whereUnresolved[bin] ?: 0) + 1
					}
					leaves += c
				}
			}
			wave = next
		}
		val buildMillis = (System.nanoTime() - started) / 1e6
		val samples = rays.values.sumOf { it.count.toLong() }
		val levels = leaves.groupingBy { Integer.numberOfTrailingZeros(unit) - Integer.numberOfTrailingZeros(it[3]) }.eachCount().toSortedMap()
		println("Wavefront, spin $spin, tolerance $tolerance px, deepest $deepest (edge $edgeDeepest): ${rays.size} rays (${samples / 1000}k samples), ${leaves.size} cells ${levels}, unresolved (deepest, still over) $unresolved; build ${"%.0f".format(buildMillis)} ms (CPU, ${Runtime.getRuntime().availableProcessors()} threads)")

		println("  unresolved by (kind, launch angle off the hole): $whereUnresolved")
		// The leaves by face, in a coarse bucket grid of launch coordinates, for finding the cells near a launch.
		val bucketLevel = 6
		val buckets = HashMap<Long, MutableList<IntArray>>()
		val bs = unit shr bucketLevel
		for (c in leaves) {
			val (f, ia, ib, s) = c
			for (x in ia / bs..(ia + s - 1) / bs) for (y in ib / bs..(ib + s - 1) / bs) buckets.getOrPut(key(f, x, y)) { ArrayList() } += c
		}

		// A point's images near a launch: the cells round it whose tubes hold the point, each's launch by Newton.
		// A ray's deflection between its samples j and j + 1: Catmull–Rom through its neighbours where it has them (light by
		// a spinning horizon spirals: the chord's off by pixels), else straight.
		fun alongOf(r: Ray, values: FloatArray, j: Int, w: Double, k: Int): Double {
			val p1 = values[3 * j + k].toDouble()
			val p2 = values[3 * (j + 1) + k].toDouble()
			if (!curved || j < 1 || j + 2 >= r.count) return p1 + (p2 - p1) * w
			val p0 = values[3 * (j - 1) + k].toDouble()
			val p3 = values[3 * (j + 2) + k].toDouble()
			val w2 = w * w
			val w3 = w2 * w
			return 0.5 * (2 * p1 + (-p0 + p2) * w + (2 * p0 - 5 * p1 + 4 * p2 - p3) * w2 + (-p0 + 3 * p1 - 3 * p2 + p3) * w3)
		}
		fun along(r: Ray, j: Int, w: Double, k: Int): Double = alongOf(r, r.samples, j, w, k)
		fun solveIn(c: IntArray, corners: Array<Ray>, triangle: IntArray?, j: Int, x: DoubleArray): DoubleArray? {
			val (f, ia, ib, s) = c
			val a0 = ia.toDouble() / unit
			val b0 = ib.toDouble() / unit
			val size = s.toDouble() / unit
			val uvs = arrayOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(1.0, 0.0), doubleArrayOf(0.0, 1.0), doubleArrayOf(1.0, 1.0))
			// The corners' weights at (u, v): bilinear in the quad, barycentric in a triangle (which may be negative: outside).
			fun weights(u: Double, v: Double): DoubleArray {
				if (triangle == null) return doubleArrayOf((1 - u) * (1 - v), u * (1 - v), (1 - u) * v, u * v)
				val p = uvs[triangle[0]]; val q = uvs[triangle[1]]; val r = uvs[triangle[2]]
				val det = (q[0] - p[0]) * (r[1] - p[1]) - (r[0] - p[0]) * (q[1] - p[1])
				val l1 = ((u - p[0]) * (r[1] - p[1]) - (r[0] - p[0]) * (v - p[1])) / det
				val l2 = ((q[0] - p[0]) * (v - p[1]) - (u - p[0]) * (q[1] - p[1])) / det
				val out = DoubleArray(4)
				out[triangle[0]] = 1 - l1 - l2; out[triangle[1]] = l1; out[triangle[2]] = l2
				return out
			}
			fun map(u: Double, v: Double, w: Double): DoubleArray {
				val d = direction(f, a0 + u * size, b0 + v * size)
				val sw = (j + w) * ds
				val ws = weights(u, v)
				return DoubleArray(3) { k ->
					var dev = 0.0
					if (triangle == null && hermite) {
						val pw = patch(u, v)
						for (q in 0..3) dev += pw[0][q] * along(corners[q], j, w, k) + size * (pw[1][q] * alongOf(corners[q], corners[q].da!!, j, w, k) + pw[2][q] * alongOf(corners[q], corners[q].db!!, j, w, k))
					} else for (q in 0..3) if (ws[q] != 0.0) dev += ws[q] * along(corners[q], j, w, k)
					camera[k] + sw * d[k] + dev
				}
			}
			var u = if (triangle == null) 0.5 else triangle.sumOf { uvs[it][0] } / 3
			var v = if (triangle == null) 0.5 else triangle.sumOf { uvs[it][1] } / 3
			var w = 0.5
			for (iteration in 0 until 12) {
				val p = map(u, v, w)
				val r = DoubleArray(3) { x[it] - p[it] }
				if (sqrt(dot(r, r)) < 1e-9) break
				val e = 1e-6
				val cu = map(u + e, v, w).let { q -> DoubleArray(3) { (q[it] - p[it]) / e } }
				val cv = map(u, v + e, w).let { q -> DoubleArray(3) { (q[it] - p[it]) / e } }
				val cw = map(u, v, w + e).let { q -> DoubleArray(3) { (q[it] - p[it]) / e } }
				val det = dot(cu, cross(cv, cw))
				if (abs(det) < 1e-30) return null
				u += dot(r, cross(cv, cw)) / det
				v += dot(cu, cross(r, cw)) / det
				w += dot(cu, cross(cv, r)) / det
				if (abs(u) > 3 || abs(v) > 3 || abs(w) > 3) return null
			}
			val slack = 1e-3
			if (u < -slack || u > 1 + slack || v < -slack || v > 1 + slack || w < -slack || w > 1 + slack) return null
			if (triangle != null && weights(u, v).withIndex().any { (q, l) -> q in triangle && l < -slack }) return null
			return direction(f, a0 + u * size, b0 + v * size)
		}

		fun solve(c: IntArray, j: Int, x: DoubleArray): DoubleArray? {
			val (f, ia, ib, s) = c
			val corners = arrayOf(ray(f, ia, ib), ray(f, ia + s, ib), ray(f, ia, ib + s), ray(f, ia + s, ib + s))
			val alive = corners.map { it.count > j + 1 }
			// (First, cheaply: is the point anywhere near the tube's 8 (or 6) corners' box? Margin for its bulge.)
			run {
				val lo = DoubleArray(3) { Double.POSITIVE_INFINITY }
				val hi = DoubleArray(3) { Double.NEGATIVE_INFINITY }
				val q = DoubleArray(3)
				val corner = arrayOf(intArrayOf(ia, ib), intArrayOf(ia + s, ib), intArrayOf(ia, ib + s), intArrayOf(ia + s, ib + s))
				for (r in 0..3) if (alive[r]) for (jj in j..j + 1) {
					position(f, corner[r][0], corner[r][1], jj, q)
					for (k in 0..2) { lo[k] = minOf(lo[k], q[k]); hi[k] = maxOf(hi[k], q[k]) }
				}
				val margin = 0.25 * sqrt((0..2).sumOf { (hi[it] - lo[it]).let { d -> d * d } }) + 1e-6
				for (k in 0..2) if (x[k] < lo[k] - margin || x[k] > hi[k] + margin) return null
			}
			if (alive.all { it }) return solveIn(c, corners, null, j, x)
			// (Where a corner's fallen in (the shadow's edge): the triangles of the three that haven't.)
			if (alive.count { it } < 3) return null
			for (t in arrayOf(intArrayOf(0, 1, 2), intArrayOf(1, 3, 2), intArrayOf(0, 1, 3), intArrayOf(0, 3, 2)))
				if (t.all { alive[it] }) solveIn(c, corners, t, j, x)?.let { return it }
			return null
		}
		val truth = LightPath(field, rtol = 1e-9, atol = 1e-11)
		val axis = doubleArrayOf(-camera[0], -camera[1], -camera[2]).let { v -> val l = sqrt(dot(v, v)); DoubleArray(3) { v[it] / l } }
		val e1 = cross(axis, doubleArrayOf(0.0, 0.0, 1.0)).let { v -> val l = sqrt(dot(v, v)); DoubleArray(3) { v[it] / l } }
		val e2 = cross(axis, e1)
		val errors = Array(3) { ArrayList<Double>() }
		val misses = IntArray(3)
		val missNotes = ArrayList<String>()
		val edgeMisses = IntArray(3)
		val byHole = java.util.TreeMap<String, ArrayList<Double>>()
		val byLaunch = java.util.TreeMap<String, ArrayList<Double>>()
		val worst = ArrayList<String>()
		val random = java.util.Random(4)
		val launches = List(1500) { n -> (if (n < 1100) 0.45 * random.nextDouble() else PI * random.nextDouble()) to 2.0 * PI * random.nextDouble() }
		val lock = Any()
		val evalStarted = System.nanoTime()
		(0 until 1500).toList().parallelStream().forEach { n ->
			val (a, b) = launches[n]
			val point = DoubleArray(3)
			val prev = DoubleArray(3)
			val d = DoubleArray(3) { k -> cos(a) * axis[k] + sin(a) * (cos(b) * e1[k] + sin(b) * e2[k]) }
			val (f, fa, fb) = faceOf(d)
			val window = 0.01
			val candidates = LinkedHashSet<IntArray>()
			for (x in ((fa - window).coerceIn(0.0, 1.0) * unit).toInt() / bs..((fa + window).coerceIn(0.0, 1.0) * unit).toInt().coerceAtMost(unit - 1) / bs)
				for (y in ((fb - window).coerceIn(0.0, 1.0) * unit).toInt() / bs..((fb + window).coerceIn(0.0, 1.0) * unit).toInt().coerceAtMost(unit - 1) / bs)
					buckets[key(f, x, y)]?.let { list -> for (c in list) {
						val lo = c[1].toDouble() / unit; val hi = (c[1] + c[3]).toDouble() / unit
						val lo2 = c[2].toDouble() / unit; val hi2 = (c[2] + c[3]).toDouble() / unit
						if (hi >= fa - window && lo <= fa + window && hi2 >= fb - window && lo2 <= fb + window) candidates += c
					} }
			val path = truth.trace(LightPath.Trace(camera.copyOf(), d, arriving = true), 3.0 * reach, maxSegment = 0.25)
			var swept = 0.0
			var walked = 0.0
			path.point(0, prev)
			for (p in 1 until path.size) {
				path.point(p, point)
				val lf = sqrt(dot(prev, prev))
				val lt = sqrt(dot(point, point))
				swept += acos((dot(prev, point) / (lf * lt)).coerceIn(-1.0, 1.0))
				walked += sqrt((0..2).sumOf { (point[it] - prev[it]) * (point[it] - prev[it]) })
				System.arraycopy(point, 0, prev, 0, 3)
				val order = (swept / PI).toInt()
				if (order > 2) break
				val rho = sqrt((0..2).sumOf { (point[it] - camera[it]) * (point[it] - camera[it]) })
				if (rho < 1.0 || rho > reach - 2.0 || p % 3 != 0) continue
				// (Fronts near the truth's own path length: neighbours' lengths differ by little more than the cell.)
				val j0 = (walked / ds).toInt()
				var best = Double.POSITIVE_INFINITY
				for (c in candidates) for (j in maxOf(0, j0 - 6)..j0 + 6) {
					val got = solve(c, j, point) ?: continue
					best = minOf(best, acos(dot(got, d).coerceIn(-1.0, 1.0)) / pixel)
				}
				// (A miss by a cell some of whose corners fall in (the shadow's edge, where the tubes end) counted apart.)
				val edge = !best.isFinite() && candidates.any { c ->
					val corners = arrayOf(ray(c[0], c[1], c[2]), ray(c[0], c[1] + c[3], c[2]), ray(c[0], c[1], c[2] + c[3]), ray(c[0], c[1] + c[3], c[2] + c[3]))
					corners.any { it.captured } && corners.any { it.count <= j0 + 6 }
				}
				synchronized(lock) {
				if (edge) edgeMisses[order]++
				else if (best.isFinite()) {
					errors[order] += best
					if (order == 0) {
						val hb = "hole<${listOf(4, 6, 10, 20, 40, 100).first { lt < it }}"
						val ab = "off<${"%.2f".format(listOf(0.1, 0.2, 0.3, 0.4, 0.5, 1.0, 4.0).first { a < it })}"
						byHole.getOrPut(hb) { ArrayList() } += best
						byLaunch.getOrPut(ab) { ArrayList() } += best
						if (best > 5.0 && worst.size < 8) worst += "%.1f px at %.1f from camera, %.2f from hole (z %.2f), launch %.3f rad off the hole, azimuth %.2f, %d candidates".format(best, rho, lt, point[2], a, b, candidates.size)
					}
				} else {
					misses[order]++
					if (missNotes.size < 12 && (n + p) % 8 == 0) missNotes += "order $order at ${"%.1f".format(rho)} from the camera, ${"%.2f".format(lt)} from the hole, launch ${"%.3f".format(a)} rad off the hole, ${candidates.size} candidate cells"
				}
				}
			}
		}
		println("  scored in ${"%.0f".format((System.nanoTime() - evalStarted) / 1e6)} ms (parallel)")
		fun med(l: List<Double>) = l.sorted().let { "%.2f/%.2f (%d)".format(it[it.size / 2], it[(it.size * 9) / 10], it.size) }
		println("  order 0 median/90% by distance from the hole: " + byHole.entries.joinToString { "${it.key}: ${med(it.value)}" })
		println("  order 0 median/90% by launch angle off the hole: " + byLaunch.entries.joinToString { "${it.key}: ${med(it.value)}" })
		worst.forEach { println("    worst: $it") }
		for (order in 0..2) {
			val e = errors[order].sorted()
			fun q(p: Double) = e.getOrNull(((e.size - 1) * p).toInt())?.let { "%.3f".format(it) } ?: "-"
			if (order == 2) missNotes.forEach { println("    miss: $it") }
			println("  order $order: ${e.size} points, launch error (px) median ${q(0.5)}, 90% ${q(0.9)}, 99% ${q(0.99)}, max ${q(1.0)}; over 1 px ${e.count { it > 1.0 }}; no image found ${misses[order]} (and ${edgeMisses[order]} by the shadow's edge, where tubes end)")
		}
	}

	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
	private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
	private operator fun IntArray.component5() = this[4]
}
