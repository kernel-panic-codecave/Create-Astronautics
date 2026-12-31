package net.kernelpanicsoft.astronautics.space

import net.kernelpanicsoft.astronautics.physics.land.Land
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.kernelpanicsoft.astronautics.world.Vulkan
import net.minecraft.core.QuartPos
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.RandomState

/**
 * A planet's ground read from its generator without making a chunk (GlobeMaps' globes, LodTiles' far terrain): at a
 * column, the ground's height, the fluid lying on it if any (and how high), and its biome. For a noise generator, the
 * ground where its final density turns solid, searched down from the air above (so a cave can't be met before the
 * ground), and over it the fluid its picker puts there (its default fluid up to its sea, lava deep down; none where its
 * default fluid's air: a dry world's basins stay dry); any other generator's own column (ChunkGenerator.getBaseColumn).
 * Safe to use from several threads at once, each with its own guess (and its own of the generator's functions: [noise]).
 */
class ColumnSampler(val generator: ChunkGenerator, val state: RandomState) {
	/**
	 * A column: its ground's [top], the [fluid] lying on it (null for none) up to [fluidTop], and its [biome]'s name; its
	 * blocks ([layers]) where its generator says them itself (null for a noise generator's: its surface rules' to say, SurfaceProbe).
	 */
	class Column(val top: Int, val fluid: BlockState?, val fluidTop: Int, val biome: String, val layers: SurfaceProbe.Layers? = null)

	private val settings = (generator as? NoiseBasedChunkGenerator)?.generatorSettings()?.value()
	val minY = generator.minY
	val maxY = minY + generator.genDepth - 1
	private val heights = LevelHeightAccessor.create(minY, generator.genDepth)
	private val own: ThreadLocal<ColumnNoise>? = if (generator is NoiseBasedChunkGenerator) ThreadLocal.withInitial { ColumnNoise(state) } else null

	/** The asking thread's own of the generator's functions; null for a generator that has none. */
	val noise: ColumnNoise? get() = own?.get()
	private val biomes = generator.biomeSource

	/** Its ground as a function of the place, if it's that (the Realistic world type): no search for it. */
	val land = PlanetSurfaces.land(state)
	private val vulkan = settings?.let(Vulkan::`is`) == true

	/**
	 * The column at [x], [z]; [guess] (one element: the last column's ground, near this one's; set to this one's) starts
	 * the search.
	 */
	fun sample(x: Int, z: Int, guess: IntArray): Column {
		land?.let { return onLand(it, x, z, biomeAt = ::biomeAt) }
		val density = noise?.density
		var fluid: BlockState? = null
		var fluidTop = 0
		var layers: SurfaceProbe.Layers? = null
		val top = if (density != null) {
			// (The ground: from air above the last column's (up in long strides while it's solid: past any cave), down to
			// the first solid, then to the block.)
			fun at(y: Int) = density.compute(DensityFunction.SinglePointContext(x, y, z))
			// (On worldgen's lattice (8 blocks up): from just over the last column's ground, up while it's solid, then down to
			// the first solid; the block where it turns between that and the air over it, as worldgen interpolates.)
			var y = guess[0].floorDiv(8) * 8 + 8
			var d = at(y)
			while (y < maxY && d > 0.0) { y += 16; d = at(y) }
			var over = d
			y -= 8
			d = at(y)
			while (y > minY && d <= 0.0) { over = d; y -= 8; d = at(y) }
			val top = within(if (d <= 0.0) y else y + minOf(7, (8 * d / (d - over)).toInt()))
			guess[0] = top
			fluidOver(top)?.let { fluid = it.first; fluidTop = it.second }
			top
		} else {
			// (Any other generator: its column as it would make it, down from the top: through a fluid to the ground.)
			val column = generator.getBaseColumn(x, z, heights, state)
			var y = maxY
			while (y > minY && column.getBlock(y).isAir) y--
			val surface = column.getBlock(y)
			if (!surface.fluidState.isEmpty) {
				fluid = surface; fluidTop = y
				while (y > minY && (!column.getBlock(y).fluidState.isEmpty || column.getBlock(y).isAir)) y--
			}
			fun under(depth: Int) = column.getBlock(maxOf(y - depth, minY))
			layers = SurfaceProbe.Layers(under(0), under(2), under(8))
			y
		}
		return Column(top, fluid, fluidTop, biomeAt(x, top, z), layers)
	}

	/** The column at [x], [z] of [land]: its river's water on it, or its seas'. */
	private inline fun onLand(land: PlanetLand, x: Int, z: Int, biomeAt: (Int, Int, Int) -> String): Column {
		val column = land.column(x, z)
		val top = column.top.coerceIn(minY, maxY)
		val wet = settings!!.defaultFluid().takeIf { column.water != Land.NONE && !it.isAir }
		val lava = column.fire?.lava?.takeIf { it != Land.NONE }
		val fluid = if (lava != null) Blocks.LAVA.defaultBlockState() to lava.toInt() - 1 else if (wet != null) wet to column.water.toInt() - 1 else fluidOver(top)
		return Column(top, fluid?.first, fluid?.second ?: 0, biomeAt(x, top, z))
	}

	/** Ground found topped at [top], kept in the world's height; on Vulkan's kind of world never under its crust (its caves are, and the crust's top, whole, falls between the lattice's corners). */
	private fun within(top: Int): Int = top.coerceIn(if (vulkan) Vulkan.CRUST_TOP - 1 else minY, maxY)

	/** The fluid its picker lays over ground topped at [top], and its top (null for none). */
	private fun fluidOver(top: Int): Pair<BlockState, Int>? {
		val sea = if (vulkan) {
			Blocks.LAVA.defaultBlockState() to Vulkan.SEA_LEVEL
		} else {
			val lavaLevel = minOf(-54, generator.seaLevel)
			if (top + 1 < lavaLevel) Blocks.LAVA.defaultBlockState() to lavaLevel else settings!!.defaultFluid() to generator.seaLevel
		}
		return if (top + 1 < sea.second && !sea.first.isAir) sea.first to sea.second - 1 else null
	}

	private fun biomeAt(x: Int, top: Int, z: Int): String =
		biomes.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(maxOf(top, generator.seaLevel)), QuartPos.fromBlock(z), noise?.climate ?: state.sampler())
			.unwrapKey().map { it.location().toString() }.orElse("minecraft:plains")

	/**
	 * A grid of columns [n] a side from ([x0], [z0]), [step] blocks apart (at most a cell of worldgen's lattice: 4), as
	 * worldgen makes them: its density at its lattice's corners (4 blocks across, 8 up), each column's between them
	 * interpolated, its ground where that turns solid from above. The lattice's corners each worked out once. Null for a generator with no density (sample those).
	 */
	fun sampleGrid(x0: Long, z0: Long, step: Int, n: Int): Array<Column>? {
		land?.let { land ->
			val biomeCache = HashMap<Long, String>()
			return Array(n * n) { k ->
				val x = x0 + (k % n) * step; val z = z0 + (k / n) * step
				onLand(land, x.toInt(), z.toInt()) { wx, top, wz -> biomeCache.getOrPut((x.floorDiv(4L) shl 32) xor (z.floorDiv(4L) and 0xFFFFFFFFL)) { biomeAt(wx, top, wz) } }
			}
		}
		val density = noise?.density ?: return null
		val values = HashMap<Long, Double>()
		fun at(lx: Long, ly: Int, lz: Long): Double = values.getOrPut((lx shl 40) xor (lz shl 12) xor (ly.toLong() and 0xFFF)) {
			density.compute(DensityFunction.SinglePointContext((lx * 4).toInt(), ly * 8, (lz * 4).toInt()))
		}
		val lowest = minY.floorDiv(8)
		val highest = maxY.floorDiv(8)
		// (Each lattice column's highest solid corner, found down from over its neighbour's.)
		val tops = HashMap<Long, Int>()
		var guess = generator.seaLevel.floorDiv(8) + 2
		fun latticeTop(lx: Long, lz: Long): Int = tops.getOrPut((lx shl 32) xor (lz and 0xFFFFFFFFL)) {
			var ly = minOf(guess + 1, highest)
			while (ly < highest && at(lx, ly, lz) > 0.0) ly += 2
			while (ly > lowest && at(lx, ly, lz) <= 0.0) ly--
			// (Down a hole, the next is looked for from near its rim still: from its floor, what's beside it would be found under its roof.)
			guess = maxOf(ly, guess - 1)
			ly
		}
		val biomeCache = HashMap<Long, String>()
		return Array(n * n) { k ->
			val x = x0 + (k % n) * step
			val z = z0 + (k / n) * step
			val lx = x.floorDiv(4L); val lz = z.floorDiv(4L)
			val fx = (x - lx * 4) / 4.0; val fz = (z - lz * 4) / 4.0
			fun lerp2(ly: Int): Double {
				val a = at(lx, ly, lz) + (at(lx + 1, ly, lz) - at(lx, ly, lz)) * fx
				val b = at(lx, ly, lz + 1) + (at(lx + 1, ly, lz + 1) - at(lx, ly, lz + 1)) * fx
				return a + (b - a) * fz
			}
			// (Down from over the highest of its corners' columns, cell by cell, to where it turns solid.)
			var ly = maxOf(latticeTop(lx, lz), latticeTop(lx + 1, lz), latticeTop(lx, lz + 1), latticeTop(lx + 1, lz + 1)) + 1
			var upper = lerp2(minOf(ly, highest))
			var top = minY
			while (ly > lowest) {
				val lower = lerp2(ly - 1)
				if (lower > 0.0 || upper > 0.0) {
					var yy = ly * 8
					while (yy >= (ly - 1) * 8) {
						val t = (yy - (ly - 1) * 8) / 8.0
						if (lower + (upper - lower) * t > 0.0) { top = yy; break }
						yy--
					}
					if (top > minY) break
				}
				upper = lower
				ly--
			}
			val wx = x.toInt(); val wz = z.toInt()
			top = within(top)
			val fluid = fluidOver(top)
			val biome = biomeCache.getOrPut((x.floorDiv(4L) shl 32) xor (z.floorDiv(4L) and 0xFFFFFFFFL)) { biomeAt(wx, top, wz) }
			Column(top, fluid?.first, fluid?.second ?: 0, biome)
		}
	}
}
