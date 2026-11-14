package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.relativity.physics.lens.field.OrbitField
import net.kernelpanicsoft.relativity.physics.lens.field.V3
import org.joml.Quaternionfc
import org.joml.Vector3f
import kotlin.math.sqrt

/**
 * Where the camera sees a point by the lens's own model, the superposed orbit field (OrbitField, followed finely): the
 * truth LensReference.traceField draws its references by, so measured against it the lens's error is its own, not the
 * model's. As CpuLensReference: Gauss-Newton on where light seen along a direction gets the point's distance, from each
 * seed; every distinct image. [field] in game coordinates relative to the eye; [viewToGame] the camera's rotation.
 */
class OrbitFieldReference(private val field: OrbitField, private val viewToGame: Quaternionfc) {
	private fun toGame(v: FloatArray): V3 = viewToGame.transform(Vector3f(v[0], v[1], v[2])).let { V3(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }

	private fun toView(g: V3): FloatArray = viewToGame.transformInverse(Vector3f(g.x.toFloat(), g.y.toFloat(), g.z.toFloat())).let { floatArrayOf(it.x, it.y, it.z) }

	/** Where light seen along game direction [d] (unit) first gets [r] from the camera; null if it doesn't. */
	private fun reach(d: V3, r: Double): V3? {
		val traced = field.trace(V3.ZERO, d, reach = 4.0 * r + 20.0, record = true, recordEvery = 0.05)
		val p = traced.points
		for (i in 1 until p.size) {
			if (p[i].length < r) continue
			val a = p[i - 1]
			val u = (p[i] - a).normalized()
			val bb = a dot u
			val t = -bb + sqrt((bb * bb - ((a dot a) - r * r)).coerceAtLeast(0.0))
			return a + u * t
		}
		return null
	}

	private fun solve(p: V3, seed: V3, tolerance: Double): V3? {
		val r = p.length
		var d = seed.normalized()
		val h = 1e-5
		for (iteration in 0 until 14) {
			val e1 = (d cross (if (kotlin.math.abs(d.y) < 0.9) V3(0.0, 1.0, 0.0) else V3(1.0, 0.0, 0.0))).normalized()
			val e2 = d cross e1
			val at = reach(d, r) ?: return null
			val res = at - p
			if (res.length < tolerance) return d
			val ax = reach((d + e1 * h).normalized(), r) ?: return null
			val ay = reach((d + e2 * h).normalized(), r) ?: return null
			val ja = (ax - at) * (1.0 / h)
			val jb = (ay - at) * (1.0 / h)
			val aa = ja dot ja
			val ab = ja dot jb
			val bb = jb dot jb
			val det = aa * bb - ab * ab
			if (kotlin.math.abs(det) < 1e-24) return null
			val ra = -(ja dot res)
			val rb = -(jb dot res)
			d = (d + e1 * ((bb * ra - ab * rb) / det).coerceIn(-0.1, 0.1) + e2 * ((aa * rb - ab * ra) / det).coerceIn(-0.1, 0.1)).normalized()
		}
		return null
	}

	/** Every image of view-space point [point] from [seeds] (view directions; the straight one first), as CpuLensReference.images. */
	fun images(point: FloatArray, seeds: List<FloatArray>, pixelAngle: Double, distinct: Double = 1e-3): List<FloatArray> {
		val p = toGame(point)
		val found = ArrayList<V3>()
		for (seed in listOf(point) + seeds) {
			val d = solve(p, toGame(seed), 0.1 * pixelAngle * p.length) ?: continue
			if (found.none { f -> kotlin.math.acos((f dot d).coerceIn(-1.0, 1.0)) < distinct }) found += d
		}
		return found.map { toView(it) }
	}
}
