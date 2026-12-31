package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.physics.galaxy.PlanetClass
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LodTiles
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.chunk.status.ChunkStatus
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs

/**
 * Vulkan's surface (ChunkMapPlanetMixin, NetherCarverMixin): real terrain above the obsidian crust, not a lava-only
 * ceiling; its lava sea whole, never hanging over air a carver cut beneath it; caves under its land kept dry by its
 * aquifer (VulkanAquifer); and the vanilla Nether's lava sea still in the caves below the crust.
 */
@Suppress("unused")
class NetherSurfaceGameTest {
	@GameTest(template = SMALL, batch = "astronautics_nether_check", timeoutTicks = 400)
	fun GameTestHelper.surfaceIsTerrainNotLava() {
		val nether = level.server.getLevel(Level.NETHER)!!
		var solid = 0
		var hanging = 0
		var dry = 0
		var caveLava = 0
		for (cx in -4..4) for (cz in -4..4) {
			val chunk = nether.getChunk(cx, cz, ChunkStatus.FULL)
			for (x in 0..15) for (z in 0..15) for (y in 1 until CAVE_SEA_LEVEL)
				if (chunk.getBlockState(BlockPos(cx * 16 + x, y, cz * 16 + z)).`is`(Blocks.LAVA)) caveLava++
			for (x in 0..15) for (z in 0..15) for (y in CRUST_TOP + 1..255) {
				val pos = BlockPos(cx * 16 + x, y, cz * 16 + z)
				val state = chunk.getBlockState(pos)
				if (!state.isAir && state.fluidState.isEmpty) solid++
				if (y <= SEA_LEVEL && state.isAir && chunk.getBlockState(pos.above()).`is`(Blocks.LAVA)) hanging++
				if (y < SEA_LEVEL && state.isAir) dry++
			}
		}
		assertTrue(solid > 0) { "nothing but lava above the crust" }
		println("NETHERCHECK solid=$solid hanging=$hanging dry=$dry caveLava=$caveLava")
		assertTrue(caveLava > 0) { "no lava sea in the Nether's caves" }
		assertTrue(dry > 0) { "every space below the lava sea's level is flooded: the surface's aquifer isn't keeping caves dry" }
		assertTrue(hanging == 0) { "$hanging blocks of air under the lava sea" }
		succeed()
	}

	/** Another star's world made as the nether is (class Y): its surface Vulkan's kind, open to the sky, not the vanilla nether's bedrock roof; its ground known from afar, before its level's made, the same. */
	@GameTest(template = SMALL, batch = "astronautics_nether_check", timeoutTicks = 12000)
	fun GameTestHelper.otherStarsNethersHaveASurface() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val (star, body) = galaxy.position(galaxy.home, 0.0).let { (x, y, z) -> galaxy.near(x, y, z, 80.0) }.asSequence()
			.flatMap { star -> galaxy.system(star).bodies.filter { it.planetClass == PlanetClass.Y && !it.nether }.map { star.id to it } }
			.first { (star, body) -> server.getLevel(PlanetSurfaces.key(PlanetSurfaces.plan(server, star, body)!!.name)) == null }
		val afar = LodTiles.ground(server, star, body)!!
		assertTrue(afar.level == null) { "its level's made already" }
		val planet = PlanetSurfaces.surface(server, star, body)!!
		var roof = 0; var closed = 0; var land = 0; var sea = 0; var apart = 0
		val guess = intArrayOf(SEA_LEVEL)
		val at = BlockPos.MutableBlockPos()
		for (cx in 0..7) for (cz in 0..7) {
			// (Spread out: some land, some sea.)
			val chunk = planet.getChunk(cx * 40, cz * 40, ChunkStatus.SURFACE, true)!!
			for (x in 0..15) for (z in 0..15) {
				val wx = chunk.pos.minBlockX + x; val wz = chunk.pos.minBlockZ + z
				for (y in CRUST_TOP..255) if (chunk.getBlockState(at.set(wx, y, wz)).`is`(Blocks.BEDROCK)) roof++
				if (!chunk.getBlockState(at.set(wx, 255, wz)).isAir) closed++
				val top = (255 downTo 0).first { !chunk.getBlockState(at.set(wx, it, wz)).isAir }
				if (chunk.getBlockState(at.set(wx, top, wz)).fluidState.isEmpty) land++ else sea++
				if (x == 0 && z == 0) {
					val column = afar.sampler.sample(wx, wz, guess)
					if (abs((if (column.fluid != null) column.fluidTop else column.top) - top) > 8) apart++
				}
			}
		}
		println("NETHERCHECK ${body.name} (${planet.dimension().location()}) roof=$roof closed=$closed land=$land sea=$sea apart=$apart")
		assertTrue(roof == 0) { "$roof blocks of bedrock over ${body.name}'s surface" }
		assertTrue(closed < 64 * 256 / 10) { "${body.name}'s ground reaches the top of the world in $closed columns" }
		assertTrue(land > 0) { "nothing but lava above ${body.name}'s crust" }
		assertTrue(apart <= 6) { "${body.name}'s ground from afar isn't its level's in $apart places of 64" }
		succeed()
	}

	/** The far terrain (its tiles, near and coarse) of the nether and of another star's world made as it is: no bedrock on it, and most of it well under the top of the world. */
	@GameTest(template = SMALL, batch = "astronautics_nether_check", timeoutTicks = 60000)
	fun GameTestHelper.farNethersHaveNoBedrock() {
		val server = level.server
		val galaxy = GalaxyWorld.of(server)
		val (star, body) = galaxy.position(galaxy.home, 0.0).let { (x, y, z) -> galaxy.near(x, y, z, 80.0) }.asSequence()
			.flatMap { star -> galaxy.system(star).bodies.filter { it.planetClass == PlanetClass.Y && !it.nether }.map { star.id to it } }.first()
		val grounds = listOf(LodTiles.ground(server.getLevel(Level.NETHER)!!), LodTiles.ground(server, star, body)!!)
		// (Tiles of blocks, and of cells of 256: some 32,000 blocks across.)
		val wanted = grounds.flatMap { ground -> listOf(0, 8).flatMap { size -> (-2..1).flatMap { x -> (-2..1).map { z -> Triple(ground, size, x to z) } } } }
		val tiles = ConcurrentLinkedQueue<LodTiles.Tile>()
		for ((ground, size, at) in wanted) LodTiles.tile(server, ground, size, at.first.toLong(), at.second.toLong()) { tiles += it }
		var failure: String? = null
		var done = false
		succeedWhen {
			assertTrue(tiles.size == wanted.size) { "tiles still being made" }
			if (!done) {
				done = true
				for ((name, its) in tiles.groupBy { it.dimension }) {
					val bedrock = its.count { tile -> tile.blocks.any { Block.stateById(it).`is`(Blocks.BEDROCK) } }
					val heights = its.flatMap { it.samples().heights.toList() }
					val high = heights.count { it >= 251 }
					println("NETHERCHECK far $name: bedrock in $bedrock of ${its.size} tiles; ground ${heights.min()} to ${heights.max()}, $high of ${heights.size} at the top")
					if (bedrock > 0) failure = "bedrock on $name's far terrain"
					if (heights.min() < CRUST_TOP - 1 || heights.max() > 255) failure = "$name's far terrain is from ${heights.min()} to ${heights.max()}: under its crust, or over the top of the world"
					if (high > heights.size / 10) failure = "$name's far terrain is at the top of the world"
				}
			}
			assertTrue(failure == null) { failure ?: "" }
		}
	}

	private companion object {
		const val CRUST_TOP = 128
		const val SEA_LEVEL = 144
		const val CAVE_SEA_LEVEL = 32
	}
}
