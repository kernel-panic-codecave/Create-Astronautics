package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import org.joml.Quaterniond
import org.joml.Quaternionfc
import org.joml.Vector3d
import org.joml.Vector3dc

/**
 * The game's field sources as the registered field types' sources (physics-core's SourceInstance), in a frame where a
 * point p is at place(p) and a direction d along turn(d) (the lens's view space, the physics' own axes): each source's
 * kind says what it is there ([SourceKind.instances]). Physical parameters only: light the camera sees is followed back
 * exactly (its march's H~), so nothing here is turned round for it.
 */
object FieldSourceInstances {
	fun of(sources: List<FieldSource<*>>, place: (Vector3dc) -> DoubleArray, turn: (Vector3dc) -> DoubleArray): List<SourceInstance> {
		val frame = SourceFrame(place, turn)
		return sources.flatMap { it.instances(frame) }
	}

	/** In the physics' axes (GameFrame), relative to [origin]: what matter at [origin] moves through (FieldPhysics). */
	fun inPhysics(sources: List<FieldSource<*>>, origin: Vector3dc): List<SourceInstance> = of(sources,
		place = { p -> DoubleArray(3).also { GameFrame.toPhysics(Vector3d(p).sub(origin), it) } },
		turn = { d -> DoubleArray(3).also { GameFrame.toPhysics(Vector3d(d), it) } },
	)

	/** In the lens's view space: camera-relative, turned by [view] (world to view). */
	fun inView(sources: List<FieldSource<*>>, camera: Vector3dc, view: Quaternionfc): List<SourceInstance> {
		val q = Quaterniond(view.x().toDouble(), view.y().toDouble(), view.z().toDouble(), view.w().toDouble())
		return of(sources,
			place = { p -> Vector3d(p).sub(camera).let { v -> q.transform(v); doubleArrayOf(v.x, v.y, v.z) } },
			turn = { d -> Vector3d(d).let { v -> q.transform(v); doubleArrayOf(v.x, v.y, v.z) } },
		)
	}
}
