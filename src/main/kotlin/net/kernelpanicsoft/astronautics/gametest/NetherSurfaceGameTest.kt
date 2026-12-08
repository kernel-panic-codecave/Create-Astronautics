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
 * ceiling; and its lava sea whole, never hanging over air a carver cut beneath it.
 */
@Suppress("unused")
class NetherSurfaceGameTest {
	@GameTest(template = SMALL, batch = "relativity_nether_check", timeoutTicks = 400)
	fun GameTestHelper.surfaceIsTerrainNotLava() {
		val nether = level.server.getLevel(Level.NETHER)!!
		var solid = 0
		var hanging = 0
		for (cx in -4..4) for (cz in -4..4) {
			val chunk = nether.getChunk(cx, cz, ChunkStatus.FULL)
			for (x in 0..15) for (z in 0..15) for (y in CRUST_TOP + 1..255) {
				val pos = BlockPos(cx * 16 + x, y, cz * 16 + z)
				val state = chunk.getBlockState(pos)
				if (!state.isAir && state.fluidState.isEmpty) solid++
				if (y <= SEA_LEVEL && state.isAir && chunk.getBlockState(pos.above()).`is`(Blocks.LAVA)) hanging++
			}
		}
		assertTrue(solid > 0) { "nothing but lava above the crust" }
		assertTrue(hanging == 0) { "$hanging blocks of air under the lava sea" }
		succeed()
	}

	private companion object {
		const val CRUST_TOP = 128
		const val SEA_LEVEL = 144
	}
}
