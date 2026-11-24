package net.kernelpanicsoft.relativity.spacetime

import net.kernelpanicsoft.relativity.physics.field.CompactWarpBubble
import net.kernelpanicsoft.relativity.physics.field.KerrHole
import net.kernelpanicsoft.relativity.physics.field.KrasnikovSegment
import net.kernelpanicsoft.relativity.physics.field.SourceInstance
import net.kernelpanicsoft.relativity.physics.field.WarpBubble
import net.kernelpanicsoft.relativity.physics.field.WarpTubeSegment
import net.kernelpanicsoft.relativity.physics.field.WeakMass
import net.kernelpanicsoft.relativity.physics.field.WormholeMouth
import org.joml.Quaterniond
import org.joml.Quaternionfc
import org.joml.Vector3d
import org.joml.Vector3dc

/**
 * The game's field sources as the registered field types' sources (physics-core's SourceInstance), in a frame where a
 * point p is at [place](p) and a direction d along [turn](d) (the lens's view space, the physics' own axes): a hole a
 * Kerr hole, a mass a weak mass, a mouth a wormhole mouth, a bubble a warp bubble (compact where it has an inner flat
 * region), a warp or Krasnikov tube a chain of segments (each its neighbours' directions and its joints' planes, one
 * union group a tube). Physical parameters only: light the camera sees is followed back exactly (its march's H̃), so
 * nothing here is turned round for it.
 */
object FieldSourceInstances {
	fun of(sources: List<FieldSource>, place: (Vector3dc) -> DoubleArray, turn: (Vector3dc) -> DoubleArray): List<SourceInstance> {
		val out = ArrayList<SourceInstance>()
		var group = 0
		for (source in sources) when (source) {
			is BlackHole -> out += SourceInstance(KerrHole, place(Vector3d(source.x, source.y, source.z)),
				doubleArrayOf(source.mass) + turn(Vector3d(0.0, source.spin * source.mass, 0.0)))
			is FieldSource.Mass -> out += SourceInstance(WeakMass, place(source.center), doubleArrayOf(source.mass, source.softening))
			is FieldSource.WormholeMouth -> out += SourceInstance(WormholeMouth, place(source.center), doubleArrayOf(source.throat, source.redshift))
			is FieldSource.Ellipsoid -> {
				val axes = source.axes.flatMap { axis -> turn(Vector3d(axis).div(axis.lengthSquared())).toList() }.toDoubleArray()
				val n = turn(Vector3d(source.direction).normalize())
				// (Carried at its speed along its push: matter feels the field move (FieldSet.timeRate); the lens takes it frozen.)
				val velocity = DoubleArray(3) { n[it] * source.speed }
				out += if (source.inner > 0.0) SourceInstance(CompactWarpBubble, place(source.center), axes + n + doubleArrayOf(source.speed, source.inner), velocity = velocity)
				else SourceInstance(WarpBubble, place(source.center), axes + n + doubleArrayOf(source.speed, 8.0), velocity = velocity)
			}
			is FieldSource.Tube -> {
				group += 1
				out += segments(source.spine, source.radius, group, place, turn) { _ -> doubleArrayOf(source.speed) }.map { (start, parameters) ->
					SourceInstance(WarpTubeSegment, start, parameters, group)
				}
			}
			is FieldSource.Krasnikov -> {
				group += 1
				val tilts = source.spineTilts
				out += segments(source.spine, source.radius, group, place, turn) { k -> doubleArrayOf(tilts[k], tilts[k + 1]) }.map { (start, parameters) ->
					SourceInstance(KrasnikovSegment, start, parameters, group)
				}
			}
		}
		return out
	}

	/**
	 * A polyline tube's segments: each its start (placed) and its parameters (span, the previous and next directions,
	 * its start and end joints' plane normals, radius, sharpness 8 / radius, then [extra]'s for segment k). A segment of
	 * no length is left out.
	 */
	private fun segments(
		spine: List<Vector3dc>, radius: Double, @Suppress("UNUSED_PARAMETER") group: Int,
		place: (Vector3dc) -> DoubleArray, turn: (Vector3dc) -> DoubleArray, extra: (Int) -> DoubleArray,
	): List<Pair<DoubleArray, DoubleArray>> {
		val kept = (0 until spine.size - 1).filter { Vector3d(spine[it + 1]).sub(spine[it]).lengthSquared() > 1e-12 }
		fun direction(k: Int) = Vector3d(spine[k + 1]).sub(spine[k]).normalize()
		return kept.mapIndexed { i, k ->
			val own = direction(k)
			val before = if (i > 0) direction(kept[i - 1]) else own
			val after = if (i < kept.size - 1) direction(kept[i + 1]) else own
			val startNormal = if (i > 0) Vector3d(before).add(own).normalize() else Vector3d()
			val endNormal = if (i < kept.size - 1) Vector3d(own).add(after).normalize() else Vector3d()
			val parameters = turn(Vector3d(spine[k + 1]).sub(spine[k])) + turn(before) + turn(after) + turn(startNormal) + turn(endNormal) +
				doubleArrayOf(radius, 8.0 / radius) + extra(k)
			place(spine[k]) to parameters
		}
	}

	/** In the physics' axes (GameFrame), relative to [origin]: what matter at [origin] moves through (FieldPhysics). */
	fun inPhysics(sources: List<FieldSource>, origin: Vector3dc): List<SourceInstance> = of(sources,
		place = { p -> DoubleArray(3).also { GameFrame.toPhysics(Vector3d(p).sub(origin), it) } },
		turn = { d -> DoubleArray(3).also { GameFrame.toPhysics(Vector3d(d), it) } },
	)

	/** In the lens's view space: camera-relative, turned by [view] (world to view). */
	fun inView(sources: List<FieldSource>, camera: Vector3dc, view: Quaternionfc): List<SourceInstance> {
		val q = Quaterniond(view.x().toDouble(), view.y().toDouble(), view.z().toDouble(), view.w().toDouble())
		return of(sources,
			place = { p -> Vector3d(p).sub(camera).let { v -> q.transform(v); doubleArrayOf(v.x, v.y, v.z) } },
			turn = { d -> Vector3d(d).let { v -> q.transform(v); doubleArrayOf(v.x, v.y, v.z) } },
		)
	}
}
