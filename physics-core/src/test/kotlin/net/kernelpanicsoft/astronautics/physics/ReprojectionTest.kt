package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.geodesic.HamiltonianRay
import net.kernelpanicsoft.astronautics.physics.geodesic.NullRay
import net.kernelpanicsoft.astronautics.physics.spacetime.field.ComposedSpacetime
import net.kernelpanicsoft.astronautics.physics.spacetime.field.KerrSource
import net.kernelpanicsoft.astronautics.physics.spacetime.field.MetricSource
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * How far a camera may move before its light table (rays from where it was) misplaces things, reused by reprojection:
 * the sky a pixel shows (the same direction's ray from the old camera) and where a point is seen (the old camera's
 * image of the point shifted back by the move), against the truth from the moved camera, both by physics-core's tracer
 * (standing in for an exact table). Errors in pixels of a 2256-px-wide screen at 70 degrees, by how close the line of
 * sight passes the nearest hole. Prints; asserts nothing.
 */
class ReprojectionTest {
	private val pixel = Math.toRadians(70.0) / 2256.0

	private class Hole(val c: DoubleArray, val rs: Double)

	private fun sub(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] - b[it] }
	private fun add(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] + b[it] }
	private fun scale(a: DoubleArray, k: Double) = DoubleArray(3) { a[it] * k }
	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
	private fun norm(a: DoubleArray) = sqrt(dot(a, a))
	private fun unit(a: DoubleArray) = scale(a, 1.0 / norm(a))
	private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
	private fun angle(a: DoubleArray, b: DoubleArray) = acos((dot(a, b) / (norm(a) * norm(b))).coerceIn(-1.0, 1.0))

	private fun tracer(holes: List<Hole>) = HamiltonianRay(ComposedSpacetime(holes.map { KerrSource(it.c[0], it.c[1], it.c[2], 0.5 * it.rs, 0.0) as MetricSource }), rtol = 1e-9, atol = 1e-11)

	/** Where light leaving [from] along unit [v] ends up heading; null if captured. */
	private fun escape(ray: HamiltonianRay, from: DoubleArray, v: DoubleArray): DoubleArray? {
		val path = ray.trace(from, v, 3000.0, maxSegment = 2.0)
		if (path.end == NullRay.End.CAPTURED) return null
		val p = path.points
		return unit(sub(p[p.size - 1], p[p.size - 2]))
	}

	/** Where light leaving [from] along unit [v] first gets [r] from [from]; null if it doesn't. */
	private fun reach(ray: HamiltonianRay, from: DoubleArray, v: DoubleArray, r: Double): DoubleArray? {
		val path = ray.trace(from, v, 4.0 * r + 40.0, maxSegment = 0.05)
		val pts = path.points
		for (i in 1 until pts.size) {
			val b = sub(pts[i], from)
			if (norm(b) < r) continue
			val a = sub(pts[i - 1], from)
			val u = unit(sub(b, a))
			val bb = dot(a, u)
			val t = -bb + sqrt((bb * bb - (dot(a, a) - r * r)).coerceAtLeast(0.0))
			return add(from, add(a, scale(u, t)))
		}
		return null
	}

	/** The direction [from] sees point [p] along, by Newton from [seed]; null if it doesn't converge. */
	private fun image(ray: HamiltonianRay, from: DoubleArray, p: DoubleArray, seed: DoubleArray): DoubleArray? {
		val r = norm(sub(p, from))
		var d = unit(seed)
		val h = 1e-5
		for (iteration in 0 until 14) {
			val e1 = unit(cross(d, if (kotlin.math.abs(d[2]) < 0.9) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0)))
			val e2 = cross(d, e1)
			val at = reach(ray, from, d, r) ?: return null
			val res = sub(at, p)
			if (norm(res) < 1e-4 * r) return d
			val ax = reach(ray, from, unit(add(d, scale(e1, h))), r) ?: return null
			val ay = reach(ray, from, unit(add(d, scale(e2, h))), r) ?: return null
			val ja = scale(sub(ax, at), 1.0 / h)
			val jb = scale(sub(ay, at), 1.0 / h)
			val aa = dot(ja, ja)
			val ab = dot(ja, jb)
			val bb = dot(jb, jb)
			val det = aa * bb - ab * ab
			if (kotlin.math.abs(det) < 1e-24) return null
			val ra = -dot(ja, res)
			val rb = -dot(jb, res)
			d = unit(add(d, add(scale(e1, ((bb * ra - ab * rb) / det).coerceIn(-0.1, 0.1)), scale(e2, ((aa * rb - ab * ra) / det).coerceIn(-0.1, 0.1)))))
		}
		return null
	}

	/** The least distance (in r_s) from any hole to the straight line of sight from [from] along [v] (ahead of it). */
	private fun impact(holes: List<Hole>, from: DoubleArray, v: DoubleArray) = holes.minOf { h ->
		val c = sub(h.c, from)
		val along = dot(c, v)
		(if (along < 0) norm(c) else norm(sub(scale(v, along), c))) / h.rs
	}

	private fun run(label: String, holes: List<Hole>) {
		val ray = tracer(holes)
		val camera = doubleArrayOf(0.0, 0.0, 0.0)
		val moves = listOf(0.05, 0.1, 0.25, 0.5, 1.0)
		val bins = listOf(0.0, 3.0, 5.0, 8.0, 15.0, 1e9)
		// Sky: a fan of directions round the holes.
		val dirs = ArrayList<DoubleArray>()
		for (i in -30..30 step 2) for (j in -18..18 step 2) {
			val yaw = Math.toRadians(i * 1.5)
			val pitch = Math.toRadians(j * 2.0)
			dirs += doubleArrayOf(cos(pitch) * cos(yaw), sin(pitch), cos(pitch) * sin(yaw))
		}
		// Points: a floor 6 blocks down round the holes, and points close round each hole.
		val points = ArrayList<DoubleArray>()
		for (x in 4..44 step 4) for (z in -16..16 step 4) points += doubleArrayOf(x.toDouble() + 0.5, -6.0, z.toDouble() + 0.5)
		val random = java.util.Random(3)
		for (h in holes) repeat(40) {
			val d = unit(doubleArrayOf(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()))
			points += add(h.c, scale(d, h.rs * (1.8 + random.nextDouble() * 5.0)))
		}
		println("== $label")
		// Two tables, extrapolated: built at c1 (back along the previous step, [earlier]) and at the camera; the camera
		// now moved on by delta. Each one's reprojected image, then 2 r2 - r1: the error's linear part cancels where the
		// camera keeps going the way it went.
		for ((name, axis, earlier) in listOf(
			Triple("on sideways", doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(0.0, 0.0, 1.0)),
			Triple("turned sideways after forwards", doubleArrayOf(0.0, 0.0, 1.0), doubleArrayOf(1.0, 0.0, 0.0)),
		)) {
			for (move in listOf(0.05, 0.1, 0.25, 0.5)) {
				val delta = scale(axis, move)
				val moved = add(camera, delta)
				val c1 = sub(camera, scale(earlier, move))
				data class Pair2(val impact: Double, val single: Double, val two: Double)
				val pts = points.parallelStream().map { p ->
					val t = tracer(holes)
					val straight = unit(sub(p, moved))
					val truth = image(t, moved, p, straight) ?: return@map null
					val r2 = image(t, camera, sub(p, sub(moved, camera)), truth) ?: return@map null
					val r1 = image(t, c1, sub(p, sub(moved, c1)), truth) ?: return@map null
					val two = unit(sub(scale(r2, 2.0), r1))
					Pair2(impact(holes, moved, straight), angle(truth, r2) / pixel, angle(truth, two) / pixel)
				}.toList().filterNotNull()
				val sky = dirs.parallelStream().map { v ->
					val t = tracer(holes)
					val now = escape(t, moved, v)
					val r2 = escape(t, camera, v)
					val r1 = escape(t, c1, v)
					if (now == null || r2 == null || r1 == null) null else Pair2(impact(holes, moved, v), angle(now, r2) / pixel, angle(now, unit(sub(scale(r2, 2.0), r1))) / pixel)
				}.toList().filterNotNull()
				fun summary(offs: List<Pair2>, f: (Pair2) -> Double): String = (0 until bins.size - 1).joinToString("; ") { k ->
					val q = offs.filter { it.impact >= bins[k] && it.impact < bins[k + 1] }.map(f).sorted()
					if (q.isEmpty()) "${bins[k].toInt()}+: -" else "%d+ r_s: med %.1f, 90%% %.1f".format(bins[k].toInt(), q[q.size / 2], q[q.size * 9 / 10])
				}
				println("  %s %.2f block: points, one table %s".format(name, move, summary(pts) { it.single }))
				println("  %s %.2f block: points, two tables %s".format(name, move, summary(pts) { it.two }))
				println("  %s %.2f block: sky, one table %s".format(name, move, summary(sky) { it.single }))
				println("  %s %.2f block: sky, two tables %s".format(name, move, summary(sky) { it.two }))
			}
		}
		if (System.getProperty("reprojection.single") == null) return
		for ((name, axis) in listOf("sideways" to doubleArrayOf(0.0, 0.0, 1.0), "forwards" to doubleArrayOf(1.0, 0.0, 0.0))) {
			for (move in moves) {
				val delta = scale(axis, move)
				val moved = add(camera, delta)
				data class Off(val impact: Double, val px: Double)
				val sky = dirs.parallelStream().map { v ->
					val old = escape(tracer(holes), camera, v)
					val now = escape(tracer(holes), moved, v)
					if (old == null || now == null) null else Off(impact(holes, moved, v), angle(old, now) / pixel)
				}.toList().filterNotNull()
				val pts = points.parallelStream().map { p ->
					val t = tracer(holes)
					val straight = unit(sub(p, moved))
					val truth = image(t, moved, p, straight) ?: return@map null
					val reprojected = image(t, camera, sub(p, delta), truth) ?: return@map null
					Off(impact(holes, moved, straight), angle(truth, reprojected) / pixel)
				}.toList().filterNotNull()
				fun summary(offs: List<Off>): String = (0 until bins.size - 1).joinToString("; ") { k ->
					val s = offs.filter { it.impact >= bins[k] && it.impact < bins[k + 1] }.map { it.px }.sorted()
					if (s.isEmpty()) "${bins[k].toInt()}+: -" else "%d+ r_s: med %.1f, 90%% %.1f".format(bins[k].toInt(), s[s.size / 2], s[s.size * 9 / 10])
				}
				println("  %s %.2f block: sky %s".format(name, move, summary(sky)))
				println("  %s %.2f block: points %s".format(name, move, summary(pts)))
			}
		}
		ray.hashCode()
	}

	@Test
	fun reprojection() {
		val a = Hole(doubleArrayOf(15.0, 0.0, 0.0), 2.0)
		val b = Hole(doubleArrayOf(31.0, 0.0, -7.0), 1.5)
		run("lone hole", listOf(a))
		run("two holes", listOf(a, b))
	}
}
