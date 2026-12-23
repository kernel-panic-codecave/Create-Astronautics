package net.kernelpanicsoft.astronautics.physics.galaxy

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A Keplerian orbit on rails, a pure function of time: semi-major axis [a] (AU), eccentricity [e], inclination [i] to
 * the system's plane (x-z, y its north), ascending node [node], argument of periapsis [periapsis], mean anomaly
 * [meanAnomaly] at time 0 (radians), round a primary of [primaryMass] solar masses (plus the body's own, [bodyMass]).
 * Time in years: Kepler's third law in AU, years and suns, P² = a³ / M.
 */
class KeplerOrbit(
	val a: Double,
	val e: Double,
	val i: Double,
	val node: Double,
	val periapsis: Double,
	val meanAnomaly: Double,
	val primaryMass: Double,
	val bodyMass: Double = 0.0,
) {
	/** Its period in years. */
	val period: Double = sqrt(a * a * a / (primaryMass + bodyMass))

	/** Its place at time [t] (years) relative to its primary, in AU, into [out] (x, y, z). */
	fun position(t: Double, out: DoubleArray) {
		val m = meanAnomaly + 2.0 * PI * t / period
		val big = eccentricAnomaly(m, e)
		// (In its own plane: periapsis along x'.)
		orient(a * (cos(big) - e), a * sqrt(1.0 - e * e) * sin(big), i, node, periapsis, out)
	}

	/** Its distance from the primary at time [t]. */
	fun distance(t: Double): Double {
		val big = eccentricAnomaly(meanAnomaly + 2.0 * PI * t / period, e)
		return a * (1.0 - e * cos(big))
	}

	companion object {
		/** Kepler's equation E − e sin E = M by Newton (from M, or π for high e). */
		fun eccentricAnomaly(mean: Double, e: Double): Double {
			val m = mean - 2.0 * PI * floor(mean / (2.0 * PI))
			var big = if (e > 0.8) PI else m
			for (n in 0 until 30) {
				val f = big - e * sin(big) - m
				val step = f / (1.0 - e * cos(big))
				big -= step
				if (abs(step) < 1e-13) break
			}
			return big
		}

		/**
		 * A point ([xp], [zp]) in an orbit's own plane (periapsis along x') turned into the system's (x-z, y north) by its
		 * argument of periapsis [periapsis], inclination [i] and ascending node [node], into [out]: going round east, as
		 * planets turn (anticlockwise seen from over the north; so from x toward −z).
		 */
		fun orient(xp: Double, zp: Double, i: Double, node: Double, periapsis: Double, out: DoubleArray) {
			val cw = cos(periapsis); val sw = sin(periapsis)
			val ci = cos(i); val si = sin(i)
			val cn = cos(node); val sn = sin(node)
			val x1 = cw * xp - sw * zp
			val z1 = sw * xp + cw * zp
			// (Tilted about the line of nodes, the x axis, then the node turned round y.)
			val y2 = z1 * si
			val z2 = z1 * ci
			out[0] = cn * x1 - sn * z2
			out[1] = y2
			out[2] = -(sn * x1 + cn * z2)
		}

		/** The true anomaly at eccentric anomaly [big]. */
		fun trueAnomaly(big: Double, e: Double): Double = 2.0 * atan2(sqrt(1.0 + e) * sin(big / 2.0), sqrt(1.0 - e) * cos(big / 2.0))
	}
}
