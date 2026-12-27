package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.chunk.status.ChunkStatus
import java.util.Random
import kotlin.math.abs

/** Far terrain against the ground it stands for, once that's made. */
class FarGroundGameTest {
	/**
	 * The Moon's ground as its chunks are made is its far terrain's (LodTiles, a block a cell), and as smooth; how far off it is
	 * and how rough each is (how much a column stands off the mean of the four beside it), logged.
	 */
	@GameTest(template = SMALL, batch = "astronautics_far_ground", timeoutTicks = 6000)
	fun GameTestHelper.moonsGroundIsItsFarTerrains() = groundIsFarTerrains("Moon")

	/** And Mars's. */
	@GameTest(template = SMALL, batch = "astronautics_far_ground_mars", timeoutTicks = 6000)
	fun GameTestHelper.marssGroundIsItsFarTerrains() = groundIsFarTerrains("Mars")

	private fun GameTestHelper.groundIsFarTerrains(name: String) {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val body = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.first { it.name == name }.body!!
		val plan = PlanetSurfaces.plan(server, galaxy.home.id, body)!!
		// (A level of its own, made anew each run and gone after: the test world's kept, and its chunks as they were made.)
		val own = "far_ground_${name.lowercase()}"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, plan.seed)
		val sampler = LodTiles.ground(planet).sampler
		fun rough(h: IntArray): Double {
			var sum = 0.0
			for (z in 1..14) for (x in 1..14) sum += abs(h[z * 16 + x] - (h[z * 16 + x - 1] + h[z * 16 + x + 1] + h[(z - 1) * 16 + x] + h[(z + 1) * 16 + x]) / 4.0)
			return sum / 196
		}
		val random = Random(17)
		val at = BlockPos.MutableBlockPos()
		val off = List(10) {
			val p = ChunkPos(random.nextInt(60_000) - 30_000, random.nextInt(24_000) - 12_000)
			val grid = sampler.sampleGrid(p.minBlockX.toLong(), p.minBlockZ.toLong(), 1, 16, Long::toInt, Long::toInt)!!
			val far = IntArray(256) { n -> grid[n].top }
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.SURFACE, true)!!
			val real = IntArray(256) { n ->
				var y = planet.maxBuildHeight - 1
				while (y > planet.minBuildHeight && chunk.getBlockState(at.set(p.minBlockX + n % 16, y, p.minBlockZ + n / 16)).isAir) y--
				y
			}
			val by = (0 until 256).map { real[it] - far[it] }
			CreateAstronautics.LOGGER.info("Far ground: {} at {}: {} (from {} to {}) higher than its far terrain, at {}, {} of 256 columns over a block off; rough {}, its far terrain {}", name, p,
				"%.2f".format(by.average()), by.min(), by.max(), "%.0f".format(far.average()), by.count { abs(it) > 1 }, "%.2f".format(rough(real)), "%.2f".format(rough(far)))
			by.count { abs(it) > 1 }
		}
		PlanetSurfaces.remove(server, own)
		// (Some may be, by caves' mouths: how the game's own density is interpolated there isn't quite how the far terrain's is.)
		assertTrue(off.sum() <= off.size * 256 / 20) { "$name's ground is over a block off its far terrain in more than one column of twenty; of each chunk's 256: $off" }
		succeed()
	}
}
