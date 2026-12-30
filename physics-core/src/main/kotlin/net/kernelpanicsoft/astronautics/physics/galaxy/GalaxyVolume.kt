package net.kernelpanicsoft.astronautics.physics.galaxy

import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A galaxy's [shape] as a picture for shaders that look through it (galaxy.glsl): its old stars' light, its young ones',
 * its gas and how far stars are being born, at [WIDE] × [WIDE] places by [DEEP] heights, a height a tile ([ACROSS] tiles a
 * row). The places lie closer toward its middle, and the heights toward its plane ([place], [height]).
 */
object GalaxyVolume {
	const val WIDE = 256
	const val DEEP = 64
	const val ACROSS = 8

	/** The picture's sides, texels. */
	const val WIDTH = WIDE * ACROSS
	const val HEIGHT = WIDE * (DEEP / ACROSS)

	/** How far out, and up, it reaches (radii). */
	const val REACH = 1.3
	const val UP = 0.6

	/** How the places crowd to the middle. */
	const val CROWDED = 1.25

	/** Fewer stars than this ([GalaxyShape.density]) aren't seen. */
	private const val LEAST = 1e-5

	/** The place (radii) at [u], −1 to 1 across it; and the height at [v]. */
	fun place(u: Double): Double = REACH * sign(u) * abs(u).pow(CROWDED)
	fun height(v: Double): Double = UP * v * abs(v)

	/** The picture, four numbers a texel, row by row. Takes a second or so on all the threads there are. */
	fun of(shape: GalaxyShape): FloatArray {
		val out = FloatArray(WIDTH * HEIGHT * 4)
		IntStream.range(0, DEEP).parallel().forEach { k ->
			val y = height((k + 0.5) / DEEP * 2.0 - 1.0)
			val left = k % ACROSS * WIDE
			val top = k / ACROSS * WIDE
			// (Nothing on its outermost texels: what's past them takes theirs.)
			for (j in 1 until WIDE - 1) {
				val z = place((j + 0.5) / WIDE * 2.0 - 1.0)
				for (i in 1 until WIDE - 1) {
					val x = place((i + 0.5) / WIDE * 2.0 - 1.0)
					val stars = shape.density(x, y, z)
					// (Nothing to see so far out of its plane.)
					if (stars < LEAST) continue
					val young = shape.youth(x, y, z)
					val at = ((top + j) * WIDTH + left + i) * 4
					out[at] = (stars * (1.0 - young)).toFloat()
					out[at + 1] = (stars * young).toFloat()
					out[at + 2] = shape.gas(x, y, z).toFloat()
					out[at + 3] = shape.births(x, y, z).toFloat()
				}
			}
		}
		return out
	}

	/**
	 * How much light there is round [from] (radii) in [shape], as galaxy.glsl sees it without its clouds, dust [dusty] times as thick:
	 * over [WAYS] ways to look, the brighter telling more. What an eye there's grown used to.
	 */
	fun light(shape: GalaxyShape, from: DoubleArray, dusty: Double): Double {
		var all = 0.0
		for (n in 0 until WAYS) {
			val y = 1.0 - (2.0 * n + 1.0) / WAYS
			val flat = sqrt(1.0 - y * y)
			val a = n * PI * (3.0 - sqrt(5.0))
			val x = flat * cos(a)
			val z = flat * sin(a)
			var light = 0.0
			var through = 1.0
			var near = 0.0
			for (step in 1..LOOKS) {
				// (Closer together near by.)
				val far = 2.0 * (step.toDouble() / LOOKS).pow(3)
				val t = 0.5 * (near + far)
				val px = from[0] + x * t; val py = from[1] + y * t; val pz = from[2] + z * t
				val stride = far - near
				light += through * GLOW * shape.density(px, py, pz) * stride
				through *= exp(-DUST * dusty * shape.gas(px, py, pz) * stride)
				near = far
			}
			all += light.pow(4) / WAYS
		}
		return all.pow(0.25)
	}

	private const val WAYS = 96
	private const val LOOKS = 40

	/** How bright its stars are, and how thick its dust (galaxy.glsl's). */
	private const val GLOW = 0.42
	const val DUST = 2.6

	/** Its clouds' own shapes: noise that repeats, [GRAIN] to a side, laid out as [of]'s, each tile with a texel of its neighbours' round it. */
	const val GRAIN = 64
	const val GRAINED = (GRAIN + 2) * ACROSS

	/** The noise, four numbers a texel, 0 to 1: billows, thin sheets and threads, both finer, and what bends them. */
	fun grain(): FloatArray {
		val out = FloatArray(GRAINED * GRAINED * 4)
		IntStream.range(0, GRAIN).parallel().forEach { k ->
			val left = k % ACROSS * (GRAIN + 2)
			val top = k / ACROSS * (GRAIN + 2)
			for (j in 0 until GRAIN + 2) for (i in 0 until GRAIN + 2) {
				val x = (i - 0.5) / GRAIN; val y = (j - 0.5) / GRAIN; val z = (k + 0.5) / GRAIN
				var billows = 0.0; var sheets = 0.0; var bend = 0.0
				var much = 0.5; var all = 0.0
				for (octave in 0 until 4) {
					val cells = 4 shl octave
					billows += much * gradient(x, y, z, cells, 1L)
					// (Sharp where the noise crosses none: sheets, seen edge on as threads.)
					sheets += much * (1.0 - minOf(1.0, 2.4 * abs(gradient(x, y, z, cells, 2L)))).pow(2)
					if (octave < 3) bend += much * gradient(x, y, z, cells, 3L)
					all += much
					much *= 0.55
				}
				var fine = 0.0; much = 0.6
				for (octave in 0 until 2) {
					fine += much * (1.0 - minOf(1.0, 2.2 * abs(gradient(x, y, z, 12 shl octave, 4L)))).pow(1.5)
					much *= 0.6
				}
				val at = ((top + j) * GRAINED + left + i) * 4
				out[at] = (0.5 + 1.1 * billows / all).coerceIn(0.0, 1.0).toFloat()
				out[at + 1] = (sheets / all).coerceIn(0.0, 1.0).toFloat()
				out[at + 2] = fine.coerceIn(0.0, 1.0).toFloat()
				out[at + 3] = (0.5 + 1.2 * bend).coerceIn(0.0, 1.0).toFloat()
			}
		}
		return out
	}

	/** Gradient noise, about −0.7 to 0.7, [cells] to its round of 1 each way. */
	private fun gradient(x: Double, y: Double, z: Double, cells: Int, stream: Long): Double {
		val px = x * cells; val py = y * cells; val pz = z * cells
		val ix = floor(px).toInt(); val iy = floor(py).toInt(); val iz = floor(pz).toInt()
		val fx = px - ix; val fy = py - iy; val fz = pz - iz
		fun ease(f: Double) = f * f * f * (f * (f * 6.0 - 15.0) + 10.0)
		val ex = ease(fx); val ey = ease(fy); val ez = ease(fz)
		var sum = 0.0
		for (c in 0..7) {
			val a = c and 1; val b = (c shr 1) and 1; val d = c shr 2
			val h = Hash.mix(Hash.mix(stream * 7919 + (ix + a).mod(cells)) xor ((iy + b).mod(cells).toLong() * 65537 + (iz + d).mod(cells) * 4294967291L))
			// (One of the twelve ways to a cube's edges.)
			val u = if (h and 1L == 0L) 1.0 else -1.0
			val v = if (h and 2L == 0L) 1.0 else -1.0
			val gx = fx - a; val gy = fy - b; val gz = fz - d
			val slope = when (((h ushr 2) and 0xFFFF) % 3) { 0L -> u * gx + v * gy; 1L -> u * gx + v * gz; else -> u * gy + v * gz }
			sum += slope * (if (a == 1) ex else 1.0 - ex) * (if (b == 1) ey else 1.0 - ey) * (if (d == 1) ez else 1.0 - ez)
		}
		return sum
	}
}
