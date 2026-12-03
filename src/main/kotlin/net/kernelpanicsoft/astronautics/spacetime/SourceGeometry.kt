package net.kernelpanicsoft.astronautics.spacetime

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc

// Geometry the mod's own source kinds share (each kind in its source's file: Mass, WormholeMouth, WarpTube, WarpBubble,
// KrasnikovTube, BlackHole; AstronauticsSourceKinds registers them): their bounds, and the tubes' segments.

internal fun box(centre: Vector3dc, reach: Double): AABB =
	Vec3(centre.x(), centre.y(), centre.z()).let { AABB(it, it).inflate(reach) }

internal fun spineBox(spine: List<Vector3dc>, radius: Double): AABB =
	AABB(spine.minOf { it.x() }, spine.minOf { it.y() }, spine.minOf { it.z() }, spine.maxOf { it.x() }, spine.maxOf { it.y() }, spine.maxOf { it.z() })
		.inflate(2.0 * radius)

/** [position]'s distance from the polyline [spine] (its nearest point). */
fun polylineDistance(spine: List<Vector3dc>, position: Vector3dc): Double {
	var best = Double.MAX_VALUE
	for (k in 0 until spine.size - 1) {
		val a = spine[k]
		val d = Vector3d(spine[k + 1]).sub(a)
		val l2 = d.lengthSquared()
		val u = if (l2 > 0) (Vector3d(position).sub(a).dot(d) / l2).coerceIn(0.0, 1.0) else 0.0
		best = minOf(best, Vector3d(a).fma(u, d).distance(position))
	}
	return best
}

/**
 * How sharp a warp's wall is (physics-core's wall(): tanh(σ(d ± R)), σ this over its size): about an eighth of its
 * size thick, its pull on matter smooth. The lens's light through it is this wall's too (lens_core's lensWarpProfile).
 */
const val WALL_SHARPNESS = 8.0

/**
 * A polyline tube's segments: each its start (placed) and its parameters (span, the previous and next directions, its
 * start and end joints' plane normals, radius, sharpness [WALL_SHARPNESS] / radius, then [extra]'s for segment k). A segment of no
 * length is left out.
 */
internal fun segments(spine: List<Vector3dc>, radius: Double, frame: SourceFrame, extra: (Int) -> DoubleArray): List<Pair<DoubleArray, DoubleArray>> {
	val kept = (0 until spine.size - 1).filter { Vector3d(spine[it + 1]).sub(spine[it]).lengthSquared() > 1e-12 }
	fun direction(k: Int) = Vector3d(spine[k + 1]).sub(spine[k]).normalize()
	return kept.mapIndexed { i, k ->
		val own = direction(k)
		val before = if (i > 0) direction(kept[i - 1]) else own
		val after = if (i < kept.size - 1) direction(kept[i + 1]) else own
		val startNormal = if (i > 0) Vector3d(before).add(own).normalize() else Vector3d()
		val endNormal = if (i < kept.size - 1) Vector3d(own).add(after).normalize() else Vector3d()
		val parameters = frame.turn(Vector3d(spine[k + 1]).sub(spine[k])) + frame.turn(before) + frame.turn(after) + frame.turn(startNormal) +
			frame.turn(endNormal) + doubleArrayOf(radius, WALL_SHARPNESS / radius) + extra(k)
		frame.place(spine[k]) to parameters
	}
}
