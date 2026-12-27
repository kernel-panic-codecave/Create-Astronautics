package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.PlanetTagged
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.biome.Climate
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.world.level.levelgen.RandomState

/**
 * A generator's functions ([state]'s) for ground read a column at a time (ColumnSampler, SurfaceProbe), one thread's
 * own: what's the same all the way up a column (its continents, erosion, the heights they make) worked out once
 * a column, not at every height asked about, and shared by its ground, its biome and its surface rules. A chunk being made
 * keeps those itself (NoiseChunk's caches, where the functions are marked for them); outside one the marks do nothing. The
 * same functions, so the same ground, whatever pack they're from.
 */
class ColumnNoise(state: RandomState) : DensityFunction.Visitor {
	private val shape = PlanetSurfaces.shapeOf(state)

	/** What's been made of each function, so one that's in several places is still one, and kept once. */
	private val made = HashMap<DensityFunction, DensityFunction>()

	private val router = state.router()

	/** Its ground: solid above 0. */
	val density: DensityFunction = router.finalDensity().mapAll(this)

	/** Its ground roughly, no lumps in it: what its surface rules go by ([preliminary]). */
	private val rough: DensityFunction = router.initialDensityWithoutJaggedness().mapAll(this)

	/** Its climate, as [state]'s own sampler has it. */
	val climate: Climate.Sampler = state.sampler().let { own ->
		fun kept(function: DensityFunction): DensityFunction = function.mapAll(this).let { if (it is Kept || !level(it)) it else Kept(it) }
		Climate.Sampler(kept(router.temperature()), kept(router.vegetation()), kept(router.continents()), kept(router.erosion()), router.depth().mapAll(this),
			kept(router.ridges()), own.spawnTarget()).also { (it as Any as PlanetTagged).`astronautics$setPlanet`((own as Any as PlanetTagged).`astronautics$planet`()) }
	}

	override fun apply(function: DensityFunction): DensityFunction = made.getOrPut(function) {
		if (function !is DensityFunctions.Marker) return@getOrPut function
		when (function.type()) {
			DensityFunctions.Marker.Type.FlatCache, DensityFunctions.Marker.Type.Cache2D -> function.wrapped().let { it as? Kept ?: Kept(it) }
			// (Made anew without its planet's tag, so blended across its edges by what a chunk's is.)
			DensityFunctions.Marker.Type.Interpolated -> if (shape == null) function else PlanetNoise.seamless(function.wrapped(), shape)
			else -> function
		}
	}

	/** Whether [function]'s the same at every height, as far as a few places tell (a pack's climate might not be). */
	private fun level(function: DensityFunction): Boolean = (0 until 4).all { i ->
		val x = 40_009 * i - 60_000; val z = 30_011 * i - 50_000
		val low = function.compute(DensityFunction.SinglePointContext(x, -40, z))
		low == function.compute(DensityFunction.SinglePointContext(x, 92, z)) && low == function.compute(DensityFunction.SinglePointContext(x, 248, z))
	}

	/** The ground's rough height at [x], [z], as NoiseChunk.preliminarySurfaceLevel finds it: down from [top] by [step] to [bottom]; Int.MAX_VALUE for none. */
	fun preliminary(x: Int, z: Int, bottom: Int, top: Int, step: Int): Int {
		var y = top
		while (y >= bottom) {
			if (rough.compute(DensityFunction.SinglePointContext(x, y, z)) > PRELIMINARY) return y
			y -= step
		}
		return Int.MAX_VALUE
	}

	/** [inner], what it was at the last column asked about kept. */
	private class Kept(val inner: DensityFunction) : DensityFunction {
		private var x = Int.MIN_VALUE
		private var z = Int.MIN_VALUE
		private var value = 0.0

		override fun compute(context: DensityFunction.FunctionContext): Double {
			// (Another kind of context may be asking for something else of it: PlanetNoise's, blending over an edge.)
			if (context !is DensityFunction.SinglePointContext) return inner.compute(context)
			if (context.blockX() != x || context.blockZ() != z) {
				value = inner.compute(context)
				x = context.blockX(); z = context.blockZ()
			}
			return value
		}

		override fun fillArray(array: DoubleArray, provider: DensityFunction.ContextProvider) = provider.fillAllDirectly(array, this)
		override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction = visitor.apply(Kept(inner.mapAll(visitor)))
		override fun minValue(): Double = inner.minValue()
		override fun maxValue(): Double = inner.maxValue()
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = inner.codec()
	}

	private companion object {
		/** How dense the rough ground is where it's ground (the game's own). */
		const val PRELIMINARY = 0.390625
	}
}
