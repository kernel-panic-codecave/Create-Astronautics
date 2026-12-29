package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import org.joml.Matrix3d
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Where what's in one level is from another of the same star system's: a frame's on its orbit, a planet's ground on its globe as
 * that's turned now. By the rails alone, so the same on either side, and as smooth as they are.
 */
object Elsewhere {
	/** A place in [star]'s system: [at], in the system's blocks, and what turns its level's axes to the system's. */
	class Place(val star: Long, val at: DoubleArray, val axes: Quaterniond) {
		/** Where this is from [other], along that one's level's axes (blocks); null if it's in another system. */
		fun from(other: Place): Vector3d? {
			if (star != other.star) return null
			return other.axes.transformInverse(Vector3d(at[0] - other.at[0], at[1] - other.at[1], at[2] - other.at[2]).mul(SphereFrames.SYSTEM_GRID))
		}

		/** How far this is from [other] (blocks). */
		fun distance(other: Place): Double = if (star != other.star) Double.MAX_VALUE else distance(at, other.at) * SphereFrames.SYSTEM_GRID
	}

	/** [pos] in [level] (its sea at [sea], if it's a planet's ground) at play time [t]; null if that's in no star's system. */
	fun of(galaxy: Galaxy, frames: (ResourceKey<Level>) -> LocalFrames.Frame?, level: ResourceKey<Level>, sea: Int, pos: Vector3d, t: Double): Place? {
		val (star, found) = PlanetSurfaces.bodyOf(galaxy, level) ?: run {
			val (outermost, at) = SphereFrames.outward(galaxy, frames, level, t, doubleArrayOf(pos.x, pos.y, pos.z))
			return Place(SystemDimensions.starOf(outermost) ?: return null, at, Quaterniond())
		}
		val play = SystemDimensions.play(galaxy.system(galaxy.star(star) ?: return null))
		val body = play.body(found.path) ?: return null
		if (body.body?.build?.giant != false) return null
		val shape = GlobeMaps.shapeOf(body)
		val chart = GlobeChart(shape.globe).also { it.startAt((pos.x + shape.half) / shape.side, (pos.z + shape.halfZ) / shape.sideZ) }
		// (Up, east and north there: the level's y, x and −z.)
		val f = DoubleArray(9).also { chart.frame(SphereFrames.spin(play, body, t), it) }
		val out = (SphereFrames.trueRadius(body) + pos.y - sea) / SphereFrames.SYSTEM_GRID
		val at = DoubleArray(3).also { play.position(body, t, it) }
		for (i in 0..2) at[i] += f[i] * out
		return Place(star, at, Quaterniond().setFromNormalized(Matrix3d(f[3], f[4], f[5], f[0], f[1], f[2], -f[6], -f[7], -f[8])))
	}

	/** Whether one of [play]'s bodies is between [from] and [to] at [t] (the system's blocks). */
	fun hidden(play: PlaySystem, t: Double, from: DoubleArray, to: DoubleArray): Boolean {
		val far = distance(from, to)
		if (far <= 0.0) return false
		val c = DoubleArray(3)
		return play.bodies.any { body ->
			play.position(body, t, c)
			val along = (0..2).sumOf { (c[it] - from[it]) * (to[it] - from[it]) } / far
			if (along <= 0.0 || along >= far) return@any false
			// (As far in as either's on its ground, if that's under its sea.)
			val solid = if (body.star >= 0) body.radius else SphereFrames.trueRadius(body) / SphereFrames.SYSTEM_GRID
			val radius = min(solid, min(distance(from, c), distance(to, c)) * (1.0 - 1e-7))
			val off = DoubleArray(3) { from[it] + (to[it] - from[it]) * along / far - c[it] }
			off.sumOf { it * it } < radius * radius
		}
	}

	private fun distance(a: DoubleArray, b: DoubleArray): Double = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
}
