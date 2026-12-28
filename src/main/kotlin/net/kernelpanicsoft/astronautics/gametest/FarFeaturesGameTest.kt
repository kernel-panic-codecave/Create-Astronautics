package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.core.QuartPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.Heightmap
import java.util.concurrent.ConcurrentHashMap

/** What stands on a planet's far terrain (FarFeatures, LodTiles), against what its chunks really have. */
@Suppress("unused")
class FarFeaturesGameTest {
	/**
	 * In a wood on a planet, a far-terrain tile of blocks has its trees where the chunks have them: of the columns with
	 * leaves over them in either, most ([MATCH]) in both (not all: a tree in the game may be kept out by the next chunk's).
	 * Where the tile's ground isn't the chunks' (it has no caves, and some packs' terrain it has a block or two off) a tree's
	 * place found on it goes otherwise, and those after it: fewer then ([MATCH_ROUGH]; by chance it'd be about a quarter). A tile of 8-block cells there has as much of itself wooded as the chunks, within
	 * a half either way.
	 * (Many ticks for it: the test server's go by as fast as they can, the tiles' threads don't.)
	 */
	@GameTest(template = SMALL, batch = "astronautics_planet", timeoutTicks = 60000)
	fun GameTestHelper.farTreesAreTheChunks() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, NAME, PlanetNoise.Shape(HALF, climateScale = 1.0, biomeScale = 1.0))
		val source = planet.chunkSource
		// (A tile's square wooded all over, on dry land: by its biomes at its corners, middle and round it.)
		fun wooded(tx: Int, tz: Int): Boolean = (-1..3).all { i -> (-1..3).all { j ->
			val x = tx * 32 + i * 16; val z = tz * 32 + j * 16
			source.generator.biomeSource.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(80), QuartPos.fromBlock(z), source.randomState().sampler()).`is`(Biomes.FOREST)
		} }
		val n = HALF / 32 - 4
		val spot = (0 until n * n / 2).asSequence().map { it % n - n / 2 to it / n - n / 4 }.firstOrNull { (x, z) -> wooded(x, z) &&
			source.generator.getBaseHeight(x * 32 + 16, z * 32 + 16, Heightmap.Types.OCEAN_FLOOR_WG, planet, source.randomState()) > source.generator.seaLevel + 1 }
		if (spot == null) { PlanetSurfaces.remove(server, NAME); assertTrue(false, "no wood on the planet to look at"); return }
		val (tx, tz) = spot
		val tiles = ConcurrentHashMap<Int, LodTiles.Tile>()
		LodTiles.tile(planet, 0, tx.toLong(), tz.toLong()) { tiles[0] = it }
		LodTiles.tile(planet, 3, tx.floorDiv(8).toLong(), tz.floorDiv(8).toLong()) { tiles[3] = it }
		var done = false
		var failure: String? = null
		succeedWhen {
			assertTrue(tiles.size == 2, "tiles still being made")
			if (!done) {
				done = true
				failure = runCatching { compare(planet, tx, tz, tiles[0]!!, tiles[3]!!) }.getOrElse { it.toString() }
				PlanetSurfaces.remove(server, NAME)
			}
			assertTrue(failure == null, failure ?: "")
		}
	}

	/** What's wrong with the tiles against [planet]'s chunks at tile ([tx], [tz]); null if nothing is. */
	private fun compare(planet: ServerLevel, tx: Int, tz: Int, near: LodTiles.Tile, far: LodTiles.Tile): String? {
		// (The chunks round it too, their trees reaching in.)
		for (cx in tx * 2 - 1..tx * 2 + 2) for (cz in tz * 2 - 1..tz * 2 + 2) planet.getChunk(cx, cz, ChunkStatus.FEATURES)
		val real = HashSet<Int>()
		for (z in 0 until 32) for (x in 0 until 32) {
			val bx = tx * 32 + x; val bz = tz * 32 + z
			val chunk = planet.getChunk(bx shr 4, bz shr 4, ChunkStatus.FEATURES)
			val top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, bx and 15, bz and 15)
			if ((top downTo top - 30).any { chunk.getBlockState(BlockPos(bx, it, bz)).block is LeavesBlock }) real += z * 32 + x
		}
		val made = near.samples().runs.filter { Block.stateById(near.blocks[it.block]).block is LeavesBlock }.map { it.column }.toSet()
		val both = (real intersect made).size
		val either = (real union made).size
		val ground = near.samples().heights
		val off = (0 until 1024).count { k ->
			val x = k % 32; val z = k / 32
			planet.getChunk(tx * 2 + x / 16, tz * 2 + z / 16, ChunkStatus.FEATURES).getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x and 15, z and 15) != ground[z * LodTiles.SAMPLES + x].toInt()
		}
		val s = far.samples()
		val leafy = s.canopy.indices.filter { s.canopy[it] != 0.toByte() }
		val forest = s.biomes.indices.count { far.palette[s.biomes[it].toInt()] == "minecraft:forest" }
		val share = leafy.count { far.palette[s.biomes[it].toInt()] == "minecraft:forest" } / forest.toDouble().coerceAtLeast(1.0)
		val realShare = real.size / 1024.0
		CreateAstronautics.LOGGER.info("Planet features: at tile {}, {}: {} columns under leaves in the chunks, {} in the far tile, {} in both of {}; in 8-block cells {} of the wood (chunks {}), {} high; the ground off at {} columns",
			tx, tz, real.size, made.size, both, either, "%.2f".format(share), "%.2f".format(realShare), leafy.map { s.canopyHeights[it].toInt() and 0xFF }.average(), off)
		val least = if (off > 1024 / 10) MATCH_ROUGH else MATCH
		return when {
			real.size < 200 -> "only ${real.size} columns under leaves in the chunks: no wood to compare"
			both < least * either -> "the far tile's trees aren't the chunks': $both columns of $either under leaves in both (the ground off at $off)"
			forest > 100 && share !in realShare * 0.5..realShare * 1.5 -> "$share of the wood under leaves far off, $realShare in the chunks"
			else -> null
		}
	}

	private companion object {
		const val NAME = "far_features_test"
		const val HALF = 8192
		const val MATCH = 0.6
		const val MATCH_ROUGH = 0.4
	}
}
