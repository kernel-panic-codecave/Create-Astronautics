package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.mixin.world.ImprovedNoiseAccessor
import net.kernelpanicsoft.astronautics.mixin.world.NormalNoiseAccessor
import net.kernelpanicsoft.astronautics.mixin.world.PerlinNoiseAccessor
import net.minecraft.world.level.levelgen.synth.ImprovedNoise
import net.minecraft.world.level.levelgen.synth.NormalNoise
import net.minecraft.world.level.levelgen.synth.PerlinNoise
import kotlin.math.floor
import kotlin.math.round

/**
 * The game's noises made to go round: the same octaves, from the same seeds, at the same scales, but each a whole number
 * of its cells from one end of a period to the other, its lattice begun again after them. What it is at one edge of a
 * planet it then is at the other, slope and all, with nothing blended. (An octave of many cells is stretched by next to
 * nothing to fit; one with a few across the whole planet, by up to a fraction of a cell.) A period of 0: that axis
 * doesn't go round.
 */
object WholeNoise {
	/** How much finer a noise's second half is sampled than its first (the game's own). */
	private const val SECOND = 1.0181268882175227

	/** [noise] at [x], [y], [z], going round after [px], [py], [pz] (all in its own coordinates). */
	@JvmStatic
	fun value(noise: NormalNoise, x: Double, y: Double, z: Double, px: Double, py: Double, pz: Double): Double {
		val of = noise as NormalNoiseAccessor
		return (octaves(of.`astronautics$first`(), 1.0, x, y, z, px, py, pz) + octaves(of.`astronautics$second`(), SECOND, x, y, z, px, py, pz)) * of.`astronautics$valueFactor`()
	}

	/** The sum of [noise]'s octaves, its coordinates and periods [by] times those given. */
	private fun octaves(noise: PerlinNoise, by: Double, x: Double, y: Double, z: Double, px: Double, py: Double, pz: Double): Double {
		val of = noise as PerlinNoiseAccessor
		val amplitudes = of.`astronautics$amplitudes`()
		var scale = of.`astronautics$inputFactor`() * by
		var height = of.`astronautics$valueFactor`()
		var sum = 0.0
		for ((i, octave) in of.`astronautics$octaves`().withIndex()) {
			if (octave != null) sum += amplitudes.getDouble(i) * height * octave(octave, x * scale, y * scale, z * scale, 0.0, 0.0, px * scale, py * scale, pz * scale)
			scale *= 2.0
			height /= 2.0
		}
		return sum
	}

	/**
	 * One [octave] (gradient noise: a lattice of slopes, smoothed between) at [x], [y], [z], going round after [px], [py],
	 * [pz]; its height taken in steps of [step] up to [most], where that's not 0 (the terrain's, smeared).
	 */
	@JvmStatic
	fun octave(octave: ImprovedNoise, x: Double, y: Double, z: Double, step: Double, most: Double, px: Double, py: Double, pz: Double): Double {
		val shuffle = (octave as Any) as ImprovedNoiseAccessor
		val nx = cells(px); val ny = cells(py); val nz = cells(pz)
		val ax = (if (nx == 0L) x else x * nx / px) + octave.xo
		val ay = (if (ny == 0L) y else y * ny / py) + octave.yo
		val az = (if (nz == 0L) z else z * nz / pz) + octave.zo
		val cx = floor(ax); val cy = floor(ay); val cz = floor(az)
		val fx = ax - cx; val fy = ay - cy; val fz = az - cz
		val i = cx.toLong(); val j = cy.toLong(); val k = cz.toLong()
		val hy = if (step == 0.0) fy else fy - floor((if (most >= 0.0 && most < fy) most else fy) / step + 1.0e-7f.toDouble()) * step
		val x0 = shuffle.`astronautics$shuffled`(place(i, nx)); val x1 = shuffle.`astronautics$shuffled`(place(i + 1, nx))
		val y0 = place(j, ny); val y1 = place(j + 1, ny)
		val z0 = place(k, nz); val z1 = place(k + 1, nz)
		val a00 = shuffle.`astronautics$shuffled`(x0 + y0); val a01 = shuffle.`astronautics$shuffled`(x0 + y1)
		val a10 = shuffle.`astronautics$shuffled`(x1 + y0); val a11 = shuffle.`astronautics$shuffled`(x1 + y1)
		val sx = smooth(fx); val sy = smooth(fy); val sz = smooth(fz)
		return lerp(sz,
			lerp(sy,
				lerp(sx, slope(shuffle.`astronautics$shuffled`(a00 + z0), fx, hy, fz), slope(shuffle.`astronautics$shuffled`(a10 + z0), fx - 1.0, hy, fz)),
				lerp(sx, slope(shuffle.`astronautics$shuffled`(a01 + z0), fx, hy - 1.0, fz), slope(shuffle.`astronautics$shuffled`(a11 + z0), fx - 1.0, hy - 1.0, fz))),
			lerp(sy,
				lerp(sx, slope(shuffle.`astronautics$shuffled`(a00 + z1), fx, hy, fz - 1.0), slope(shuffle.`astronautics$shuffled`(a10 + z1), fx - 1.0, hy, fz - 1.0)),
				lerp(sx, slope(shuffle.`astronautics$shuffled`(a01 + z1), fx, hy - 1.0, fz - 1.0), slope(shuffle.`astronautics$shuffled`(a11 + z1), fx - 1.0, hy - 1.0, fz - 1.0))))
	}

	/** How many of its cells go in a [period] of that many (at least one; 0: it doesn't go round). */
	private fun cells(period: Double): Long = if (period == 0.0) 0L else maxOf(1L, round(period).toLong())

	/** Cell corner [at]'s place in the shuffle (which repeats after 256), begun again after [cells]. */
	private fun place(at: Long, cells: Long): Int = ((if (cells == 0L) at else Math.floorMod(at, cells)) and 255L).toInt()

	private fun smooth(t: Double): Double = t * t * t * (t * (t * 6.0 - 15.0) + 10.0)

	private fun lerp(t: Double, a: Double, b: Double): Double = a + t * (b - a)

	/** How far up slope [hash] (one of the twelve toward a cube's edges, four of them twice) ([x], [y], [z]) is: Perlin's own. */
	private fun slope(hash: Int, x: Double, y: Double, z: Double): Double {
		val h = hash and 15
		val u = if (h < 8) x else y
		val v = if (h < 4) y else if (h == 12 || h == 14) x else z
		return (if (h and 1 == 0) u else -u) + (if (h and 2 == 0) v else -v)
	}
}
