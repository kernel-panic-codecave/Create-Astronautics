package net.kernelpanicsoft.relativity.client.ponder

import net.kernelpanicsoft.relativity.physics.geodesic.CoordinateAcceleration
import net.kernelpanicsoft.relativity.physics.spacetime.Kerr
import net.kernelpanicsoft.relativity.physics.spacetime.field.ComposedSpacetime
import net.kernelpanicsoft.relativity.physics.spacetime.field.KerrSource
import net.kernelpanicsoft.relativity.spacetime.GameFrame
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import kotlin.math.sqrt

/**
 * Where things move round a hole in the Ponder scenes: free fall in Kerr (the game's own physics: CoordinateAcceleration
 * through a KerrSource, as SpacetimeField.acceleration), worked out when the scene is built. Times in ticks, with light
 * crossing [LIGHT_PER_TICK] blocks a tick (slow, so the motion reads).
 */
object PonderOrbits {
	/** Blocks light crosses a tick in the scenes. */
	const val LIGHT_PER_TICK = 0.5

	/**
	 * The path from [start] (blocks from the hole's centre, game axes) at [velocity] (units of c, game axes) round a hole
	 * of radius [rs] and [spin] (axis game up), one point a tick for [ticks]; it ends early where the body crosses the
	 * horizon.
	 */
	fun path(rs: Double, spin: Double, start: Vec3, velocity: Vec3, ticks: Int): List<Vec3> {
		val m = 0.5 * rs
		val a = spin * m
		val kerr = Kerr(m, a)
		val field = CoordinateAcceleration(ComposedSpacetime(listOf(KerrSource(0.0, 0.0, 0.0, m, a))))
		val x = DoubleArray(4)
		val v = DoubleArray(3)
		GameFrame.toPhysics(Vector3d(start.x, start.y, start.z), x, 1)
		GameFrame.toPhysics(Vector3d(velocity.x, velocity.y, velocity.z), v)
		val acc = DoubleArray(3)
		val points = ArrayList<Vec3>()
		val out = Vector3d()
		for (tick in 0 until ticks) {
			GameFrame.toGame(x, 1, out)
			points += Vec3(out.x, out.y, out.z)
			// (Steps of a twentieth of the distance to the centre, over a tick's light time.)
			var left = LIGHT_PER_TICK
			while (left > 0.0) {
				val r = sqrt(x[1] * x[1] + x[2] * x[2] + x[3] * x[3])
				if (kerr.radius(x[1], x[2], x[3]) < kerr.horizonRadius) return points
				val h = minOf(left, 0.05 * r)
				// (Midpoint step on (x, v).)
				field.compute(x, v, acc)
				val mid = DoubleArray(4) { if (it == 0) x[0] + 0.5 * h else x[it] + 0.5 * h * v[it - 1] }
				val vm = DoubleArray(3) { v[it] + 0.5 * h * acc[it] }
				field.compute(mid, vm, acc)
				x[0] += h
				for (i in 0..2) {
					x[i + 1] += h * vm[i]
					v[i] += h * acc[i]
				}
				left -= h
			}
		}
		return points
	}

	/** The speed (units of c) of a circular orbit at [r] blocks round a non-spinning hole of radius [rs]: sqrt(m / r). */
	fun circularSpeed(rs: Double, r: Double): Double = sqrt(0.5 * rs / r)
}
