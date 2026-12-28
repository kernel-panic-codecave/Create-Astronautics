package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.tags.BiomeTags
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.NoiseColumn
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import java.util.Random
import kotlin.math.abs

/** The Realistic world type's ground (PlanetLand) as its chunks are made: its rivers full to their own heights, and its far terrain the same. */
class RealisticLandGameTest {
	private fun GameTestHelper.generator() = level.server.registryAccess().registryOrThrow(Registries.WORLD_PRESET).getOrThrow(PlanetLand.PRESET)
		.overworld().get().generator() as NoiseBasedChunkGenerator

	private fun GameTestHelper.body(name: String): PlayBody {
		val galaxy = GalaxyWorld.of(level.server)
		return SystemDimensions.play(galaxy.system(galaxy.home)).bodies.first { it.name == name }
	}

	/** Chunks with a river in them, and others, made up to their caves and ravines: against [PlanetLand] and the far terrain. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 12000)
	fun GameTestHelper.realisticRiversRunInTheirBeds() {
		val server = level.server
		val plan = PlanetSurfaces.plan(server, GalaxyWorld.of(server).home.id, body("Earth").body!!)!!
		val own = "realistic_test"
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator())
		val land = PlanetSurfaces.land(planet.chunkSource.randomState())
		assertTrue(land != null) { "no land for a realistic planet" }
		val sampler = LodTiles.ground(planet).sampler
		val random = Random(5)
		val rivers = ArrayList<ChunkPos>()
		val others = ArrayList<ChunkPos>()
		val finding = System.nanoTime()
		for (tried in 0 until 40_000) {
			if (rivers.size == 14 && others.size == 6) break
			val x = random.nextInt(3_000_000) - 1_500_000; val z = random.nextInt(2_000_000) - 1_000_000
			val water = land!!.column(x, z).water
			if (water > 66.0 && rivers.size < 14) rivers += ChunkPos(x shr 4, z shr 4)
			else if (water == Land.NONE && others.size < 6) others += ChunkPos(x shr 4, z shr 4)
		}
		CreateAstronautics.LOGGER.info("Realistic land: {} river chunks found in {} ms", rivers.size, (System.nanoTime() - finding) / 1_000_000)
		assertTrue(rivers.size == 14) { "only ${rivers.size} river chunks" }
		val at = BlockPos.MutableBlockPos()
		var wet = 0; var dry = 0; var leaks = 0; var off = 0; var open = 0; var columns = 0; var asRiver = 0; var differ = 0; var ms = 0L
		for (p in rivers + others) {
			val start = System.nanoTime()
			val chunk = planet.getChunk(p.x, p.z, ChunkStatus.CARVERS, true)!!
			ms += (System.nanoTime() - start) / 1_000_000
			val grid = sampler.sampleGrid(p.minBlockX.toLong(), p.minBlockZ.toLong(), 1, 16, Long::toInt, Long::toInt)!!
			fun block(x: Int, y: Int, z: Int) = chunk.getBlockState(at.set(p.minBlockX + x, y, p.minBlockZ + z))
			for (z in 0 until 16) for (x in 0 until 16) {
				columns++
				val column = land!!.column(p.minBlockX + x, p.minBlockZ + z)
				val far = grid[z * 16 + x]
				if (far.top != column.top) differ++
				var top = planet.maxBuildHeight - 1
				while (top > planet.minBuildHeight && (block(x, top, z).isAir || !block(x, top, z).fluidState.isEmpty)) top--
				if (abs(top - column.top) > 1) off++
				if (column.water == Land.NONE) continue
				val surface = column.water.toInt() - 1
				if (block(x, surface, z).`is`(Blocks.WATER) && block(x, surface + 1, z).isAir) wet++ else dry++
				if (far.fluidTop != surface || far.fluid?.`is`(Blocks.WATER) != true) differ++
				if (planet.chunkSource.generator.biomeSource.getNoiseBiome((p.minBlockX + x) shr 2, surface shr 2, (p.minBlockZ + z) shr 2, planet.chunkSource.randomState().sampler()).`is`(BiomeTags.IS_RIVER)) asRiver++
				// (Nothing hollow against its water but another of its columns, a step down; nor under its bed.)
				for (y in column.top + 1..surface) for ((dx, dz) in SIDES) {
					if (x + dx !in 0..15 || z + dz !in 0..15) continue
					if (block(x + dx, y, z + dz).isAir && land.column(p.minBlockX + x + dx, p.minBlockZ + z + dz).water == Land.NONE) leaks++
				}
				for (y in column.top - 3..column.top) if (block(x, y, z).isAir) open++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic land: {} river columns full, {} not; {} leaks, {} open beds; {} in a river's biome; {} of {} columns over a block off, {} other than the far terrain's; {} ms a chunk",
			wet, dry, leaks, open, asRiver, off, columns, differ, ms / (rivers.size + others.size))
		assertTrue(wet > 200 && dry == 0) { "$dry river columns not full, $wet full" }
		assertTrue(leaks == 0 && open == 0) { "$leaks leaks, $open open beds" }
		assertTrue(differ == 0) { "$differ columns other than the far terrain's" }
		assertTrue(off < columns / 20) { "$off of $columns columns over a block off" }
		assertTrue(asRiver > wet / 2) { "$asRiver of $wet river columns in a river's biome" }
		succeed()
	}

	/** Over an edge of its map it's the same ground, turned half round, block by block, its rivers too; and dry worlds have none. */
	@GameTest(template = SMALL, batch = "astronautics_realistic", timeoutTicks = 6000)
	fun GameTestHelper.realisticLandMeetsItself() {
		val server = level.server
		val home = GalaxyWorld.of(server).home.id
		val own = "realistic_edges"
		PlanetSurfaces.remove(server, own)
		val plan = PlanetSurfaces.plan(server, home, body("Mars").body!!)!!
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 21L, generator())
		val state = planet.chunkSource.randomState()
		val generator = planet.chunkSource.generator
		val heights = LevelHeightAccessor.create(planet.minBuildHeight, planet.height)
		val half = plan.shape.half; val halfZ = plan.shape.halfZ
		val random = Random(9)
		var water = 0; var rounded = 0
		val seen = HashSet<Int>()
		repeat(60) {
			val x = random.nextInt(half) - half / 2; val over = random.nextInt(600)
			for ((a, b) in listOf((x to halfZ + over) to (-1 - x + half to halfZ - 1 - over), (half + over to x / 2) to (over - half to x / 2))) {
				val one = generator.getBaseColumn(a.first, a.second, heights, state)
				val other = generator.getBaseColumn(b.first, b.second, heights, state)
				// (The ground: its caves are the game's noises, whose own folding's tested with the rest.)
				fun top(of: NoiseColumn) = (planet.maxBuildHeight - 1 downTo planet.minBuildHeight).first { !of.getBlock(it).isAir }
				val here = top(one)
				seen += here
				// (How far inland is told at blocks' corners, not their middles: where that rounds the other way, a block.)
				assertTrue(abs(here - top(other)) <= 1) { "$a is $here, $b ${top(other)}" }
				if (here != top(other)) rounded++
				if (!one.getBlock(here).fluidState.isEmpty) water++
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Realistic land: its edges meet, at {} heights; {} places wet on a dry world", seen.size, water)
		assertTrue(rounded < 12) { "$rounded of 120 a block off" }
		assertTrue(seen.size > 10) { "flat: $seen" }
		assertTrue(water == 0) { "$water places wet on a dry world" }
		succeed()
	}

	private companion object {
		val SIDES = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
	}
}
