package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.archie.gametest.TestSingleplayerContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.VoxelLod

/** A planet's far terrain (VoxelLod, LodGenerated, LodTiles: voxels all the way out) seen from high over its ground and near it. */
@Suppress("unused")
class LodTerrainClientTest {
	/**
	 * Over the overworld at [HIGH] blocks (over the build height: nothing loaded round you), its far terrain's made from
	 * its generator, tile by tile, and drawn out to the horizon in voxels: within [WAIT_TICKS], it settles (nothing asked
	 * for still to come, three looks running) with more than a few sections drawn. Shot looking down and out to the
	 * horizon.
	 */
	@ClientGameTest
	fun ClientGameTestContext.farTerrainFromHigh() {
		if (!ClientTestInput.selected("farTerrainFromHigh")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			// (No clouds: vanilla's sheet at y 192 would hide all of it, seen from over it.)
			runOnClient { it.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF) }
			command("execute in minecraft:overworld run tp @p 0.5 $HIGH 0.5 0 60")
			var ticks = 0
			var still = 0
			while (ticks < WAIT_TICKS && still < 3) {
				waitTicks(20)
				ticks += 20
				val (drawn, asking, tiles) = computeOnClient { mc -> VoxelLod.progress(mc.level!!) }
				if (ticks % 200 == 0) CreateAstronautics.LOGGER.info("Far terrain: after {} ticks {} sections drawn, {} asked for, {} tiles", ticks, drawn, asking, tiles)
				still = if (drawn > 50 && asking == 0) still + 1 else 0
			}
			val (drawn, asking, tiles) = computeOnClient { mc -> VoxelLod.progress(mc.level!!) }
			CreateAstronautics.LOGGER.info("Far terrain: {} after {} ticks: {} sections drawn, {} asked for, {} tiles; {}", if (still >= 3) "settled" else "still coming",
				ticks, drawn, asking, tiles, computeOnClient { mc -> VoxelLod.treeStats(mc.level!!) })
			takeScreenshot("far_terrain_down")
			command("execute in minecraft:overworld run tp @p 0.5 $HIGH 0.5 0 5")
			waitTicks(200)
			takeScreenshot("far_terrain_horizon")
			check(still >= 3) { "after $ticks ticks, $drawn sections drawn, $asking still asked for" }
			// (Low down, over the ground's real chunks: where they end the far terrain goes on, at the same heights.)
			var ground = 64
			onServer { ground = it.overworld().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 0, 0) }
			command("execute in minecraft:overworld run tp @p 0.5 ${ground + LOW} 0.5 0 8")
			var settled = 0
			while (settled < WAIT_TICKS && (computeOnClient { mc -> VoxelLod.progress(mc.level!!).second > 0 } || !computeOnClient { mc ->
					val p = mc.player!!.blockPosition(); (-6..6).all { dx -> (-6..6).all { dz -> mc.level!!.hasChunk((p.x shr 4) + dx, (p.z shr 4) + dz) } } })) {
				waitTicks(20)
				settled += 20
			}
			waitTicks(60)
			CreateAstronautics.LOGGER.info("Far terrain: low, over the chunks at {} after {} ticks", ground + LOW, settled)
			takeScreenshot("far_terrain_meets_chunks")
			// (Away west, looking back east at where it was: its chunks gone, what was seen of them drawn in voxels.)
			command("execute in minecraft:overworld run tp @p ${-AWAY} ${groundAt(-AWAY) + LOW + 40} 0.5 -90 12")
			var away = 0
			while (away < WAIT_TICKS && computeOnClient { mc -> mc.level!!.chunkSource.hasChunk(0, 0) }) { waitTicks(20); away += 20 }
			waitTicks(100)
			val (voxels, sections) = computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.drawnLast to net.kernelpanicsoft.astronautics.client.space.VoxelLod.kept }
			CreateAstronautics.LOGGER.info("Far terrain: away {} ticks; {} voxel sections drawn of {} kept", away, voxels, sections)
			takeScreenshot("far_terrain_seen_in_voxels")
			CreateAstronautics.LOGGER.info("Far terrain: voxels {}", computeOnClient { mc -> net.kernelpanicsoft.astronautics.client.space.VoxelLod.treeStats(mc.level!!) })
			waitTicks(300)
			CreateAstronautics.LOGGER.info("Far terrain: voxels 300 ticks on {}", computeOnClient { mc -> net.kernelpanicsoft.astronautics.client.space.VoxelLod.treeStats(mc.level!!) })
			takeScreenshot("far_terrain_seen_in_voxels_later")
			for ((x, z) in listOf(-440 to 40, -350 to 100, -300 to 0, -260 to -60)) {
				val y = groundAt(x)
				CreateAstronautics.LOGGER.info("Far terrain: tree over {}, {}, {}: {}", x, y, z, computeOnClient { mc -> VoxelLod.describe(mc.level!!, x, y, z) })
				CreateAstronautics.LOGGER.info("Far terrain: sections over {}, {}, {}: {}", x, y, z, computeOnClient { mc -> VoxelLod.inspect(mc.level!!, x, y, z) })
			}
			// (Nearer, the spawn's trees a few hundred blocks off past the loaded chunks, looked at from just over them.)
			command("execute in minecraft:overworld run tp @p ${-AWAY / 2} ${groundAt(-AWAY / 2) + LOW / 2} 0.5 -90 8")
			waitTicks(200)
			takeScreenshot("far_terrain_voxels_close")
			check(voxels > 0) { "no voxel sections drawn of $sections kept" }
			// (Kept on disk, in its store in the world's data/astronautics/lod/: all let go, it's read back in, and drawn as it was.)
			val store = computeOnClient { mc -> net.kernelpanicsoft.astronautics.client.space.VoxelLod.storeOf(mc.level!!) }
			CreateAstronautics.LOGGER.info("Far terrain: voxels kept in {}", store)
			check(store != null && store.toString().replace('\\', '/').contains("astronautics/lod")) { "no store: $store" }
			val readBefore = computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.forget(); net.kernelpanicsoft.astronautics.client.space.VoxelLod.readIn }
			// (Made again from the top: its tiles come again, then what's seen's read in under them.)
			var again = 0
			while (again < WAIT_TICKS && (computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.readIn } <= readBefore ||
					computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.drawnLast } == 0)) { waitTicks(20); again += 20 }
			waitTicks(100)
			val (readAfter, drawnAfter) = computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.readIn to net.kernelpanicsoft.astronautics.client.space.VoxelLod.drawnLast }
			CreateAstronautics.LOGGER.info("Far terrain: let go and read back: {} sections read in, {} drawn", readAfter - readBefore, drawnAfter)
			takeScreenshot("far_terrain_voxels_read_back")
			check(readAfter > readBefore && drawnAfter > 0) { "${readAfter - readBefore} sections read back, $drawnAfter drawn" }
		}
	}

	/** The ground's top at [x], 0 in the overworld (its chunk made if it isn't). */
	private fun TestSingleplayerContext.groundAt(x: Int): Int {
		var y = 64
		onServer { y = it.overworld().getChunk(x shr 4, 0).getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x and 15, 0) + 1 }
		return y
	}

	private companion object {
		const val HIGH = 2000.0
		const val LOW = 60
		const val AWAY = 600
		const val WAIT_TICKS = 3600
	}
}
