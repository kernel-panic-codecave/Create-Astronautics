package net.kernelpanicsoft.relativity.physics

import net.kernelpanicsoft.relativity.physics.geodesic.HamiltonianRay
import net.kernelpanicsoft.relativity.physics.geodesic.NullRay
import net.kernelpanicsoft.relativity.physics.lens.SchwarzschildLens
import net.kernelpanicsoft.relativity.physics.spacetime.field.ComposedSpacetime
import net.kernelpanicsoft.relativity.physics.spacetime.field.KerrSource
import net.kernelpanicsoft.relativity.physics.spacetime.field.MetricSource
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test

/**
 * Where camera rays to the sky end up, several holes' bends added up against the light followed through all of them
 * (physics-core's tracer): each hole's exact bend alone (the same tracer through it alone, so frames agree) superposed,
 * and first-order weak-field bends superposed. Measures how close to a hole superposition stops being good to a pixel: how big the
 * 4D table's strong-field region must be. Errors in pixels of a 2256-px-wide screen at 70 degrees. Prints, asserts
 * nothing.
 */
class SkySuperpositionTest {
	private val pixel = Math.toRadians(70.0) / 2256.0

	private class Hole(val c: DoubleArray, val rs: Double)

	private fun sub(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] - b[it] }
	private fun add(a: DoubleArray, b: DoubleArray) = DoubleArray(3) { a[it] + b[it] }
	private fun scale(a: DoubleArray, k: Double) = DoubleArray(3) { a[it] * k }
	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
	private fun norm(a: DoubleArray) = sqrt(dot(a, a))
	private fun unit(a: DoubleArray) = scale(a, 1.0 / norm(a))
	private fun angle(a: DoubleArray, b: DoubleArray) = acos((dot(a, b) / (norm(a) * norm(b))).coerceIn(-1.0, 1.0))

	/** Where light leaving the camera (origin) along unit [v] ends up heading, through [holes] together; null if captured. */
	private fun traced(holes: List<Hole>, v: DoubleArray): DoubleArray? {
		val ray = HamiltonianRay(ComposedSpacetime(holes.map { KerrSource(it.c[0], it.c[1], it.c[2], 0.5 * it.rs, 0.0) as MetricSource }), rtol = 1e-9, atol = 1e-11)
		val path = ray.trace(doubleArrayOf(0.0, 0.0, 0.0), v, 4000.0, maxSegment = 2.0)
		if (path.end == NullRay.End.CAPTURED) return null
		val p = path.points
		return unit(sub(p[p.size - 1], p[p.size - 2]))
	}

	/**
	 * Light leaving [from] along unit [v] followed through the holes one at a time, in the order the ray itself meets
	 * them (the hole whose closest approach comes next along its current line), each hole's exact pass (the tracer
	 * through it alone, from where the ray is until it's far past), the ray re-aimed after each. Where it ends heading;
	 * null if captured.
	 */
	private fun sequential(holes: List<Hole>, from: DoubleArray, v: DoubleArray): DoubleArray? {
		var o = from
		var d = v
		val done = HashSet<Int>()
		while (true) {
			var next = -1
			var best = Double.MAX_VALUE
			for ((i, h) in holes.withIndex()) {
				if (i in done) continue
				val along = dot(sub(h.c, o), d)
				if (along <= 0) continue
				if (along < best) {
					best = along
					next = i
				}
			}
			if (next < 0) return d
			done += next
			val h = holes[next]
			val ray = HamiltonianRay(ComposedSpacetime(listOf(KerrSource(h.c[0], h.c[1], h.c[2], 0.5 * h.rs, 0.0) as MetricSource)), rtol = 1e-9, atol = 1e-11)
			// (Far past it: twice as far beyond its centre as the ray started before it, at least 60 r_s.)
			val reach = 2.0 * norm(sub(h.c, o)) + 60.0 * h.rs
			val path = ray.trace(o, d, reach, maxSegment = 1.0)
			val p = path.points
			// (Handed on where the ray comes nearer another hole not yet passed than this one, in their r_s: there that
			// one's field takes over. Else to where the trace ends.)
			var end = p.size - 1
			for (q in 1 until p.size) {
				val own = norm(sub(p[q], h.c)) / h.rs
				if (holes.withIndex().any { (k, o2) -> k !in done && norm(sub(p[q], o2.c)) / o2.rs < own }) {
					end = q
					break
				}
			}
			if (end == p.size - 1 && path.end == NullRay.End.CAPTURED) return null
			o = p[end]
			d = unit(sub(p[end], p[end - 1]))
		}
	}

	/** One hole's exact bend of light leaving the camera along unit [v]: its escape direction minus [v]; null if captured. */
	private fun exactBend(hole: Hole, v: DoubleArray): DoubleArray? {
		val rc = norm(hole.c)
		val e1 = scale(hole.c, -1.0 / rc) // from the hole to the camera
		val cosPsi = (-dot(v, e1)).coerceIn(-1.0, 1.0) // ψ from the inward radial
		val psi = acos(cosPsi)
		val side = add(v, scale(e1, cosPsi))
		if (norm(side) < 1e-12) return if (cosPsi > 0) null else DoubleArray(3)
		val e2 = unit(side)
		val phi = SchwarzschildLens.escapeAngle(hole.rs / rc, psi)
		if (phi.isNaN()) return null
		return sub(add(scale(e1, cos(phi)), scale(e2, sin(phi))), v)
	}

	/** One hole's first-order bend of light leaving the camera along unit [v], out to infinity: (r_s / b)(1 + cos α) toward it. */
	private fun weakBend(hole: Hole, v: DoubleArray): DoubleArray {
		val along = dot(hole.c, v)
		val toLine = sub(scale(v, along), hole.c) // from the hole to the line's nearest point
		val b = norm(toLine)
		if (b < 1e-9) return DoubleArray(3)
		// (∫ b / r³ ds from the camera (s = -along) to ∞ = (1 + along / r_c) / b.)
		val k = hole.rs / b * (1.0 + along / norm(hole.c))
		return scale(unit(toLine), -k)
	}

	private fun run(label: String, holes: List<Hole>) {
		data class Row(val impact: Double, val exact: Double, val weak: Double, val sequential: Double)
		val rows = java.util.Collections.synchronizedList(ArrayList<Row>())
		var captured = 0
		val dirs = ArrayList<DoubleArray>()
		for (i in -40..40) for (j in -24..24) {
			val yaw = Math.toRadians(i * 1.5)
			val pitch = Math.toRadians(j * 2.0)
			dirs += doubleArrayOf(cos(pitch) * cos(yaw), sin(pitch), cos(pitch) * sin(yaw))
		}
		dirs.parallelStream().forEach { v ->
			val truth = traced(holes, v)
			if (truth == null) {
				synchronized(this) { captured += 1 }
				return@forEach
			}
			// (Each hole's exact bend by the same tracer, through it alone: so the frames agree, and only superposition differs.)
			val bends = holes.map { h -> traced(listOf(h), v)?.let { sub(it, v) } }
			if (bends.any { it == null }) return@forEach
			val exact = unit(bends.fold(v) { acc, b -> add(acc, b!!) })
			val weak = unit(holes.fold(v) { acc, h -> add(acc, weakBend(h, v)) })
			// The least impact of the straight ray on any hole, in that hole's r_s (only ahead of the camera).
			val impact = holes.minOf { h ->
				val along = dot(h.c, v)
				if (along < 0) norm(h.c) / h.rs else norm(sub(scale(v, along), h.c)) / h.rs
			}
			val seq = sequential(holes, doubleArrayOf(0.0, 0.0, 0.0), v)
			rows += Row(impact, angle(exact, truth) / pixel, angle(weak, truth) / pixel, if (seq == null) Double.NaN else angle(seq, truth) / pixel)
		}
		println("== $label: ${dirs.size} rays, $captured captured")
		val bins = listOf(0.0, 3.0, 5.0, 8.0, 12.0, 20.0, 35.0, 60.0, 1e9)
		for (k in 0 until bins.size - 1) {
			val inBin = rows.filter { it.impact >= bins[k] && it.impact < bins[k + 1] }
			if (inBin.isEmpty()) continue
			fun stats(f: (Row) -> Double): String {
				val s = inBin.map(f).sorted()
				return "median %.2f, 90%% %.2f, max %.1f".format(s[s.size / 2], s[s.size * 9 / 10], s.last())
			}
			println("  impact %5.1f..%-5.1f r_s: %4d rays; sequential passes: %s; exact superposed: %s; first order: %s".format(bins[k], bins[k + 1], inBin.size, stats { if (it.sequential.isNaN()) 1e9 else it.sequential }, stats { it.exact }, stats { it.weak }))
		}
	}

	@Test
	fun superposition() {
		// twoHoles' holes, seen from its side view, relative to the camera.
		val a = Hole(doubleArrayOf(15.0, 0.0, 0.0), 2.0)
		val b = Hole(doubleArrayOf(31.0, 0.0, -7.0), 1.5)
		run("lone hole", listOf(a))
		run("two holes", listOf(a, b))
	}
}
