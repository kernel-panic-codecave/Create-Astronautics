package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import net.kernelpanicsoft.astronautics.mixin.world.ImprovedNoiseAccessor
import net.kernelpanicsoft.astronautics.mixin.world.NormalNoiseAccessor
import net.kernelpanicsoft.astronautics.mixin.world.PerlinNoiseAccessor
import net.minecraft.world.level.levelgen.synth.ImprovedNoise
import net.minecraft.world.level.levelgen.synth.NormalNoise
import net.minecraft.world.level.levelgen.synth.PerlinNoise
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sqrt

/**
 * The game's noises made to go round a planet whose ground folds (GuyouMap): the same octaves, from the same seeds, at the
 * same scales, but each a whole number of its cells round, its lattice laid so it's on itself wherever the ground meets
 * itself. What it is at one edge it then is over it, slope and all, with nothing blended. (An octave of many cells is
 * stretched by next to nothing to fit; one with a few across the whole planet, by up to a fraction of a cell.)
 */
object WholeNoise {
	/** How much finer a noise's second half is sampled than its first (the game's own). */
	private const val SECOND = 1.0181268882175227

	/**
	 * [noise] at [x], [y], [z] on a ground that folds (GuyouMap): [period] (its own coordinates, [x] and [z] from the ground's
	 * middle) round east to west, its north and south edges each meeting itself turned half round. With [odd], turned over
	 * its value's the other way (what moves things across, which turn with the ground). Another [salt], another noise as like it.
	 * By one of the ground's corners it's the globe's ([Corner]).
	 */
	fun folded(noise: NormalNoise, x: Double, y: Double, z: Double, period: Double, salt: Int, odd: Boolean): Double {
		val by = Corner.by(x, z, period) ?: return onGround(noise, x, y, z, period, salt, odd)
		// (What turns with the ground turns ever faster toward a corner: none of it there.)
		if (odd) return if (by.much >= 1.0) 0.0 else (1.0 - by.much) * onGround(noise, x, y, z, period, salt, true)
		val there = noise.getValue(by.x + (salt + 8 * (by.which + 1)) * APART, y, by.z)
		return if (by.much >= 1.0) there else by.mixed(there, onGround(noise, x, y, z, period, salt, false))
	}

	/**
	 * By one of the four corners a folding ground's edges turn about: a half turn round it on the ground is a whole one on the
	 * globe, so shapes made on the ground are drawn out into rings round it there. Noise is made instead over a plane laid
	 * on the globe about it ([x], [z], in the noise's own coordinates): as it should be from orbit, land or sea; on the ground up to
	 * twice as long outward as round. [much] of it that, the rest the ground's own: all of it over the inner part of what's squashed
	 * there ([GuyouMap.SQUASHED], evenly, so shapes are true), none past that.
	 */
	class Corner private constructor(val x: Double, val z: Double, val much: Double, val which: Int) {
		/** How far out it is, of how far it goes (1). */
		fun out(period: Double): Double = sqrt(x * x + z * z) / (sqrt(0.5) * GuyouMap.SQUASHED * period / 2.0)

		/** [there] of the globe's and [here] of the ground's (each round 0), as spread as either. */
		fun mixed(there: Double, here: Double): Double = (much * there + (1.0 - much) * here) / sqrt(much * much + (1.0 - much) * (1.0 - much))

		companion object {
			private const val ALL = 0.6

			/** By which corner ([x], [z]) is, on a ground [period] round (its middle 0), or null if by none. */
			fun by(x: Double, z: Double, period: Double): Corner? {
				val u = 2.0 * x / period
				val v = 2.0 * z / period
				val i = floor(u)
				val k = floor(v)
				val du = u - i - 0.5
				val dv = v - k - 0.5
				val square = du * du + dv * dv
				if (square >= GuyouMap.SQUASHED * GuyouMap.SQUASHED) return null
				val off = sqrt(square)
				val t = ((1.0 - off / GuyouMap.SQUASHED) / (1.0 - ALL)).coerceAtMost(1.0)
				// (As far out, less by √2: as much drawn out one way as in the other; twice as far round. Which of the four: each has its own noise.)
				val wide = if (off > 0.0) period / 2.0 * sqrt(0.5) / off else 0.0
				val which = i.toInt().mod(2) + 2 * k.toInt().mod(2)
				return Corner((du * du - dv * dv) * wide, 2.0 * du * dv * wide, t * t * (3.0 - 2.0 * t), which)
			}
		}
	}

	/** How far apart (its own coordinates) noises that are to be unlike are sampled. */
	const val APART = 1013.7

	private fun onGround(noise: NormalNoise, x: Double, y: Double, z: Double, period: Double, salt: Int, odd: Boolean): Double {
		val of = noise as NormalNoiseAccessor
		fun octaves(noise: PerlinNoise, by: Double): Double {
			val octaves = noise as PerlinNoiseAccessor
			val amplitudes = octaves.`astronautics$amplitudes`()
			var scale = octaves.`astronautics$inputFactor`() * by
			var height = octaves.`astronautics$valueFactor`()
			var sum = 0.0
			for ((i, octave) in octaves.`astronautics$octaves`().withIndex()) {
				if (octave != null) sum += amplitudes.getDouble(i) * height * foldedOctave(octave, x * scale, y * scale, z * scale, 0.0, 0.0, period * scale, salt, odd)
				scale *= 2.0
				height /= 2.0
			}
			return sum
		}
		return (octaves(of.`astronautics$first`(), 1.0) + octaves(of.`astronautics$second`(), SECOND)) * of.`astronautics$valueFactor`()
	}

	/**
	 * One [octave] of [folded] noise ([octave]'s other arguments as there). Its lattice is laid so a half turn about one of
	 * the ground's corners puts it on itself, and each pair of its places that are one has one slope, turned round for the
	 * second: so the edges meet, slope and all, with nothing blended.
	 */
	fun foldedOctave(octave: ImprovedNoise, x: Double, y: Double, z: Double, step: Double, most: Double, period: Double, salt: Int, odd: Boolean): Double {
		val shuffle = (octave as Any) as ImprovedNoiseAccessor
		val n = cells(period)
		// (Where on the lattice the ground's middle is: in quarters, so that twice it and half the round is whole.)
		val even = if (n % 2 == 0L) 0.0 else 0.25
		val ox = even + if (octave.xo % 1.0 < 0.5) 0.0 else 0.5
		val oz = even + if (octave.zo % 1.0 < 0.5) 0.0 else 0.5
		val mx = round(n / 2.0 + 2.0 * ox).toLong()
		val mz = round(n / 2.0 + 2.0 * oz).toLong()
		val ax = x * n / period + ox
		val ay = y + octave.yo
		val az = z * n / period + oz
		val cx = floor(ax); val cy = floor(ay); val cz = floor(az)
		val fx = ax - cx; val fy = ay - cy; val fz = az - cz
		val hy = if (step == 0.0) fy else fy - floor((if (most >= 0.0 && most < fy) most else fy) / step + 1.0e-7f.toDouble()) * step
		val j = (cy.toLong() and 255L).toInt()
		// (Each corner's place on the lattice and its other's, brought onto it by adding a round, not dividing: this is most
		// of what making ground takes.)
		fun on(at: Long) = if (at < 0L) at + n else if (at >= n) at - n else at
		val i0 = cx.toLong().mod(n); val i1 = on(i0 + 1)
		val k0 = cz.toLong().mod(n); val k1 = on(k0 + 1)
		val turned = mx.mod(n); val turnedZ = mz.mod(n)
		val i0t = on(turned - i0); val i1t = on(turned - i1); val k0t = on(turnedZ - k0); val k1t = on(turnedZ - k1)
		fun corner(dx: Int, dy: Int, dz: Int): Double {
			val i = if (dx == 0) i0 else i1; val i2 = if (dx == 0) i0t else i1t
			val k = if (dz == 0) k0 else k1; val k2 = if (dz == 0) k0t else k1t
			val which = if (k != k2) k.compareTo(k2) else i.compareTo(i2)
			val hash = shuffle.`astronautics$shuffled`(shuffle.`astronautics$shuffled`(shuffle.`astronautics$shuffled`(
				((if (which <= 0) i else i2) + salt and 255L).toInt()) + j + dy) + ((if (which <= 0) k else k2) and 255L).toInt())
			val px = fx - dx; val py = hy - dy; val pz = fz - dz
			return when {
				which < 0 -> slope(hash, px, py, pz)
				which > 0 -> if (odd) -slope(hash, -px, py, -pz) else slope(hash, -px, py, -pz)
				// (One the ground turns about: the same turned round, so no slope across, or, odd, none but across.)
				odd -> slope(hash, px, 0.0, pz)
				else -> slope(hash, 0.0, py, 0.0)
			}
		}
		val sx = smooth(fx); val sy = smooth(fy); val sz = smooth(fz)
		return lerp(sz,
			lerp(sy, lerp(sx, corner(0, 0, 0), corner(1, 0, 0)), lerp(sx, corner(0, 1, 0), corner(1, 1, 0))),
			lerp(sy, lerp(sx, corner(0, 0, 1), corner(1, 0, 1)), lerp(sx, corner(0, 1, 1), corner(1, 1, 1))))
	}

	/** [foldedOctave] for the terrain's own octaves, by a corner the globe's as [folded] is. */
	fun terrainOctave(octave: ImprovedNoise, x: Double, y: Double, z: Double, step: Double, most: Double, period: Double): Double {
		val by = Corner.by(x, z, period) ?: return foldedOctave(octave, x, y, z, step, most, period, 0, false)
		@Suppress("DEPRECATION")
		val there = octave.noise(by.x + 8 * (by.which + 1) * APART, y, by.z, step, most)
		return if (by.much >= 1.0) there else by.mixed(there, foldedOctave(octave, x, y, z, step, most, period, 0, false))
	}

	/** How many of its cells go in a [period] of that many (at least one). */
	private fun cells(period: Double): Long = maxOf(1L, round(period).toLong())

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
