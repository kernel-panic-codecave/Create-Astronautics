package net.kernelpanicsoft.astronautics.world

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.util.Mth
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Impact craters on an airless world: a field of them over a planet's square, as a height ([height]) laid on its
 * terrain ([Gradient]). Each a bowl ([depth] of its radius deep below the ground round it), a raised rim ([rim] of its
 * radius), and its ejecta thinning out to three radii; in [octaves] sizes, each a third the last's and nine times as
 * many, the biggest up to [radius] blocks across their cells [spacing] blocks apart, a crater in a cell by [chance].
 * Seamless round the planet: its cells wrap with the square.
 */
data class Craters(
	val spacing: Int,
	val radius: Double,
	val depth: Double = 0.35,
	val rim: Double = 0.07,
	val chance: Double = 0.6,
	val octaves: Int = 3,
) {
	init {
		require(radius <= 0.4 * spacing) { "a crater's radius is at most 0.4 of its cells' spacing (its ejecta stay within two cells)" }
	}

	/** The field of these craters over [shape]'s square, from [seed]. */
	fun field(shape: PlanetNoise.Shape, seed: Long): Field = Field(this, shape, seed)

	/** How far the ground is raised (down, in a crater) at each column of a planet's square. */
	class Field(val craters: Craters, val shape: PlanetNoise.Shape, val seed: Long) {
		/**
		 * Each size: its cells east-west and north-south across the rectangle (whole numbers of them, so they wrap), and
		 * its biggest radius.
		 */
		private val sizes = (0 until craters.octaves).map { k ->
			val spacing = craters.spacing / Math.pow(3.0, k.toDouble())
			// (On a ground that folds, a whole number to half of it, and the same as far round north to south: its lattice
			// then on itself turned half round about a corner.)
			val folded = 2 * max(1, (shape.half / spacing).roundToInt())
			if (shape.folded) Size(folded, folded, craters.radius / Math.pow(3.0, k.toDouble()))
			else Size(max(1, (shape.side / spacing).roundToInt()), max(1, (shape.sideZ / spacing).roundToInt()), craters.radius / Math.pow(3.0, k.toDouble()))
		}

		/** How far out from a corner (of [WholeNoise.Corner]'s reach) craters are its own. */
		private val OWN = 0.8

		private class Size(val cells: Int, val cellsZ: Int, val biggest: Double)

		// (A few hundred columns recently asked for, per thread: the gradients ask for the same column many times.)
		private val cache = ThreadLocal.withInitial { LongArray(512) { Long.MIN_VALUE } to DoubleArray(512) }

		fun height(x: Int, z: Int): Double {
			val key = (x.toLong() shl 32) or (z.toLong() and 0xffffffffL)
			val (keys, values) = cache.get()
			val slot = ((key * -0x61c8864680b583ebL) ushr 55).toInt()
			if (keys[slot] == key) return values[slot]
			val h = compute(x, z)
			keys[slot] = key
			values[slot] = h
			return h
		}

		private fun compute(x: Int, z: Int): Double {
			val side = shape.side
			val folded = shape.folded
			val sideZ = if (folded) side else shape.sideZ
			val u = Math.floorMod(if (folded) x else x - (shape.centreX - shape.half), side).toDouble()
			val v = Math.floorMod(if (folded) z else z - (shape.centreZ - shape.halfZ), sideZ).toDouble()
			var h = 0.0
			// (By a corner a folding ground turns about: those with their middles near it laid on the globe round it, round there.)
			val by = if (folded) WholeNoise.Corner.by(x.toDouble(), z.toDouble(), side.toDouble()) else null
			if (by != null) h += round(by)
			for ((octave, size) in sizes.withIndex()) {
				val biggest = size.biggest
				val cell = side.toDouble() / size.cells
				val cellZ = sideZ.toDouble() / size.cellsZ
				val ci = (u / cell).toInt()
				val cj = (v / cellZ).toInt()
				for (di in -2..2) for (dj in -2..2) {
					val i = Math.floorMod(ci + di, size.cells)
					val j = Math.floorMod(cj + dj, size.cellsZ)
					// (Each cell and the one it's turned onto are one: its crater the first's, turned round in the second.)
					val i2 = Math.floorMod(size.cells / 2 - 1 - i, size.cells)
					val j2 = Math.floorMod(size.cellsZ / 2 - 1 - j, size.cellsZ)
					if (folded && i == i2 && j == j2) continue
					val turned = folded && (j2 < j || j2 == j && i2 < i)
					val r = if (turned) random(octave, i2, j2) else random(octave, i, j)
					if (unit(r, 0) >= craters.chance) continue
					val radius = biggest * (0.35 + 0.65 * unit(r, 1))
					// (Its centre in its cell; the way to it the short way round the square.)
					val cx = (i + if (turned) 1.0 - unit(r, 2) else unit(r, 2)) * cell
					val cz = (j + if (turned) 1.0 - unit(r, 3) else unit(r, 3)) * cellZ
					if (by != null && (WholeNoise.Corner.by(cx, cz, side.toDouble())?.out(side.toDouble()) ?: 1.0) < OWN) continue
					val dx = wrap(u - cx, side.toDouble())
					val dz = wrap(v - cz, sideZ.toDouble())
					val d = sqrt(dx * dx + dz * dz) / radius
					if (d >= 3.0) continue
					h += radius * profile(d)
				}
			}
			return h
		}

		/** How far the ground's raised by the craters round a corner, at [by] by it. */
		private fun round(by: WholeNoise.Corner): Double {
			val within = OWN * kotlin.math.sqrt(0.5) * net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap.SQUASHED * shape.half
			var h = 0.0
			for ((octave, size) in sizes.withIndex()) {
				val cell = shape.side.toDouble() / size.cells
				val ci = kotlin.math.floor(by.x / cell).toInt()
				val cj = kotlin.math.floor(by.z / cell).toInt()
				for (i in ci - 2..ci + 2) for (j in cj - 2..cj + 2) {
					val r = random(octave + sizes.size * (by.which + 1), i, j)
					if (unit(r, 0) >= craters.chance) continue
					val cx = (i + unit(r, 2)) * cell
					val cz = (j + unit(r, 3)) * cell
					if (cx * cx + cz * cz >= within * within) continue
					val radius = size.biggest * (0.35 + 0.65 * unit(r, 1))
					val d = sqrt((by.x - cx) * (by.x - cx) + (by.z - cz) * (by.z - cz)) / radius
					if (d < 3.0) h += radius * profile(d)
				}
			}
			return h
		}

		/** A crater's height at [d] of its radius from its middle, in radii: bowl, rim, ejecta. */
		private fun profile(d: Double): Double {
			val rim = craters.rim
			return if (d < 1.0) rim - (craters.depth + rim) * (1.0 - d * d)
			// (Falling as the cube of the distance, reaching nothing at three radii.)
			else rim * (1.0 / (d * d * d) - 1.0 / 27.0) * 27.0 / 26.0
		}

		private fun wrap(d: Double, side: Double): Double = d - side * Math.round(d / side)

		private fun random(octave: Int, i: Int, j: Int): Long {
			var r = seed xor (octave * 0x9E3779B97F4A7C15uL.toLong()) xor (i * 0x632BE59BD9B4E019L) xor (j * 0x8CB92BA72F3D8DD7uL.toLong())
			r = (r xor (r ushr 33)) * -0xae502812aa7333L
			r = (r xor (r ushr 33)) * -0x3b314601e57a13adL
			return r xor (r ushr 33)
		}

		/** The [n]th of a few numbers in [0, 1) from [r]. */
		private fun unit(r: Long, n: Int): Double {
			var s = r + n * 0x9E3779B97F4A7C15uL.toLong()
			s = (s xor (s ushr 30)) * -0x40a7b892e31b1a47L
			s = (s xor (s ushr 27)) * -0x6b2fb644ecceee15L
			s = s xor (s ushr 31)
			return (s ushr 11) * (1.0 / (1L shl 53))
		}
	}

	/**
	 * [gradient] (one of the terrain's heights: its depth, its slides) read with the ground raised by [field] in each
	 * column: what was at y is at y + h. Its x and z untouched, so the noise chunk's caches and interpolation work as
	 * they did.
	 */
	class Gradient(val gradient: DensityFunctions.YClampedGradient, val field: Field) : DensityFunction.SimpleFunction {
		override fun compute(context: DensityFunction.FunctionContext): Double =
			Mth.clampedMap(context.blockY() - field.height(context.blockX(), context.blockZ()),
				gradient.fromY().toDouble(), gradient.toY().toDouble(), gradient.fromValue(), gradient.toValue())

		override fun minValue(): Double = gradient.minValue()
		override fun maxValue(): Double = gradient.maxValue()
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = KeyDispatchDataCodec.of(MapCodec.unit(this))
	}

	companion object {
		val CODEC: Codec<Craters> = RecordCodecBuilder.create { instance ->
			instance.group(
				Codec.intRange(16, 4096).fieldOf("spacing").forGetter(Craters::spacing),
				Codec.doubleRange(2.0, 1600.0).fieldOf("radius").forGetter(Craters::radius),
				Codec.doubleRange(0.0, 2.0).optionalFieldOf("depth", 0.35).forGetter(Craters::depth),
				Codec.doubleRange(0.0, 1.0).optionalFieldOf("rim", 0.07).forGetter(Craters::rim),
				Codec.doubleRange(0.0, 1.0).optionalFieldOf("chance", 0.6).forGetter(Craters::chance),
				Codec.intRange(1, 5).optionalFieldOf("octaves", 3).forGetter(Craters::octaves),
			).apply(instance, ::Craters)
		}
	}
}
