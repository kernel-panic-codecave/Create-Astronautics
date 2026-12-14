package net.kernelpanicsoft.astronautics.space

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
 * Safe to use from several threads at once, each with its own guess.
 */
class ColumnSampler(val generator: ChunkGenerator, val state: RandomState) {
	/** A column: its ground's [top], the [fluid] lying on it (null for none) up to [fluidTop], and its [biome]'s name. */
	class Column(val top: Int, val fluid: BlockState?, val fluidTop: Int, val biome: String)

	private val settings = (generator as? NoiseBasedChunkGenerator)?.generatorSettings()?.value()
	val minY = generator.minY
	val maxY = minY + generator.genDepth - 1
	private val heights = LevelHeightAccessor.create(minY, generator.genDepth)
	private val density = (generator as? NoiseBasedChunkGenerator)?.let { state.router().finalDensity() }
	private val sampler = state.sampler()
	private val biomes = generator.biomeSource
	private val netherAug = generator.genDepth == 256 && generator.seaLevel == 144

	/**
	 * The column at [x], [z]; [guess] (one element: the last column's ground, near this one's; set to this one's) starts
	 * the search.
	 */
	fun sample(x: Int, z: Int, guess: IntArray): Column {
		var fluid: BlockState? = null
		var fluidTop = 0
		val top = if (density != null) {
			// (The ground: from air above the last column's (up in long strides while it's solid: past any cave), down to
			// the first solid, then to the block.)
			fun solid(y: Int) = density.compute(DensityFunction.SinglePointContext(x, y, z)) > 0.0
			var y = guess[0] + 40
			while (y < maxY && solid(y)) y += 40
			while (y > minY && !solid(y)) y -= 8
			var top = y
			for (k in 1..7) if (solid(y + k)) top = y + k
			guess[0] = top
			val sea = if (netherAug) {
				if (top >= 127) Blocks.LAVA.defaultBlockState() to 144 else Blocks.LAVA.defaultBlockState() to -54
			} else {
				val lavaLevel = minOf(-54, generator.seaLevel)
				if (top + 1 < lavaLevel) Blocks.LAVA.defaultBlockState() to lavaLevel else settings!!.defaultFluid() to generator.seaLevel
			}
			if (top + 1 < sea.second && !sea.first.isAir) { fluid = sea.first; fluidTop = sea.second - 1 }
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
			y
		}
		val biome = biomes.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(maxOf(top, generator.seaLevel)), QuartPos.fromBlock(z), sampler)
			.unwrapKey().map { it.location().toString() }.orElse("minecraft:plains")
		return Column(top, fluid, fluidTop, biome)
	}
}
