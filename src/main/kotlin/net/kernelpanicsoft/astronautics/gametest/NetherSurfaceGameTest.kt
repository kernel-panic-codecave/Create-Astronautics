package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.chunk.status.ChunkStatus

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

	private companion object {
		const val CRUST_TOP = 128
		const val SEA_LEVEL = 144
		const val CAVE_SEA_LEVEL = 32
	}
}
