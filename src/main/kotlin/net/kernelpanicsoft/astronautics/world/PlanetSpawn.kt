package net.kernelpanicsoft.astronautics.world

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.minecraft.core.BlockPos
import net.minecraft.core.QuartPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BiomeTags
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.RandomState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where a new world's players start, on a planet: the game looks for a place within 2 048 blocks of the map's middle,
 * but a planet's seas are hundreds of thousands across, so that's often all water, or a rock in it. Its place is kept if it's
 * on land, with land round it; if not, the nearest land's found from there, out over the whole planet. Told by the generator's own biomes and
 * ground, so whatever pack makes them.
 */
object PlanetSpawn {
	/** How far from the first place the first ring looked at is, and how much wider each is than the last (blocks). */
	private const val FIRST = 512.0
	private const val WIDER = 1.1

	/** How many places round each ring. */
	private const val ROUND = 32

	/** How far to either side it must be land too: not a rock in the sea. */
	private const val ROOM = 192

	/** How far round it the country's looked at, and how much of that must be land: not a small island either. */
	private const val COUNTRY = 1024
	private const val MOSTLY = 5

	/** No nearer a pole than this share of the way from the equator (50°): past it, it's cold all year. */
	private const val TEMPERATE = 5.0 / 9.0

	/** On the ground in [level] near ([x], [z]): on the first dry ground found going out in rings (16 blocks apart, up to 128 out), else there anyway. */
	fun dryNear(level: ServerLevel, x: Int, z: Int): BlockPos {
		fun top(px: Int, pz: Int): BlockPos {
			// (Loaded, or made: the height of a chunk that isn't is the level's floor.)
			level.getChunk(px shr 4, pz shr 4)
			return BlockPos(px, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz), pz)
		}
		for (r in 0..128 step 16) for (k in 0 until if (r == 0) 1 else 8) {
			val at = top(x + (r * cos(k * PI / 4)).toInt(), z + (r * sin(k * PI / 4)).toInt())
			if (level.getFluidState(at.below()).isEmpty) return at
		}
		return top(x, z)
	}

	/** The game's [found] for [level]'s spawn, or if that's in the sea of a planet (or on a small island), the nearest land to it. */
	@JvmStatic
	fun onLand(level: ServerLevel, found: BlockPos): BlockPos {
		val shape = PlanetSurfaces.shape(level.dimension()) ?: return found
		val generator = level.chunkSource.generator
		// (Flat worlds and such: no seas to be in.)
		if (generator !is NoiseBasedChunkGenerator) return found
		val start = System.nanoTime()
		val land = onLand(generator, level.chunkSource.randomState(), level, shape, found)
		if (land != found) CreateAstronautics.LOGGER.info("Spawn: {} is at sea, or by it; the nearest open land is at {} ({} blocks off, found in {} ms)", found.toShortString(),
			land.toShortString(), sqrt(land.distSqr(found)).roundToInt(), (System.nanoTime() - start) / 1_000_000)
		return land
	}

	/** The nearest land to [found] (itself, if it is) on a planet of [shape] that [generator] makes from [state]; [found] if there's none. */
	fun onLand(generator: ChunkGenerator, state: RandomState, heights: LevelHeightAccessor, shape: PlanetNoise.Shape, found: BlockPos): BlockPos {
		fun dry(x: Int, z: Int): Boolean {
			val biome = generator.biomeSource.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(generator.seaLevel), QuartPos.fromBlock(z), state.sampler())
			return !biome.`is`(BiomeTags.IS_OCEAN) && !biome.`is`(BiomeTags.IS_RIVER)
		}
		fun land(x: Int, z: Int): Boolean = dry(x, z) &&
			generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heights, state) > generator.seaLevel
		fun country(x: Int, z: Int): Boolean = land(x, z) && land(x - ROOM, z) && land(x + ROOM, z) && land(x, z - ROOM) && land(x, z + ROOM) &&
			(0 until 8).count { dry(x + (COUNTRY * cos(it * PI / 4)).roundToInt(), z + (COUNTRY * sin(it * PI / 4)).roundToInt()) } >= MOSTLY
		if (country(found.x, found.z)) return found
		var reach = FIRST
		var ring = 0
		while (reach < shape.half) {
			for (i in 0 until ROUND) {
				// (Each ring turned a little from the last, so they don't line up in spokes.)
				val way = 2.0 * PI * (i + ring * 0.382) / ROUND
				val x = found.x + (reach * cos(way)).roundToInt()
				val z = found.z + (reach * sin(way)).roundToInt()
				if (abs(x - shape.centreX) > shape.half - shape.band - ROOM || abs(z - shape.centreZ) > shape.halfZ * TEMPERATE) continue
				if (country(x, z)) return BlockPos(x, found.y, z)
			}
			reach *= WIDER
			ring++
		}
		return found
	}
}
