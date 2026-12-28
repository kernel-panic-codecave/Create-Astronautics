package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The place on a planet's ground that's under a viewer (docs/space.md: the planet ↔ space boundary): the ground's a map of
 * all its globe ([globe]), the place [u] of the way east across it and [v] south, each 0 to 1; and the ground's axes there on
 * the globe, [s] out, [e] east, [n] north (right-handed: e × n = s), in the planet's own frame (turned with it, y its axis,
 * north). The same however the viewer came there, so on both sides: client (the camera, drawing the globe: client/space/Globes)
 * and server (an entity, crossing to the surface there: SurfaceCrossing).
 *
 * The planet turns east (seen from over the north pole, anticlockwise): its frame is the level's turned back by its spin
 * ([toPlanet]). The ground's middle is half way round, the way −x.
 */
class GlobeChart(val globe: GuyouMap) {
	/** Out from the planet's centre to under the viewer; east; north (the planet's frame). */
	val s = DoubleArray(3)
	val e = DoubleArray(3)
	val n = DoubleArray(3)

	/** The ground's place under the viewer, inside its edges. */
	var u = 0.0
		private set
	var v = 0.0
		private set

	/** Under the viewer [toViewer] (from the planet's centre, along the level's axes; any length), the planet turned [spin]. */
	fun follow(toViewer: DoubleArray, spin: Double) {
		val now = toPlanet(toViewer, spin)
		val far = sqrt(now.sumOf { it * it })
		if (far < 1e-12 || !far.isFinite()) return
		val at = DoubleArray(2)
		globe.toGround(-now[0] / far, now[2] / far, now[1] / far, at)
		over(at[0], at[1])
	}

	/** At the ground's place ([u], [v]), past its edges too: what's there, its axes as the ground goes on over the edge. */
	fun startAt(u: Double, v: Double) = over((u - 0.5) * 2.0 * globe.half, (v - 0.5) * globe.half)

	/** How far this chart is from [other] (radians): the ground's place, or its turn there. */
	fun apart(other: GlobeChart): Double {
		fun round(a: Double) = abs(a - a.roundToLong())
		return maxOf(2 * PI * round(u - other.u), PI * round(v - other.v), sqrt((0..2).sumOf { (e[it] - other.e[it]) * (e[it] - other.e[it]) }))
	}

	/** Over ([x], [z]) on the ground. */
	private fun over(x: Double, z: Double) {
		val f = DoubleArray(9)
		globe.frame(x, z, f)
		// (Its axes, x out through the ground's middle, y east of it and z north, as the planet's: the ground's middle half way round.)
		for ((at, to) in listOf(0 to s, 3 to e, 6 to n)) { to[0] = -f[at]; to[1] = f[at + 2]; to[2] = f[at + 1] }
		globe.home(x, z, f)
		u = f[0] / (2.0 * globe.half) + 0.5
		v = f[1] / globe.half + 0.5
	}

	/** [s], [e] and [n] along the level's axes (the planet turned [spin]), into [out] (9: s, then e, then n). */
	fun frame(spin: Double, out: DoubleArray) {
		val t = DoubleArray(3)
		for ((at, f) in listOf(0 to s, 3 to e, 6 to n)) {
			toLevel(f, spin, t)
			for (k in 0..2) out[at + k] = t[k]
		}
	}

	companion object {
		/** [v] (along the level's axes) in the planet's own frame, the planet turned [spin] east. */
		fun toPlanet(v: DoubleArray, spin: Double): DoubleArray {
			val c = cos(spin); val sn = sin(spin)
			return doubleArrayOf(v[0] * c - v[2] * sn, v[1], v[0] * sn + v[2] * c)
		}

		/** [v] (in the planet's own frame) along the level's axes, the planet turned [spin] east, into [out]. */
		fun toLevel(v: DoubleArray, spin: Double, out: DoubleArray) {
			val c = cos(spin); val sn = sin(spin)
			val x = v[0] * c + v[2] * sn
			val z = -v[0] * sn + v[2] * c
			out[0] = x; out[1] = v[1]; out[2] = z
		}
	}
}
