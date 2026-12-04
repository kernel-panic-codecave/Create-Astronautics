package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.world.PlanetNoise
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.QuartPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.Heightmap
import kotlin.math.abs

/** Planets' surfaces (PlanetSurfaces, PlanetNoise): terrain and biomes that meet themselves across the wrapping edges. */
@Suppress("unused")
class PlanetSurfaceGameTest {
	/**
	 * A planet [HALF] blocks either way from its centre, its edges blended over [BAND]: the last few blocks before its far
	 * edges are (in real chunks, ground and biomes) what's a side's width back, just past its near edges, where nothing's
	 * blended: so crossing the seam is as crossing anywhere in an unwrapped world. Along both edges and at the corner (and
	 * its terrain isn't flat: there's something to meet).
	 */
	@GameTest(template = SMALL, batch = "relativity_planet", timeoutTicks = 400)
	fun GameTestHelper.terrainMeetsItselfAcrossTheEdges() {
		val server = level.server
		val planet = PlanetSurfaces.level(server, NAME, PlanetNoise.Shape(0, 0, HALF, BAND, climateScale = 4.0))
		var failure: String? = null
		run {
			// The ground as made (real chunks), at the last blocks before each far edge, against the ground a side's width
			// back, just past the near edge, where nothing's blended: an unwrapped world's continuation. Equal, the seam is
			// as it'd be anywhere: crossing it is like crossing one of its own cells. (A step there is the ground's own,
			// where it's steep: vanilla's cells show steep ground in steps.) Along both edges and at the corner.
			// (Made to the noise stage: its shape and its heightmaps, none of its features: quick, and nothing queued for
			// the level's points of interest after it's gone. The solid ground's: not the water's, which aquifers place.)
			fun made(x: Int, z: Int): Int = planet.getChunk(x shr 4, z shr 4, ChunkStatus.NOISE).getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x and 15, z and 15) + 1
			val side = 2 * HALF
			val points = (-HALF + 8 until HALF - 8 step 32).flatMap { u -> (HALF - 4 until HALF).flatMap { e -> listOf(e to u, u to e) } } +
				(HALF - 4 until HALF).map { it to it }
			val gaps = points.map { (x, z) -> abs(made(x, z) - made(if (x >= HALF - 4) x - side else x, if (z >= HALF - 4) z - side else z)) }
			val heights = points.map { (x, z) -> made(x, z) }
			// (Biomes: the same, by quart, at the last quart before each far edge against a side's width back.)
			fun biome(x: Int, z: Int): String {
				val source = planet.chunkSource
				return source.generator.biomeSource.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(64), QuartPos.fromBlock(z), source.randomState().sampler())
					.unwrapKey().map { it.location().toString() }.orElse("?")
			}
			val edge = (-HALF + 8 until HALF - 8 step 32).flatMap { u -> listOf((HALF - 2) to u, u to (HALF - 2)) }
			val biomesDiffer = edge.count { (x, z) -> biome(x, z) != biome(if (x == HALF - 2) x - side else x, if (z == HALF - 2) z - side else z) }
			CreateAstronautics.LOGGER.info("Planet seam: the ground before the far edges against a side's width back differs by {} on average (most {}) at {} places; ground from {} to {}; biomes differ at {} of {}",
				"%.3f".format(gaps.average()), gaps.max(), points.size, heights.min(), heights.max(), biomesDiffer, edge.size)
			failure = when {
				heights.max() - heights.min() <= 8 -> "the planet's flat (ground from ${heights.min()} to ${heights.max()}): nothing to test"
				gaps.average() >= 0.25 || gaps.max() > 2 -> "the ground before the far edges isn't what's a side's width back: ${gaps.average()} on average, ${gaps.max()} at most"
				biomesDiffer > edge.size / 20 -> "biomes before the far edges differ from a side's width back at $biomesDiffer of ${edge.size}"
				else -> null
			}
		}
		// (Removed a second on: anything the level queued for itself done first.)
		runAfterDelay(20) {
			PlanetSurfaces.remove(server, NAME)
			assertTrue(failure == null, failure ?: "")
			succeed()
		}
	}

	private companion object {
		const val NAME = "seam_test"
		const val HALF = 512
		const val BAND = 256
	}
}
