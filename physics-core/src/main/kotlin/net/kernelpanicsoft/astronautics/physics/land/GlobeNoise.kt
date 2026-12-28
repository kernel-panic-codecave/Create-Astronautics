package net.kernelpanicsoft.astronautics.physics.land

import net.kernelpanicsoft.astronautics.physics.galaxy.Hash
import kotlin.math.floor

/** Gradient noise in space, for what's laid out on a globe: smooth, some −1 to 1 (mostly within ±0.6), a wave some two units long; each [seed] another. */
class GlobeNoise(private val seed: Long) {
	fun at(x: Double, y: Double, z: Double): Double {
		val i = floor(x); val j = floor(y); val k = floor(z)
		val fx = x - i; val fy = y - j; val fz = z - k
		val u = ease(fx); val v = ease(fy); val w = ease(fz)
		val a = i.toLong(); val b = j.toLong(); val c = k.toLong()
		fun row(dy: Int, dz: Int): Double {
			val near = slope(a, b + dy, c + dz, fx, fy - dy, fz - dz)
			return near + u * (slope(a + 1, b + dy, c + dz, fx - 1.0, fy - dy, fz - dz) - near)
		}
		val low = row(0, 0).let { it + v * (row(1, 0) - it) }
		val high = row(0, 1).let { it + v * (row(1, 1) - it) }
		return low + w * (high - low)
	}

	/** [octaves] of it, each twice as fine as the last and half as strong, spread as far as one. */
	fun at(x: Double, y: Double, z: Double, octaves: Int): Double {
		var sum = 0.0; var by = 1.0; var fine = 1.0; var whole = 0.0
		for (n in 0 until octaves) {
			val apart = 37.3 * n
			sum += by * at(x * fine + apart, y * fine - apart, z * fine + 2.0 * apart)
			whole += by; by *= 0.5; fine *= 2.03
		}
		return sum / whole * (1.0 + 0.2 * (octaves - 1).coerceAtMost(2))
	}

	private fun ease(t: Double) = t * t * t * (t * (t * 6.0 - 15.0) + 10.0)

	/** Perlin's twelve slopes, one to a place. */
	private fun slope(i: Long, j: Long, k: Long, x: Double, y: Double, z: Double): Double {
		val h = (Hash.mix(seed + i * -0x61c8864680b583ebL + j * -0x3d4d51c2d82b14b1L + k * 0x165667b19e3779f9L) ushr 60).toInt()
		val u = if (h < 8) x else y
		val v = if (h < 4) y else if (h == 12 || h == 14) x else z
		return (if (h and 1 == 0) u else -u) + (if (h and 2 == 0) v else -v)
	}
}
