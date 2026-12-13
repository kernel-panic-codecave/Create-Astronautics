package net.kernelpanicsoft.astronautics.world

import kotlin.math.exp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI
import com.mojang.serialization.MapCodec
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.biome.Climate
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.util.RandomSource
import net.minecraft.world.level.levelgen.NoiseRouter
import net.minecraft.world.level.levelgen.PositionalRandomFactory
import net.minecraft.world.level.levelgen.blending.Blender
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.level.levelgen.synth.BlendedNoise
import kotlin.math.sqrt

/**
 * A planet's terrain, from whatever generates the overworld (vanilla's density functions, or a pack's: Terralith,
 * Tectonic), made to suit a planet's level (docs/space.md): never its settings replaced, only its noises' sampling.
 *
 * - **Seamless**: the level is a square that wraps both ways (StitchedSquare.WRAP). Across a [Shape.band] at the
 *   square's far edges, things are blended with themselves one side's width back: at the edge they're exactly what
 *   they are at the opposite edge, so they meet. Everywhere else they're untouched (the level never reaches past its
 *   square: the chunk caches keep working).
 *   - The terrain (whatever's interpolated: the final density, noodle caves) as a whole, its density blended linearly,
 *     at the generator's cell corners: one landscape morphs into the other across the band, as vanilla blends new
 *     chunks into old. (Blending its noises one by one instead makes a third landscape in the band, belonging to
 *     neither side, that snaps to the far one in its last few blocks: terrain isn't linear in its noises.)
 *   - Everything else (climate for the biomes, aquifers', veins' noises) noise leaf by leaf, whatever tree a pack
 *     builds round them, keeping each noise's spread.
 * - **Climate to the planet's size**: the climate noises ([Shape.climateNoises]: temperature, humidity, continents,
 *   erosion, ridges) sampled [Shape.climateScale] times faster across, so continents and the biome layout fit a smaller
 *   world, wherever they're used (biomes, terrain splines, a pack's functions) and so they agree.
 */
object PlanetNoise {
	/**
	 * A planet level's rectangle ([centreX], [centreZ], [half] east and west, [halfZ] north and south: a planet's twice as
	 * wide as it's high, as its globe's map is, so its ground's in proportion east-west and north-south alike at its
	 * equator; a square's the same either way), the band at its far edges that's blended
	 * across ([band] blocks), how much faster its climate varies ([climateScale]), which noises are climate, and how far
	 * any of those are moved ([shifts], by noise: its style's, PlanetStyles.Style.shifts; each kept within ±1), and its
	 * [craters], if it has them (its style's).
	 */
	data class Shape(
		val centreX: Int,
		val centreZ: Int,
		val half: Int,
		val band: Int,
		val climateScale: Double,
		val climateNoises: Set<ResourceLocation> = VANILLA_CLIMATE,
		val shifts: Map<ResourceLocation, Double> = emptyMap(),
		val craters: Craters? = null,
		val halfZ: Int = half,
	) {
		/** Its width east-west, and north-south. */
		val side: Int get() = 2 * half
		val sideZ: Int get() = 2 * halfZ

		init {
			// (Positional randoms wrap a whole number of aquifer cells (16 blocks) round: its sides must hold them.)
			require(side % 16 == 0 && sideZ % 16 == 0 && (centreX - half) % 16 == 0 && (centreZ - halfZ) % 16 == 0) { "a planet's rectangle must lie on the 16-block grid" }
		}

		/** How far into the far band a block [offset] from the centre is, east-west, smoothed: 0 before it, 1 at the edge. */
		fun weight(offset: Int): Double = smooth(offset, half)

		/** The same north-south. */
		fun weightZ(offset: Int): Double = smooth(offset, halfZ)

		private fun smooth(offset: Int, half: Int): Double {
			val t = ((offset - (half - band)).toDouble() / band).coerceIn(0.0, 1.0)
			return t * t * (3.0 - 2.0 * t)
		}

		/**
		 * A noise of no mean sampled seamlessly at noise coordinates [x], [z], which are [scale] times a block's: blended
		 * as [Seamless] does (with its value a side's width back, keeping its spread), by [sample] at noise coordinates.
		 */
		fun blend(x: Double, z: Double, scale: Double, sample: (Double, Double) -> Double): Double {
			val wx = weight(kotlin.math.floor(x / scale).toInt() - centreX)
			val wz = weightZ(kotlin.math.floor(z / scale).toInt() - centreZ)
			if (wx == 0.0 && wz == 0.0) return sample(x, z)
			var sum = 0.0
			var squares = 0.0
			for (a in 0..1) for (b in 0..1) {
				val w = (if (a == 0) 1.0 - wx else wx) * (if (b == 0) 1.0 - wz else wz)
				if (w == 0.0) continue
				sum += w * sample(x - a * scale * side, z - b * scale * sideZ)
				squares += w * w
			}
			return sum / sqrt(squares)
		}

		/** [base] with its x and z wrapped round the rectangle, [cell] blocks a unit: what's past one edge is what's at the other. */
		fun wrapped(base: PositionalRandomFactory, cell: Int): PositionalRandomFactory =
			WrappedRandom(base, Math.floorDiv(centreX - half, cell), Math.floorDiv(centreZ - halfZ, cell), side / cell, sideZ / cell)

		/** Whether [box] (inclusive) lies inside the rectangle with [margin] blocks to spare on every side. */
		fun holds(box: BoundingBox, margin: Int): Boolean =
			box.minX() - margin >= centreX - half && box.maxX() + margin < centreX + half &&
				box.minZ() - margin >= centreZ - halfZ && box.maxZ() + margin < centreZ + halfZ
	}

	/** Vanilla's climate noises (Terralith uses them too). */
	val VANILLA_CLIMATE: Set<ResourceLocation> = setOf("temperature", "vegetation", "continentalness", "erosion", "ridge")
		.map { ResourceLocation.withDefaultNamespace(it) }.toSet()

	/** [router] (wired: its noises made) for a planet of [shape]. */
	fun router(router: NoiseRouter, shape: Shape, seed: Long = 0L): NoiseRouter = router.mapAll(Wrapper(shape, seed))

	/** [sampler] (the biome source's climate) for a planet of [shape]. */
	fun sampler(sampler: Climate.Sampler, shape: Shape, seed: Long = 0L): Climate.Sampler {
		val wrap = Wrapper(shape, seed)
		return Climate.Sampler(
			Latitude(sampler.temperature().mapAll(wrap), shape, Latitude.TEMPERATURE),
			Latitude(sampler.humidity().mapAll(wrap), shape, Latitude.HUMIDITY), sampler.continentalness().mapAll(wrap),
			sampler.erosion().mapAll(wrap), sampler.depth().mapAll(wrap), sampler.weirdness().mapAll(wrap), sampler.spawnTarget(),
		)
	}

	/** Wraps each noise leaf (scaled first if it's a climate noise) to be seamless. */
	private class Wrapper(val shape: Shape, seed: Long) : DensityFunction.Visitor {
		/** Its craters' field (from the planet's [seed]), if it has craters. */
		private val craters = shape.craters?.field(shape, seed)

		override fun apply(function: DensityFunction): DensityFunction = when (function) {
			// (Its heights, raised by its craters: the terrain's and the climate's depth alike, so a crater's floor is
			// still the surface to its biomes.)
			is DensityFunctions.YClampedGradient -> craters?.let { Craters.Gradient(function, it) } ?: function
			// (What's interpolated: blended as a whole, its leaves' own blending taken off.)
			is DensityFunctions.Marker -> when (function.type()) {
				DensityFunctions.Marker.Type.Interpolated ->
					DensityFunctions.interpolated(Seamless(function.wrapped().mapAll { if (it is Seamless) it.inner else it }, shape, linear = true))
				else -> function
			}
			is DensityFunctions.Noise -> shifted(function.noise(), Seamless(
				if (isClimate(function.noise())) ScaledNoise(function.noise(), function.xzScale() * shape.climateScale, function.yScale()) else function, shape))
			is DensityFunctions.ShiftedNoise -> shifted(function.noise(), Seamless(
				if (isClimate(function.noise())) ScaledShiftedNoise(function.shiftX(), function.shiftY(), function.shiftZ(),
					function.xzScale() * shape.climateScale, function.yScale(), function.noise()) else function, shape))
			is DensityFunctions.Shift, is DensityFunctions.ShiftA, is DensityFunctions.ShiftB,
			is DensityFunctions.WeirdScaledSampler, is BlendedNoise -> Seamless(function, shape)
			else -> function
		}

		private fun isClimate(noise: DensityFunction.NoiseHolder): Boolean =
			noise.noiseData().unwrapKey().map { it.location() in shape.climateNoises }.orElse(false)

		/**
		 * [sampled] ([noise]'s) moved by the planet's shift for it, if it has one, and kept within ±1 (so continents
		 * sunk far don't reach vanilla's mushroom islands', under −1.05).
		 */
		private fun shifted(noise: DensityFunction.NoiseHolder, sampled: DensityFunction): DensityFunction {
			val shift = noise.noiseData().unwrapKey().map { shape.shifts[it.location()] }.orElse(null) ?: return sampled
			return DensityFunctions.add(sampled, DensityFunctions.constant(shift)).clamp(-1.0, 1.0)
		}
	}

	/**
	 * A sample a [Seamless] wrapper takes a side's width over: what's inside it isn't blended again (its raw value there).
	 * Never one in place: inside the chunk being made, the chunk's caches would answer it with what they hold for
	 * ordinary lookups there (blended), and ordinary lookups with what they'd cached for it.
	 */
	private class Across(val x: Int, val y: Int, val z: Int, val blend: Blender) : DensityFunction.FunctionContext {
		constructor(base: DensityFunction.FunctionContext, dx: Int, dz: Int) : this(base.blockX() + dx, base.blockY(), base.blockZ() + dz, base.getBlender())

		override fun blockX(): Int = x
		override fun blockY(): Int = y
		override fun blockZ(): Int = z
		override fun getBlender(): Blender = blend
	}

	/**
	 * [inner], blended at the square's far edges with itself a side's width back (and in the far corner, all four):
	 * Σ wᵢ f(xᵢ) / √(Σ wᵢ²), so a noise of no mean keeps its spread through the band ([linear]: Σ wᵢ f(xᵢ), for
	 * what isn't a noise of no mean, as density); smoothstep weights. The sample in
	 * place is an ordinary one (what's inside blends too); those a width over are raw ([Across]). At the edge only
	 * the one over counts, as it does just inside the opposite edge, where nothing blends: the two meet.
	 */
	private class Seamless(val inner: DensityFunction, val shape: Shape, val linear: Boolean = false) : DensityFunction {
		override fun compute(context: DensityFunction.FunctionContext): Double {
			if (context is Across) return inner.compute(context)
			val wx = weight(context.blockX() - shape.centreX)
			val wz = shape.weightZ(context.blockZ() - shape.centreZ)
			if (wx == 0.0 && wz == 0.0) return inner.compute(context)
			var sum = 0.0
			var squares = 0.0
			for (a in 0..1) for (b in 0..1) {
				val w = (if (a == 0) 1.0 - wx else wx) * (if (b == 0) 1.0 - wz else wz)
				if (w == 0.0) continue
				// (Here, as ever: inside a chunk, its caches answer it as everything else there. A side's width over:
				// raw, outside any chunk being made, so computed straight.)
				sum += w * inner.compute(if (a == 0 && b == 0) context else Across(context, -a * shape.side, -b * shape.sideZ))
				squares += w * w
			}
			return if (linear) sum else sum / sqrt(squares)
		}

		private fun weight(offset: Int): Double = shape.weight(offset)

		override fun fillArray(array: DoubleArray, provider: DensityFunction.ContextProvider) = provider.fillAllDirectly(array, this)
		override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction = visitor.apply(Seamless(inner.mapAll(visitor), shape, linear))

		// (Linear: within its own bounds. Else the spread kept can stretch a value up to twice, in the far corner.)
		override fun minValue(): Double = if (linear) inner.minValue() else 2.0 * minOf(inner.minValue(), 0.0) + maxOf(inner.minValue(), 0.0)
		override fun maxValue(): Double = if (linear) inner.maxValue() else 2.0 * maxOf(inner.maxValue(), 0.0) + minOf(inner.maxValue(), 0.0)
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = KeyDispatchDataCodec.of(MapCodec.unit(this))
	}

	/** Positional randoms ([base]) whose x and z wrap round [period] units from [minX], [minZ]. */
	private class WrappedRandom(val base: PositionalRandomFactory, val minX: Int, val minZ: Int, val period: Int, val periodZ: Int) : PositionalRandomFactory {
		override fun at(x: Int, y: Int, z: Int): RandomSource = base.at(Math.floorMod(x - minX, period) + minX, y, Math.floorMod(z - minZ, periodZ) + minZ)
		override fun fromHashOf(name: String): RandomSource = base.fromHashOf(name)
		override fun fromSeed(seed: Long): RandomSource = base.fromSeed(seed)
		override fun parityConfigString(builder: StringBuilder) = base.parityConfigString(builder)
	}

	/** A climate noise sampled [xzScale] (its own times the planet's) across: as vanilla's Noise. */
	/**
	 * A climate noise [inner] with its planet's latitudes in it: the square's north-south (z) across, from the north pole
	 * at its north edge to the south pole at its south one (as its globe has it). [kind] says how: its noise kept in part
	 * ([Kind.keep]), and its latitude's share added ([Kind.of]): temperature hot at the equator and cold at the poles;
	 * humidity wet in the tropics and between the mid latitudes and the poles, dry where the subtropics' and the poles'
	 * air comes down. Both the same at either pole, so the north and south edges still meet seamlessly.
	 */
	private class Latitude(val inner: DensityFunction, val shape: Shape, val kind: Kind) : DensityFunction {
		class Kind(val keep: Double, val of: (Double) -> Double)

		override fun compute(context: DensityFunction.FunctionContext): Double {
			val latitude = PI / 2 * (shape.centreZ - context.blockZ()).toDouble() / shape.halfZ
			return kind.keep * inner.compute(context) + kind.of(latitude)
		}

		override fun fillArray(array: DoubleArray, provider: DensityFunction.ContextProvider) = provider.fillAllDirectly(array, this)
		override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction = visitor.apply(Latitude(inner.mapAll(visitor), shape, kind))
		override fun minValue(): Double = kind.keep * inner.minValue() - 1.0
		override fun maxValue(): Double = kind.keep * inner.maxValue() + 1.0
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = KeyDispatchDataCodec.of(MapCodec.unit(this))

		companion object {
			/**
			 * Two fifths of the noise, and by latitude: warm at the equator (0.45: vanilla's warm biomes, jungles where
			 * it's wet), hottest in a belt round 25° (near 0.6: vanilla's hottest, all desert, where it's dry too), cool
			 * at 45° and cold from 60° (below −0.45: vanilla's snowy biomes) to the poles (−0.75).
			 */
			val TEMPERATURE = Kind(0.4) { latitude ->
				val belt = (abs(latitude) - SUBTROPICS) / (PI / 18)
				0.45 - 1.2 * sin(latitude).let { s -> s * s } + 0.35 * exp(-belt * belt)
			}

			/** Where the subtropics' hot, dry belt is: 25° from the equator. */
			private const val SUBTROPICS = 25.0 * PI / 180

			/** Most of the noise, and ±0.35 by latitude: wet at the equator and 60°, dry at 30° and the poles. */
			val HUMIDITY = Kind(0.65) { 0.35 * cos(6 * it) }
		}
	}

	private class ScaledNoise(val noise: DensityFunction.NoiseHolder, val xzScale: Double, val yScale: Double) : DensityFunction {
		override fun compute(context: DensityFunction.FunctionContext): Double =
			noise.getValue(context.blockX() * xzScale, context.blockY() * yScale, context.blockZ() * xzScale)

		override fun fillArray(array: DoubleArray, provider: DensityFunction.ContextProvider) = provider.fillAllDirectly(array, this)
		override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction = visitor.apply(this)
		override fun minValue(): Double = -maxValue()
		override fun maxValue(): Double = noise.maxValue()
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = KeyDispatchDataCodec.of(MapCodec.unit(this))
	}

	/** A shifted climate noise sampled [xzScale] across: as vanilla's ShiftedNoise (its shifts unscaled: a few blocks' jitter). */
	private class ScaledShiftedNoise(
		val shiftX: DensityFunction, val shiftY: DensityFunction, val shiftZ: DensityFunction,
		val xzScale: Double, val yScale: Double, val noise: DensityFunction.NoiseHolder,
	) : DensityFunction {
		override fun compute(context: DensityFunction.FunctionContext): Double = noise.getValue(
			context.blockX() * xzScale + shiftX.compute(context),
			context.blockY() * yScale + shiftY.compute(context),
			context.blockZ() * xzScale + shiftZ.compute(context),
		)

		override fun fillArray(array: DoubleArray, provider: DensityFunction.ContextProvider) = provider.fillAllDirectly(array, this)
		override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction =
			visitor.apply(ScaledShiftedNoise(shiftX.mapAll(visitor), shiftY.mapAll(visitor), shiftZ.mapAll(visitor), xzScale, yScale, noise))

		override fun minValue(): Double = -maxValue()
		override fun maxValue(): Double = noise.maxValue()
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = KeyDispatchDataCodec.of(MapCodec.unit(this))
	}
}
