package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.spacetime.CompiledFieldTypes
import net.kernelpanicsoft.astronautics.physics.compile.FieldSet
import net.kernelpanicsoft.astronautics.physics.integrate.LightPath
import net.kernelpanicsoft.astronautics.spacetime.FieldSource
import net.kernelpanicsoft.astronautics.spacetime.FieldSourceInstances
import org.joml.Quaternionfc
import org.joml.Vector3dc
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * The lens's ground truth for tests, on the registered field types: where the camera sees a point, by physics-core's
 * light integrator (LightPath, light followed back from the camera) through the scene's own sources as their compiled
 * types, in view space (every type is written with vectors: no other frame needed). Gauss-Newton on where light seen
 * along a direction lands at the point's distance, from each seed; every distinct image it converges to.
 */
class LightTruth(sources: List<FieldSource<*>>, eye: Vector3dc, worldToView: Quaternionfc) {
	private val light = LightPath(FieldSet(FieldSet.ordered(FieldSourceInstances.inView(sources, eye, worldToView),
		CompiledFieldTypes.all().map { it.second.type }), CompiledFieldTypes::of), rtol = 1e-8, atol = 1e-10)

	private fun normalize(v: DoubleArray): DoubleArray {
		val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
		return DoubleArray(3) { v[it] / l }
	}

	private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
	private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

	/** The light seen along view direction [d] (unit), followed back from the camera up to [length] blocks. */
	fun path(d: DoubleArray, length: Double): LightPath.Path =
		light.trace(LightPath.Trace(doubleArrayOf(0.0, 0.0, 0.0), d, arriving = true), length, maxSegment = 0.05)

	/** Where the light seen along view direction [d] (unit) first gets [r] from the camera; null if it doesn't. */
	private fun reach(d: DoubleArray, r: Double): DoubleArray? {
		val path = light.trace(LightPath.Trace(doubleArrayOf(0.0, 0.0, 0.0), d, arriving = true), 4.0 * r + 20.0, maxSegment = 0.05)
		val a = DoubleArray(3)
		val b = DoubleArray(3)
		for (i in 1 until path.size) {
			path.point(i, b)
			if (dot(b, b) < r * r) continue
			path.point(i - 1, a)
			val u = normalize(DoubleArray(3) { b[it] - a[it] })
			val bb = dot(a, u)
			val t = -bb + sqrt((bb * bb - (dot(a, a) - r * r)).coerceAtLeast(0.0))
			return DoubleArray(3) { a[it] + u[it] * t }
		}
		return null
	}

	/** From seed direction [seed]: the direction whose light lands within [tolerance] of [p], or null. */
	private fun solve(p: DoubleArray, seed: DoubleArray, tolerance: Double): DoubleArray? {
		val r = sqrt(dot(p, p))
		var d = normalize(seed)
		val h = 1e-5
		for (iteration in 0 until 12) {
			val e1 = normalize(cross(d, if (kotlin.math.abs(d[2]) < 0.9) doubleArrayOf(0.0, 0.0, 1.0) else doubleArrayOf(1.0, 0.0, 0.0)))
			val e2 = cross(d, e1)
			val at = reach(d, r) ?: return null
			val res = DoubleArray(3) { at[it] - p[it] }
			if (sqrt(dot(res, res)) < tolerance) return d
			val ax = reach(normalize(DoubleArray(3) { d[it] + e1[it] * h }), r) ?: return null
			val ay = reach(normalize(DoubleArray(3) { d[it] + e2[it] * h }), r) ?: return null
			val ja = DoubleArray(3) { (ax[it] - at[it]) / h }
			val jb = DoubleArray(3) { (ay[it] - at[it]) / h }
			val aa = dot(ja, ja)
			val ab = dot(ja, jb)
			val bb = dot(jb, jb)
			val det = aa * bb - ab * ab
			if (kotlin.math.abs(det) < 1e-24) return null
			val ra = -dot(ja, res)
			val rb = -dot(jb, res)
			val da = ((bb * ra - ab * rb) / det).coerceIn(-0.1, 0.1)
			val db = ((aa * rb - ab * ra) / det).coerceIn(-0.1, 0.1)
			d = normalize(DoubleArray(3) { d[it] + e1[it] * da + e2[it] * db })
		}
		return null
	}

	/**
	 * The image of view-space point [point] reached from the one view direction [seed] (unit view direction), or null.
	 * [pixelAngle] sets the tolerance (a tenth of a pixel at the point's distance). Independent of every other: callers
	 * may solve many at once (LensGateTest does, a point and seed a task).
	 */
	fun image(point: FloatArray, seed: FloatArray, pixelAngle: Double): FloatArray? {
		val p = DoubleArray(3) { point[it].toDouble() }
		val r = sqrt(dot(p, p))
		val d = solve(p, normalize(DoubleArray(3) { seed[it].toDouble() }), 0.1 * pixelAngle * r) ?: return null
		return floatArrayOf(d[0].toFloat(), d[1].toFloat(), d[2].toFloat())
	}

	/**
	 * Every image of view-space point [point] reached from [seeds] (view directions; the straight one always tried):
	 * unit view directions, those within [distinct] radians of one found dropped; a seed within [skipNear] of one found
	 * isn't solved again. [pixelAngle] sets the tolerance (a tenth of a pixel at the point's distance).
	 */
	fun images(point: FloatArray, seeds: List<FloatArray>, pixelAngle: Double, distinct: Double = 1e-3, skipNear: Double = 0.0): List<FloatArray> {
		val p = DoubleArray(3) { point[it].toDouble() }
		val r = sqrt(dot(p, p))
		val found = ArrayList<DoubleArray>()
		for (seed in listOf(point) + seeds) {
			val s = normalize(DoubleArray(3) { seed[it].toDouble() })
			if (skipNear > 0.0 && found.any { f -> acos(dot(f, s).coerceIn(-1.0, 1.0)) < skipNear }) continue
			val d = solve(p, s, 0.1 * pixelAngle * r) ?: continue
			if (found.none { f -> acos(dot(f, d).coerceIn(-1.0, 1.0)) < distinct }) found += d
		}
		return found.map { floatArrayOf(it[0].toFloat(), it[1].toFloat(), it[2].toFloat()) }
	}
}
