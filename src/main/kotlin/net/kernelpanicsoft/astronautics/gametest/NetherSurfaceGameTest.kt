package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.Level
import net.minecraft.world.level.chunk.status.ChunkStatus

/** Vulkan: real terrain above the obsidian crust, not a lava-only ceiling (ChunkMapPlanetMixin). */
@Suppress("unused")
class NetherSurfaceGameTest {
	
	@GameTest(template = "create_astronautics:gametest/small", batch = "relativity_nether_check", timeoutTicks = 400)
	fun GameTestHelper.surfaceIsTerrainNotLava() {
		val nether = level.server.getLevel(Level.NETHER)!!
		var solidAboveCrust = 0
		var lavaAbove144 = 0
		var checked = 0
		for (cx in -4..4) for (cz in -4..4) {
			val chunk = nether.getChunk(cx, cz, ChunkStatus.FULL)
			for (x in 0..15 step 4) for (z in 0..15 step 4) {
				checked++
				for (y in 129..255) {
					val s = chunk.getBlockState(BlockPos(cx * 16 + x, y, cz * 16 + z))
					if (s.isAir) { /* air */ } else if (s.fluidState.isEmpty) solidAboveCrust++
					else if (y >= 144 && s.block == net.minecraft.world.level.block.Blocks.LAVA) lavaAbove144++
				}
			}
		}
		println("NESTHERCHECK solidAboveCrust=$solidAboveCrust lavaAbove144=$lavaAbove144 checked=$checked")
		assertTrue(solidAboveCrust > 0) { "nothing but lava above crust: solid=$solidAboveCrust lava144=$lavaAbove144 checked=$checked" }
		succeed()
	}
}
