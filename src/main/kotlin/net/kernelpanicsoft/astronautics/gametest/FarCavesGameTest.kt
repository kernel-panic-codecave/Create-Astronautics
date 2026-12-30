package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.FarCaves
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.presets.WorldPreset
import net.minecraft.world.level.levelgen.presets.WorldPresets
import net.minecraft.resources.ResourceKey
import java.util.Random

/** The far terrain's caves (FarCaves) against the chunks that are made there. */
class FarCavesGameTest {
	@GameTest(template = SMALL, batch = "astronautics_far_caves", timeoutTicks = 12000)
	fun GameTestHelper.farCavesAreThoseThere() = compare("realistic_caves", PlanetLand.PRESET)

	@GameTest(template = SMALL, batch = "astronautics_far_caves", timeoutTicks = 12000)
	fun GameTestHelper.farCavesAreThoseThereInTheGamesOwnGround() = compare("own_caves", WorldPresets.NORMAL)

	private fun GameTestHelper.compare(own: String, preset: ResourceKey<WorldPreset>) {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.first { it.name == "Earth" }
		val plan = PlanetSurfaces.plan(server, galaxy.home.id, earth.body!!)!!
		val generator = server.registryAccess().registryOrThrow(Registries.WORLD_PRESET).getOrThrow(preset).overworld().get().generator()
		PlanetSurfaces.remove(server, own)
		val planet = PlanetSurfaces.level(server, own, plan.shape, plan.style, 20L, generator)
		val ground = LodTiles.ground(planet)
		val random = Random(8)
		val at = BlockPos.MutableBlockPos()
		var both = 0; var onlyFar = 0; var onlyThere = 0; var chunks = 0; var nanos = 0L; var solid = 0
		// (Those in the ground's top few blocks, whose mouths they are: apart.)
		var mouths = 0; var mouthsMissed = 0
		for (tried in 0 until 400) {
			if (chunks == 40) break
			val pos = ChunkPos(random.nextInt(60_000) - 30_000, random.nextInt(40_000) - 20_000)
			val columns = ground.features!!.ground(pos.x, pos.z)
			if (columns.fluid.any { it != null } || columns.top.min() < planet.seaLevel + 12) continue
			chunks++
			val start = System.nanoTime()
			val caves = ground.caves!!.chunk(pos.x, pos.z)
			nanos += System.nanoTime() - start
			val chunk = planet.getChunk(pos.x, pos.z, ChunkStatus.CARVERS, true)!!
			for (z in 0 until 16) for (x in 0 until 16) {
				val top = columns.top[z * 16 + x]
				for (y in top - FarCaves.DEEP + 1..top) {
					val state = chunk.getBlockState(at.set(pos.minBlockX + x, y, pos.minBlockZ + z))
					val there = state.isAir || !state.fluidState.isEmpty
					val far = caves.hollow(x, y, z)
					if (there && far) both++ else if (far) onlyFar++ else if (there) onlyThere++ else solid++
					if (there && y > top - 6) { mouths++; if (!far) mouthsMissed++ }
				}
			}
		}
		PlanetSurfaces.remove(server, own)
		CreateAstronautics.LOGGER.info("Far caves, {}: {} chunks, {} us each; {} blocks hollow in both, {} only far, {} only there, {} solid; {} in the top few, {} of them missed", own, chunks, nanos / 1000 / maxOf(chunks, 1), both, onlyFar, onlyThere, solid, mouths, mouthsMissed)
		assertTrue(chunks == 40 && both > 2000) { "$chunks chunks, $both blocks hollow" }
		assertTrue(onlyFar + onlyThere < both / 10) { "$onlyFar blocks hollow only far off, $onlyThere only there, $both in both" }
		succeed()
	}
}
