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
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.NoiseSettings
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.SurfaceRules
import net.minecraft.world.level.levelgen.WorldGenerationContext
import net.minecraft.world.level.levelgen.blending.Blender
import net.kernelpanicsoft.astronautics.world.Wear
import kotlin.math.roundToInt

/**
 * A dimension's own surface rules asked what lies at the top of a far-terrain sample's column, as worldgen asks them
 * (SurfaceSystem.buildSurface, column by column), without making a chunk: its rules' context over a stand-in chunk whose
 * heights are the samples' (all the rules read of a chunk: whether the ground's steep there), and a noise chunk for the
 * preliminary surface (read at any place). Per column three blocks: its top (depth 1), what's under it (depth 3: the
 * filler), and below that (depth 9). Only for a noise generator (null otherwise: no rules to ask). One a tile, on its
 * thread. [apart]: every column it's asked about is in a chunk of its own (cells a chunk wide or more).
 */
class SurfaceProbe private constructor(private val sampler: ColumnSampler, private val generator: NoiseBasedChunkGenerator, biomes: Registry<Biome>, private val apart: Boolean) {
	/** The stand-in chunk: its heights the ones set before each column's asked about (local x, z: 16 × 16). */
	private class Heights(heights: LevelHeightAccessor, biomes: Registry<Biome>) : ProtoChunk(ChunkPos.ZERO, UpgradeData.EMPTY, heights, biomes, null), Wear.Sloped {
		override var slopeX = 0.0
		override var slopeZ = 0.0
		override var span = 1.0
		val top = IntArray(256)
		override fun getHeight(type: Heightmap.Types, x: Int, z: Int): Int = top[(z and 15) * 16 + (x and 15)]
	}

	/**
	 * The noise chunk its rules ask how high the ground roughly is: by the thread's own functions (ColumnNoise), each place once. The
	 * rules go by a chunk's four corners', so for a column on one of them only its own counts: the others aren't looked for.
	 */
	private class Rough(state: RandomState, private val noise: ColumnNoise, private val settings: NoiseSettings, whole: NoiseGeneratorSettings, fluids: Aquifer.FluidPicker) :
		NoiseChunk(0, state, 0, 0, settings, DensityFunctions.BeardifierMarker.INSTANCE, whole, fluids, Blender.empty()) {
		private val levels = HashMap<Long, Int>()

		/** The column whose level stands for all of its chunk's corners', if it's on the first of them. */
		var only: Pair<Int, Int>? = null

		override fun preliminarySurfaceLevel(x: Int, z: Int): Int {
			val at = only
			val bx = (at?.first ?: x) shr 2 shl 2; val bz = (at?.second ?: z) shr 2 shl 2
			return levels.getOrPut((bx.toLong() shl 32) or (bz.toLong() and 0xFFFFFFFFL)) {
				noise.preliminary(bx, bz, settings.minY(), settings.minY() + settings.height(), settings.cellHeight)
			}
		}
	}

	private val settings = generator.generatorSettings().value()
	private val heights = LevelHeightAccessor.create(sampler.minY, generator.genDepth)
	private val chunk = Heights(heights, biomes)
	private val state = sampler.state
	private val own = sampler.noise!!
	private val noise = Rough(state, own, settings.noiseSettings().clampToHeightAccessor(chunk), settings) { _, _, _ -> Aquifer.FluidStatus(generator.seaLevel, settings.defaultFluid()) }
	private val biomeAt: (BlockPos) -> Holder<Biome> = { p -> generator.biomeSource.getNoiseBiome(QuartPos.fromBlock(p.x), QuartPos.fromBlock(p.y), QuartPos.fromBlock(p.z), own.climate) }
	private val context = SurfaceRules.Context(state.surfaceSystem(), state, chunk, noise, biomeAt, biomes, WorldGenerationContext(generator, heights))
	private val rule = settings.surfaceRule().apply(context)
	private val default = settings.defaultBlock()

	/** How high the ground roughly is at [x], [z], as the rules are told (for tests). */
	fun rough(x: Int, z: Int): Int { noise.only = null; return noise.preliminarySurfaceLevel(x, z) }

	/** A column's three blocks: its top, its filler, and below. */
	class Layers(val top: BlockState, val under: BlockState, val deep: BlockState)

	/**
	 * The blocks at column [x], [z], its ground's top at [top] and fluid over it up to [fluidTop] (if [wet]); how steeply
	 * it rises (blocks a block) east ([slopeX]) and south ([slopeZ]), as measured over [span] blocks, for the rules' steepness.
	 */
	fun layers(x: Int, z: Int, top: Int, wet: Boolean, fluidTop: Int, slopeX: Double, slopeZ: Double, span: Double = 1.0): Layers {
		chunk.slopeX = slopeX; chunk.slopeZ = slopeZ; chunk.span = span
		// (The stand-in's heights round the column: its own, and a block either way along its slope.)
		val lx = x and 15; val lz = z and 15
		fun set(dx: Int, dz: Int) {
			val ax = (lx + dx).coerceIn(0, 15); val az = (lz + dz).coerceIn(0, 15)
			chunk.top[az * 16 + ax] = top + (slopeX * (ax - lx) + slopeZ * (az - lz)).roundToInt()
		}
		set(0, 0); set(-1, 0); set(1, 0); set(0, -1); set(0, 1)
		if (apart) noise.only = if (lx == 0 && lz == 0) x to z else null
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
		/** A probe for [sampler]'s generator, if it's one with surface rules; for columns each in a chunk of its own, if [apart]. */
		fun of(sampler: ColumnSampler, biomes: Registry<Biome>, apart: Boolean = false): SurfaceProbe? {
			val generator = sampler.generator as? NoiseBasedChunkGenerator ?: return null
			return runCatching { SurfaceProbe(sampler, generator, biomes, apart) }.getOrNull()
		}
	}
}
