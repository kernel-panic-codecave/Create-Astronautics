package net.kernelpanicsoft.astronautics.space

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.minecraft.core.Holder
import net.minecraft.core.QuartPos
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.KeyDispatchDataCodec
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.chunk.CarvingMask
import net.minecraft.world.level.chunk.ProtoChunk
import net.minecraft.world.level.chunk.UpgradeData
import net.minecraft.world.level.levelgen.Aquifer
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.world.level.levelgen.GenerationStep
import net.minecraft.world.level.levelgen.LegacyRandomSource
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.WorldgenRandom
import net.minecraft.world.level.levelgen.carver.CarvingContext
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver
import java.util.concurrent.ConcurrentHashMap

/**
 * What's hollow in the top of a planet's far ground (LodTiles), so a cave's mouth far off is one: down to [DEEP] blocks
 * under it, where its generator's density says there's air, its carvers go, or it has a cavern (PlanetLand.cave), worked out
 * without making a chunk. No water in them, and none under any: what's under a sea or a river isn't seen from outside.
 */
class FarCaves(private val level: ServerLevel, private val sampler: ColumnSampler, private val features: FarFeatures) {
	private val generator = sampler.generator as NoiseBasedChunkGenerator
	private val settings = generator.generatorSettings().value()
	private val registries = level.registryAccess()
	private val biomes = registries.registryOrThrow(Registries.BIOME)
	private val heights = LevelHeightAccessor.create(sampler.minY, generator.genDepth)
	private val own = ThreadLocal.withInitial { Noise(sampler.state, settings.noiseSettings().getCellWidth(), settings.noiseSettings().getCellHeight()) }

	/** A chunk's hollow blocks, [tall] of each column's from [low] up. */
	class Chunk(private val low: Int, private val tall: Int) {
		private val bits = LongArray((256 * tall + 63) shr 6)

		private fun at(x: Int, y: Int, z: Int): Int = ((z and 15) * 16 + (x and 15)) * tall + y - low
		fun hollow(x: Int, y: Int, z: Int): Boolean = y >= low && y < low + tall && at(x, y, z).let { bits[it shr 6] ushr it and 1L != 0L }
		fun hollow(x: Int, y: Int, z: Int, yes: Boolean) { if (yes) at(x, y, z).let { bits[it shr 6] = bits[it shr 6] or (1L shl it) } }
	}

	private val chunks = FarFeatures.Kept<Chunk>(3000)

	fun chunk(cx: Int, cz: Int): Chunk = chunks.get(ChunkPos.asLong(cx, cz)) { make(cx, cz) }

	private fun make(cx: Int, cz: Int): Chunk {
		val ground = features.ground(cx, cz)
		val low = maxOf(ground.top.min() - DEEP + 1, sampler.minY + 1)
		val high = ground.top.max()
		val out = Chunk(low, maxOf(high - low + 1, 1))
		if (ground.fluid.all { it != null }) return out
		val carved = carved(cx, cz)
		val noise = own.get()
		val wide = noise.width; val tall = noise.height
		// (A cell of worldgen's lattice at a time: its corners are asked for once.)
		for (z0 in 0 until 16 step wide) for (x0 in 0 until 16 step wide) for (cell in low.floorDiv(tall)..high.floorDiv(tall))
			for (z in z0 until z0 + wide) for (x in x0 until x0 + wide) {
				val k = z * 16 + x
				if (ground.fluid[k] != null) continue
				val top = ground.top[k]
				val cave = ground.caves?.get(k)
				for (y in maxOf(low, top - DEEP + 1, cell * tall)..minOf(top, cell * tall + tall - 1))
					out.hollow(x, y, z, carved.get(x, y, z) || (cave != null && y >= cave.floor && y < cave.roof) ||
						noise.density.compute(DensityFunction.SinglePointContext(cx * 16 + x, y, cz * 16 + z)) <= 0.0)
			}
		return out
	}

	/** What starts in each chunk, by its biome. */
	private val starts = ConcurrentHashMap<Long, List<ConfiguredWorldCarver<*>>>()

	private fun starting(cx: Int, cz: Int): List<ConfiguredWorldCarver<*>> {
		if (starts.size > STARTS) starts.clear()
		return starts.computeIfAbsent(ChunkPos.asLong(cx, cz)) {
			val biome = generator.biomeSource.getNoiseBiome(QuartPos.fromSection(cx), 0, QuartPos.fromSection(cz), sampler.noise?.climate ?: sampler.state.sampler())
			generator.getBiomeGenerationSettings(biome).getCarvers(GenerationStep.Carving.AIR).map { (it as Holder<*>).value() as ConfiguredWorldCarver<*> }
		}
	}

	/** Where the carvers go in a chunk, as NoiseBasedChunkGenerator.applyCarvers has them; through nothing: a chunk of air has none of it changed, only told. */
	private fun carved(cx: Int, cz: Int): CarvingMask {
		val pos = ChunkPos(cx, cz)
		val mask = CarvingMask(generator.genDepth, sampler.minY)
		val empty = ProtoChunk(pos, UpgradeData.EMPTY, heights, biomes, null)
		// (Its noise chunk's only for the ground a carver lays bare: none is here.)
		val context = CarvingContext(generator, registries, heights, null, sampler.state, settings.surfaceRule())
		val dry = Aquifer.createDisabled { _, _, _ -> Aquifer.FluidStatus(sampler.minY, settings.defaultFluid()) }
		val random = WorldgenRandom(LegacyRandomSource(0L))
		for (dx in -REACH..REACH) for (dz in -REACH..REACH) {
			val from = ChunkPos(cx + dx, cz + dz)
			for ((n, carver) in starting(from.x, from.z).withIndex()) {
				random.setLargeFeatureSeed(level.seed + n, from.x, from.z)
				if (carver.isStartChunk(random)) carver.carve(context, empty, { features.ground(cx, cz).biome[0] }, random, dry, from, mask)
			}
		}
		return mask
	}

	/**
	 * A generator's density ([state]'s) under its ground, a block at a time, one thread's own: what a chunk being made reads only
	 * at its lattice's corners ([width] blocks apart, [height] up) and lays between them, the same here. The Realistic world type's own ground
	 * and caverns are left out: known by the column (FarFeatures.Ground).
	 */
	private class Noise(state: RandomState, val width: Int, val height: Int) : DensityFunction.Visitor {
		private val made = HashMap<DensityFunction, DensityFunction>()
		val density: DensityFunction = state.router().finalDensity().mapAll(this)

		override fun apply(function: DensityFunction): DensityFunction = made.getOrPut(function) {
			when {
				function is PlanetLand.Function && (function.part == PlanetLand.Function.Part.GROUND || function.part == PlanetLand.Function.Part.CAVERNS) -> Ground
				function !is DensityFunctions.Marker -> function
				function.type() == DensityFunctions.Marker.Type.Interpolated -> Between(function.wrapped())
				function.type() == DensityFunctions.Marker.Type.FlatCache || function.type() == DensityFunctions.Marker.Type.Cache2D -> ColumnNoise.kept(function.wrapped())
				else -> function.wrapped()
			}
		}

		/** [inner] at the lattice's corners, and between them. */
		private inner class Between(val inner: DensityFunction) : DensityFunction {
			private val corners = Long2DoubleOpenHashMap()
			private val here = DoubleArray(8)
			private var cx = Int.MIN_VALUE; private var cy = 0; private var cz = 0

			private fun corner(x: Int, y: Int, z: Int): Double {
				val key = (x.toLong() and 0x3FFFFFF shl 38) or (z.toLong() and 0x3FFFFFF shl 12) or (y.toLong() and 0xFFF)
				if (corners.containsKey(key)) return corners.get(key)
				if (corners.size > CORNERS) corners.clear()
				return inner.compute(DensityFunction.SinglePointContext(x * width, y * height, z * width)).also { corners.put(key, it) }
			}

			override fun compute(context: DensityFunction.FunctionContext): Double {
				val x = context.blockX().floorDiv(width); val y = context.blockY().floorDiv(height); val z = context.blockZ().floorDiv(width)
				if (x != cx || y != cy || z != cz) {
					// (A column's two together: what's the same all the way up it is worked out once.)
					for (n in 0 until 8) here[n] = corner(x + (n shr 2), y + (n and 1), z + ((n shr 1) and 1))
					cx = x; cy = y; cz = z
				}
				val fx = context.blockX().mod(width) / width.toDouble(); val fy = context.blockY().mod(height) / height.toDouble(); val fz = context.blockZ().mod(width) / width.toDouble()
				fun up(n: Int) = here[n] + (here[n + 1] - here[n]) * fy
				val west = up(0) + (up(2) - up(0)) * fz
				val east = up(4) + (up(6) - up(4)) * fz
				return west + (east - west) * fx
			}

			override fun fillArray(array: DoubleArray, provider: DensityFunction.ContextProvider) = provider.fillAllDirectly(array, this)
			override fun mapAll(visitor: DensityFunction.Visitor): DensityFunction = visitor.apply(Between(inner.mapAll(visitor)))
			override fun minValue(): Double = inner.minValue()
			override fun maxValue(): Double = inner.maxValue()
			override fun codec(): KeyDispatchDataCodec<out DensityFunction> = inner.codec()
		}
	}

	/** Solid, for all its other functions know: they're made to go with one that's not everywhere. */
	private object Ground : DensityFunction.SimpleFunction {
		override fun compute(context: DensityFunction.FunctionContext): Double = 1.0
		override fun minValue(): Double = -1.0
		override fun maxValue(): Double = 1.0
		override fun codec(): KeyDispatchDataCodec<out DensityFunction> = DensityFunctions.zero().codec()
	}

	/** Voxels of air one over another in cell [column] of a tile (LodTiles.CELLS a row): [length] of them from [y] (in voxels of its level) up, the sky's [light] in them. */
	class Hollow(val column: Int, val y: Int, val length: Int, val light: Int)

	/**
	 * What's hollow in a tile of [cells] cells a side, [v] blocks each (1 or 2), from ([x0], [z0]), its ground at [top] (a cell's block), wet or not:
	 * what's open to the air, or to a tile beside it. Lit by the sky as the game's are: straight down as bright, a block aside one less.
	 * At the widest cells whose caves are known ([last]) none goes on past a side of it: there's solid ground drawn there.
	 */
	fun hollows(x0: Int, z0: Int, cells: Int, v: Int, last: Boolean, top: (Int) -> Int, wet: (Int) -> Boolean): List<Hollow> {
		val n = cells * cells
		var least = Int.MAX_VALUE; var most = Int.MIN_VALUE
		for (k in 0 until n) if (!wet(k)) { least = minOf(least, top(k)); most = maxOf(most, top(k)) }
		if (least > most) return emptyList()
		val low = (least - DEEP - v).floorDiv(v)
		val tall = most.floorDiv(v) - low + 2
		val kind = ByteArray(n * tall)
		val light = ByteArray(n * tall) { -1 }
		var any = false
		val grounds = HashMap<Long, Pair<Chunk, IntArray>>()
		for (j in 0 until cells) for (i in 0 until cells) {
			val k = j * cells + i
			if (wet(k)) continue
			val surface = top(k)
			val x = x0 + i * v; val z = z0 + j * v
			val (chunk, tops) = grounds.getOrPut(ChunkPos.asLong(x shr 4, z shr 4)) { chunk(x shr 4, z shr 4) to features.ground(x shr 4, z shr 4).top }
			for (h in tall - 1 downTo 0) {
				val y = (low + h) * v
				if (y > surface) { kind[k * tall + h] = OPEN; continue }
				if (y < surface - DEEP) break
				var hollow = 0; var air = 0
				for (dz in 0 until v) for (dx in 0 until v) for (dy in 0 until v) {
					if (chunk.hollow(x + dx, y + dy, z + dz)) { hollow++; air++ } else if (y + dy > tops[((z + dz) and 15) * 16 + ((x + dx) and 15)]) air++
				}
				if (hollow > 0 && 2 * air >= v * v * v) { kind[k * tall + h] = HOLLOW; any = true }
			}
		}
		if (!any) return emptyList()
		val queue = IntArray(n * tall)
		var end = 0
		fun reach(at: Int, lit: Int) { if (kind[at] == HOLLOW && light[at] < 0) { light[at] = lit.toByte(); queue[end++] = at } }
		for (k in 0 until n) for (h in tall - 1 downTo 0) {
			val at = k * tall + h
			if (kind[at] == SOLID) break
			if (kind[at] == HOLLOW) reach(at, 15)
		}
		if (last) for (k in 0 until n) if (k % cells == 0 || k % cells == cells - 1 || k < cells || k >= n - cells)
			for (h in 0 until tall) if (kind[k * tall + h] == HOLLOW && light[k * tall + h] < 0) kind[k * tall + h] = SOLID
		fun beside(at: Int, what: (Int) -> Unit) {
			val k = at / tall; val i = k % cells; val h = at % tall
			if (i > 0) what(at - tall); if (i < cells - 1) what(at + tall)
			if (k >= cells) what(at - cells * tall); if (k < n - cells) what(at + cells * tall)
			if (h > 0) what(at - 1); if (h < tall - 1) what(at + 1)
		}
		for (at in kind.indices) if (kind[at] == HOLLOW && light[at] < 0) { var open = false; beside(at) { if (kind[it] == OPEN) open = true }; if (open) reach(at, 15 - v) }
		var next = 0
		fun spread() { while (next < end) { val at = queue[next++]; val lit = maxOf(light[at] - v, 0); beside(at) { reach(it, lit) } } }
		spread()
		for (j in 0 until cells) for (i in 0 until cells) if (i == 0 || j == 0 || i == cells - 1 || j == cells - 1) for (h in 0 until tall) reach((j * cells + i) * tall + h, 0)
		spread()
		val out = ArrayList<Hollow>()
		for (k in 0 until n) {
			var h = 0
			while (h < tall) {
				val lit = light[k * tall + h]
				var long = 1
				if (lit >= 0) {
					while (h + long < tall && long < 127 && light[k * tall + h + long] == lit) long++
					out += Hollow(k, low + h, long, lit.toInt())
				}
				h += long
			}
		}
		return out
	}

	companion object {
		/** How far under the ground what's hollow is told of (blocks). */
		const val DEEP = 48

		/** How far off a chunk's carvers start, at most (chunks: the game's own). */
		private const val REACH = 8
		private const val STARTS = 40_000
		private const val CORNERS = 30_000

		private const val SOLID: Byte = 0
		private const val HOLLOW: Byte = 1
		private const val OPEN: Byte = 2
	}
}
