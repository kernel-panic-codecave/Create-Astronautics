package net.kernelpanicsoft.astronautics.content.flight

import net.kernelpanicsoft.astronautics.physics.toRadians
import org.joml.Matrix3d
import org.joml.Vector3d
import org.joml.Vector3dc
import kotlin.math.min
import kotlin.math.tan

/**
 * Engines' gimbals: firing engines tilt their nozzles a few degrees ([ThrusterKind.gimbal]) to turn their ship, before its
 * gyroscopes and RCS are asked for the rest. Each push stays as hard, its line off the centre of mass turning the ship.
 */
object Gimbals {
	/** Of the engines' sum of levers, how much is added, so an axis they can hardly turn about doesn't take all their tilt. */
	private const val DAMPING = 1e-3

	/**
	 * Tilts [thrusters]' nozzles, firing at [throttle], toward giving [torque] about [centre] (all in the ship's frame),
	 * with the least tilting that does it, or as much of it as they can, all by the same share. Their directions are turned
	 * by it, and what they give is taken off [torque].
	 */
	fun steer(thrusters: List<ShipThruster>, throttle: DoubleArray, centre: Vector3dc, torque: Vector3d) {
		val firing = thrusters.indices.filter { thrusters[it].entity.gimbal > 0.0 && throttle[it] * thrusters[it].thrust > 0.0 }
		if (firing.isEmpty()) return
		val arms = firing.map { Vector3d(thrusters[it].at).sub(centre) }
		val forces = firing.map { thrusters[it].thrust * throttle[it] }

		/** How far the [k]th's push leans (a share of it, across it) for the levers' answer [x]. */
		fun lean(k: Int, x: Vector3dc): Vector3d {
			val direction = thrusters[firing[k]].direction
			val across = Vector3d(x).cross(arms[k])
			return across.fma(-across.dot(direction), direction).mul(forces[k])
		}
		// (Least squares: the torque all their leans give is levers · x.)
		val columns = listOf(Vector3d(1.0, 0.0, 0.0), Vector3d(0.0, 1.0, 0.0), Vector3d(0.0, 0.0, 1.0)).map { x ->
			firing.indices.fold(Vector3d()) { sum, k -> sum.add(Vector3d(arms[k]).cross(lean(k, x).mul(forces[k]))) }
		}
		val levers = Matrix3d(columns[0], columns[1], columns[2])
		val damping = DAMPING * (levers.m00 + levers.m11 + levers.m22)
		val leans = if (damping <= 0.0) firing.map { Vector3d() } else {
			levers.m00 += damping; levers.m11 += damping; levers.m22 += damping
			val x = levers.invert().transform(Vector3d(torque))
			firing.indices.map { lean(it, x) }
		}
		var share = 1.0
		for ((k, i) in firing.withIndex()) if (leans[k].length() > 0.0) share = min(share, tan(toRadians(thrusters[i].entity.gimbal)) / leans[k].length())
		for ((k, i) in firing.withIndex()) {
			val t = thrusters[i]
			val straight = Vector3d(t.direction)
			t.direction.fma(share, leans[k]).normalize()
			torque.sub(Vector3d(arms[k]).cross(Vector3d(t.direction).sub(straight).mul(forces[k])))
			t.entity.aim(t.direction)
		}
	}
}
