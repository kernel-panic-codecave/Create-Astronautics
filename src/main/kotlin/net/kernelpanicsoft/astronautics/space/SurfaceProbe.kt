package net.kernelpanicsoft.astronautics.space

import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.QuartPos
import net.minecraft.core.Registry
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.ProtoChunk
import net.minecraft.world.level.chunk.UpgradeData
import net.minecraft.world.level.levelgen.Aquifer
import net.minecraft.world.level.levelgen.DensityFunctions
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.NoiseChunk
import net.minecraft.world.level.levelgen.SurfaceRules
import net.minecraft.world.level.levelgen.WorldGenerationContext
import net.minecraft.world.level.levelgen.blending.Blender

/**
 * A dimension's own surface rules asked what lies at the top of a far-terrain sample's column, as worldgen asks them
 * (SurfaceSystem.buildSurface, column by column), without making a chunk: its rules' context over a stand-in chunk whose
 * heights are the samples' (all the rules read of a chunk: whether the ground's steep there), and a noise chunk for the
 * preliminary surface (read at any place). Per column three blocks: its top (depth 1), what's under it (depth 3: the
 * filler), and below that (depth 9). Only for a noise generator (null otherwise: no rules to ask). One a tile, on its
 * thread.
 */
class SurfaceProbe private constructor(private val sampler: ColumnSampler, private val generator: NoiseBasedChunkGenerator, biomes: Registry<Biome>) {
	/** The stand-in chunk: its heights the ones set before each column's asked about (local x, z: 16 × 16). */
	private class Heights(heights: LevelHeightAccessor, biomes: Registry<Biome>) : ProtoChunk(ChunkPos.ZERO, UpgradeData.EMPTY, heights, biomes, null) {
		val top = IntArray(256)
		override fun getHeight(type: Heightmap.Types, x: Int, z: Int): Int = top[(z and 15) * 16 + (x and 15)]
	}

	private val settings = generator.generatorSettings().value()
	private val heights = LevelHeightAccessor.create(sampler.minY, generator.genDepth)
	private val chunk = Heights(heights, biomes)
	private val state = sampler.state
	private val noise = NoiseChunk.forChunk(chunk, state, DensityFunctions.BeardifierMarker.INSTANCE, settings,
		Aquifer.FluidPicker { _, _, _ -> Aquifer.FluidStatus(generator.seaLevel, settings.defaultFluid()) }, Blender.empty())
	private val biomeAt: (BlockPos) -> Holder<Biome> = { p -> generator.biomeSource.getNoiseBiome(QuartPos.fromBlock(p.x), QuartPos.fromBlock(p.y), QuartPos.fromBlock(p.z), state.sampler()) }
	private val context = SurfaceRules.Context(state.surfaceSystem(), state, chunk, noise, biomeAt, biomes, WorldGenerationContext(generator, heights))
	private val rule = settings.surfaceRule().apply(context)
	private val default = settings.defaultBlock()

	/** A column's three blocks: its top, its filler, and below. */
	class Layers(val top: BlockState, val under: BlockState, val deep: BlockState)

	/**
	 * The blocks at column [x], [z], its ground's top at [top] and fluid over it up to [fluidTop] (if [wet]); how steeply
	 * it rises (blocks a block) east ([slopeX]) and south ([slopeZ]), for the rules' steepness.
	 */
	fun layers(x: Int, z: Int, top: Int, wet: Boolean, fluidTop: Int, slopeX: Double, slopeZ: Double): Layers {
		// (The stand-in's heights round the column: its own, and a block either way along its slope.)
		val lx = x and 15; val lz = z and 15
		fun set(dx: Int, dz: Int) {
			val ax = (lx + dx).coerceIn(0, 15); val az = (lz + dz).coerceIn(0, 15)
			chunk.top[az * 16 + ax] = top + Math.round(slopeX * (ax - lx) + slopeZ * (az - lz)).toInt()
		}
		set(0, 0); set(-1, 0); set(1, 0); set(0, -1); set(0, 1)
		context.updateXZ(x, z)
		val water = if (wet) fluidTop + 1 else Int.MIN_VALUE
		val below = top - sampler.minY + 1
		fun at(depth: Int): BlockState {
			context.updateY(depth, below - depth + 1, water, x, top - depth + 1, z)
			return rule.tryApply(x, top - depth + 1, z) ?: default
		}
		return Layers(at(1), at(3), at(9))
	}

	companion object {
		/** A probe for [sampler]'s generator, if it's one with surface rules. */
		fun of(sampler: ColumnSampler, biomes: Registry<Biome>): SurfaceProbe? {
			val generator = sampler.generator as? NoiseBasedChunkGenerator ?: return null
			return runCatching { SurfaceProbe(sampler, generator, biomes) }.getOrNull()
		}
	}
}
