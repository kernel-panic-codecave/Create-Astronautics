package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.LodTerrain

/** A planet's far terrain (LodTerrain, LodTiles) seen from high over its ground. */
@Suppress("unused")
class LodTerrainClientTest {
	/**
	 * Over the overworld at [HIGH] blocks (over the build height: nothing loaded round you), its far terrain arrives
	 * tile by tile and is drawn out to the horizon: within [WAIT_TICKS], every tile wanted is here (none drawn by a
	 * coarser one over it), and more than a few are drawn. Shot looking down and out to the horizon.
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
			var arrived = false
			while (ticks < WAIT_TICKS) {
				waitTicks(20)
				ticks += 20
				val (here, wanted, kept) = computeOnClient { Triple(LodTerrain.wantedHere, LodTerrain.wantedLast, LodTerrain.kept) }
				if (ticks % 200 == 0) CreateAstronautics.LOGGER.info("Far terrain: after {} ticks {} of {} wanted here, {} kept", ticks, here, wanted, kept)
				if (wanted > 8 && here == wanted) { arrived = true; break }
			}
			val (here, wanted, kept) = computeOnClient { Triple(LodTerrain.wantedHere, LodTerrain.wantedLast, LodTerrain.kept) }
			CreateAstronautics.LOGGER.info("Far terrain: {} after {} ticks: {} of {} wanted here, {} kept", if (arrived) "all here" else "still coming", ticks, here, wanted, kept)
			takeScreenshot("far_terrain_down")
			command("execute in minecraft:overworld run tp @p 0.5 $HIGH 0.5 0 5")
			waitTicks(40)
			takeScreenshot("far_terrain_horizon")
			check(arrived) { "after $ticks ticks, $here of $wanted tiles wanted here" }
			// (Low down, over the ground's real chunks: where they end the far terrain goes on, at the same heights.)
			var ground = 64
			onServer { ground = it.overworld().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 0, 0) }
			command("execute in minecraft:overworld run tp @p 0.5 ${ground + LOW} 0.5 0 8")
			var settled = 0
			while (settled < WAIT_TICKS && (computeOnClient { LodTerrain.wantedHere < LodTerrain.wantedLast } || !computeOnClient { mc ->
					val p = mc.player!!.blockPosition(); (-6..6).all { dx -> (-6..6).all { dz -> mc.level!!.hasChunk((p.x shr 4) + dx, (p.z shr 4) + dz) } } })) {
				waitTicks(20)
				settled += 20
			}
			waitTicks(60)
			CreateAstronautics.LOGGER.info("Far terrain: low, over the chunks at {} after {} ticks", ground + LOW, settled)
			takeScreenshot("far_terrain_meets_chunks")
			// (Away west, looking back east at where it was: its chunks gone, what was seen of them drawn in voxels.)
			command("execute in minecraft:overworld run tp @p ${-AWAY} ${ground + LOW + 40} 0.5 -90 12")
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
			// (Nearer, the spawn's trees a few hundred blocks off past the loaded chunks, looked at from just over them.)
			command("execute in minecraft:overworld run tp @p ${-AWAY / 2} ${ground + LOW / 2} 0.5 -90 8")
			waitTicks(200)
			takeScreenshot("far_terrain_voxels_close")
			check(voxels > 0) { "no voxel sections drawn of $sections kept" }
			// (Kept on disk, in Voxy's store in the world's voxy/: all let go, it's read back in, and drawn as it was.)
			val store = computeOnClient { mc -> net.kernelpanicsoft.astronautics.client.space.VoxelLod.storeOf(mc.level!!) }
			CreateAstronautics.LOGGER.info("Far terrain: voxels kept in {}", store)
			check(store != null && store.toString().contains("voxy")) { "no store: $store" }
			val readBefore = computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.forget(); net.kernelpanicsoft.astronautics.client.space.VoxelLod.readIn }
			waitTicks(100)
			val (readAfter, drawnAfter) = computeOnClient { net.kernelpanicsoft.astronautics.client.space.VoxelLod.readIn to net.kernelpanicsoft.astronautics.client.space.VoxelLod.drawnLast }
			CreateAstronautics.LOGGER.info("Far terrain: let go and read back: {} sections read in, {} drawn", readAfter - readBefore, drawnAfter)
			takeScreenshot("far_terrain_voxels_read_back")
			check(readAfter > readBefore && drawnAfter > 0) { "${readAfter - readBefore} sections read back, $drawnAfter drawn" }
		}
	}

	private companion object {
		const val HIGH = 2000.0
		const val LOW = 60
		const val AWAY = 600
		const val WAIT_TICKS = 3600
	}
}
