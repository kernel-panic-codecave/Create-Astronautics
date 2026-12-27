package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.archie.gametest.TestSingleplayerContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.lod.LodModels
import net.kernelpanicsoft.astronautics.client.lod.LodTree
import net.kernelpanicsoft.astronautics.client.space.LodTerrain
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.client.CloudStatus
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.DensityFunction
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage
import java.util.Random
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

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
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF) }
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
			onServer { ground = it.overworld().getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0) }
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
			val (voxels, sections) = computeOnClient { VoxelLod.drawnLast to VoxelLod.kept }
			CreateAstronautics.LOGGER.info("Far terrain: away {} ticks; {} voxel sections drawn of {} kept", away, voxels, sections)
			takeScreenshot("far_terrain_seen_in_voxels")
			CreateAstronautics.LOGGER.info("Far terrain: voxels {}", computeOnClient { mc -> VoxelLod.treeStats(mc.level!!) })
			waitTicks(300)
			CreateAstronautics.LOGGER.info("Far terrain: voxels 300 ticks on {}", computeOnClient { mc -> VoxelLod.treeStats(mc.level!!) })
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
			val store = computeOnClient { mc -> VoxelLod.storeOf(mc.level!!) }
			CreateAstronautics.LOGGER.info("Far terrain: voxels kept in {}", store)
			check(store != null && store.toString().replace('\\', '/').contains("astronautics/lod")) { "no store: $store" }
			val readBefore = computeOnClient { VoxelLod.forget(); VoxelLod.readIn }
			// (Made again from the top: its tiles come again, then what's seen's read in under them.)
			var again = 0
			while (again < WAIT_TICKS && (computeOnClient { VoxelLod.readIn } <= readBefore ||
					computeOnClient { VoxelLod.drawnLast } == 0)) { waitTicks(20); again += 20 }
			waitTicks(100)
			val (readAfter, drawnAfter) = computeOnClient { VoxelLod.readIn to VoxelLod.drawnLast }
			CreateAstronautics.LOGGER.info("Far terrain: let go and read back: {} sections read in, {} drawn", readAfter - readBefore, drawnAfter)
			takeScreenshot("far_terrain_voxels_read_back")
			check(readAfter > readBefore && drawnAfter > 0) { "${readAfter - readBefore} sections read back, $drawnAfter drawn" }
		}
	}

	/**
	 * What's tinted by biome of a grass block in the far terrain is what the game tints: all its top, the grass along the top of
	 * its sides (laid over their dirt), none of its bottom.
	 */
	@ClientGameTest
	fun ClientGameTestContext.grassSidesTakeTheirBiome() {
		if (!ClientTestInput.selected("grassSidesTakeTheirBiome")) return
		withTestWorld(seed = "20", ponderflat = false) {
			val worker = Executors.newSingleThreadExecutor()
			val faces = computeOnClient { LodModels(worker).use { it.tinted(Blocks.GRASS_BLOCK.defaultBlockState()) } }
			worker.shutdown()
			CreateAstronautics.LOGGER.info("Far grass: how its faces are tinted: {}", faces)
			check(faces != null && faces[0].first == 0 && faces[1].first == 2) { "a grass block's bottom and top: $faces" }
			check(faces.drop(2).all { it.first == 1 && it.second in 0.1..0.6 }) { "a grass block's sides: $faces" }
		}
	}

	/**
	 * Come down on ground nobody's been to, what's seen of it 5, 10, 20 and 40 seconds on: rough ground past the player's chunks till
	 * finer comes, not a hole (LodTree.standInMost). Shot at a few places on land, far apart, and at others as it would be with nothing rougher than
	 * 32 pixels a voxel drawn, to be held against one another.
	 */
	@ClientGameTest
	fun ClientGameTestContext.groundComesSoon() {
		if (!ClientTestInput.selected("groundComesSoon")) return
		withTestWorld(seed = "20", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF) }
			val usual = computeOnClient { LodTree.standInMost }
			try {
				// (Hills, each at least 60 000 blocks from the last.)
				val places = ArrayList<BlockPos>()
				onServer { server ->
					val level = server.overworld()
					val random = Random(3)
					for (tried in 0 until 20_000) {
						if (places.size == 4) break
						val x = random.nextInt(1_200_000) - 600_000; val z = random.nextInt(800_000) - 400_000
						if (places.any { hypot((it.x - x).toDouble(), (it.z - z).toDouble()) < 60_000.0 }) continue
						fun top(x: Int, z: Int) = level.chunkSource.generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, level.chunkSource.randomState())
						val y = top(x, z)
						if (y in 80..130 && listOf(-300, 0, 300).all { top(x + it, z + 300) > 68 }) places += BlockPos(x, y, z)
					}
				}
				check(places.size == 4) { "only ${places.size} hills found" }
				for ((n, most) in listOf(32.0, usual, usual, 32.0).withIndex()) {
					runOnClient { LodTree.standInMost = most }
					val x = places[n].x
					command("execute in minecraft:overworld run tp @p $x.5 ${places[n].y + LOW} ${places[n].z}.5 0 12")
					var waited = 0
					for (seconds in listOf(5, 10, 20, 40)) {
						waitTicks(seconds * 20 - waited); waited = seconds * 20
						CreateAstronautics.LOGGER.info("Ground comes: {} at {}, {} s in: {}", if (most == usual) "rough" else "none", x, seconds, computeOnClient { mc -> VoxelLod.progress(mc.level!!) })
						takeScreenshot("ground_comes_${n / 2}_${if (most == usual) "rough" else "none"}_${"%02d".format(seconds)}")
					}
				}
			} finally { runOnClient { LodTree.standInMost = usual } }
		}
	}

	/**
	 * At the overworld's east edge (its map's: Earth's, 8,000,000 blocks round), looking east across it. [EDGE_BACK]
	 * blocks short of it, past where Immersive Portals draws its portals (the render distance), the far side's far
	 * terrain goes on past it in the camera's own view. [EDGE_NEAR] short of it, low and then high, through its portals,
	 * the far side's real chunks and then its far terrain, drawn again there from this frame's choice. Shot each way.
	 */
	@ClientGameTest
	fun ClientGameTestContext.farTerrainAcrossEdge() {
		if (!ClientTestInput.selected("farTerrainAcrossEdge")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF) }
			val edge = computeOnClient { mc -> PlanetGravity.of(mc.level!!)?.shape?.let { it.centreX + it.half } }
			check(edge != null) { "the overworld's no planet here" }
			for ((name, back, up, pitch) in listOf(EdgeShot("far", EDGE_BACK, LOW, 8), EdgeShot("low", EDGE_NEAR, LOW, 8), EdgeShot("high", EDGE_NEAR, 400, 20))) {
				val x = edge - back
				var ground = 64
				onServer { ground = it.overworld().getChunk(x shr 4, 0).getHeight(Heightmap.Types.WORLD_SURFACE, x and 15, 0) + 1 }
				val y = ground + up
				val acrossBefore = computeOnClient { LodTerrain.acrossDrawn }
				command("execute in minecraft:overworld run tp @p $x $y 0.5 -90 $pitch")
				var ticks = 0
				// (Three looks running with nothing still to come: between one level's sections and the next's there's a moment of that.)
				var still = 0
				while (ticks < WAIT_TICKS && still < 3) {
					waitTicks(20); ticks += 20
					still = if (computeOnClient { mc -> VoxelLod.progress(mc.level!!).second > 0 || !mc.level!!.hasChunk((x shr 4) + 4, 0) }) 0 else still + 1
				}
				// (The far side's chunk just past the edge, loaded through its portal.)
				fun farSide() = computeOnClient { mc -> mc.level!!.hasChunk(-edge shr 4, 0) }
				while (back == EDGE_NEAR && ticks < WAIT_TICKS && !farSide()) { waitTicks(20); ticks += 20 }
				waitTicks(100)
				if (back == EDGE_NEAR) check(farSide()) { "the far side's chunks never came ($name)" }
				val (drawn, asking, tiles) = computeOnClient { mc -> VoxelLod.progress(mc.level!!) }
				val across = computeOnClient { LodTerrain.acrossDrawn } - acrossBefore
				CreateAstronautics.LOGGER.info("Far terrain: at the edge: {} portal views, the last {}; edge portals here {}", computeOnClient { LodTerrain.portalViews },
					computeOnClient { LodTerrain.lastPortalShift },
					computeOnClient { mc -> GlobalPortalStorage.getGlobalPortals(mc.level!!).filter { it.portalTag == PlanetSurfaces.EDGE_TAG }.map { "${it.originPos} -> ${it.destPos}" } })
				CreateAstronautics.LOGGER.info("Far terrain: at the edge ({}, {} after {} ticks): {} sections drawn, {} asked for, {} tiles; drawn across it {} times",
					name, x, ticks, drawn, asking, tiles, across)
				takeScreenshot("far_terrain_across_edge_$name")
				check(computeOnClient { mc -> PlanetSurfaces.wraps(mc.level!!) }) { "no edge portals here" }
				if (back == EDGE_NEAR) check(across > 0) { "the far terrain never drawn across the edge ($name)" }
				// (Just past the loaded chunks, ahead: what the far terrain has there, and what the server's generator does.)
				for (ahead in listOf(160, 250)) {
					val ax = x + ahead
					var truth = ""
					onServer { s ->
						val o = s.overworld()
						val gen = o.chunkSource.generator
						val biome = gen.biomeSource.getNoiseBiome(ax shr 2, 64 shr 2, 0, o.chunkSource.randomState().sampler())
						val top = gen.getBaseHeight(ax, 0, Heightmap.Types.WORLD_SURFACE_WG, o, o.chunkSource.randomState())
						truth = "${biome.unwrapKey().map { it.location().toString() }.orElse("?")}, top ${top - 1}"
					}
					CreateAstronautics.LOGGER.info("Far terrain: at the edge, {} ahead: generator {}; far terrain {}", ahead, truth,
						computeOnClient { mc -> VoxelLod.columnAt(mc.level!!, ax, 0) })
				}
			}
		}
	}

	/**
	 * Over a fold (the overworld's ground its globe's: -Dastronautics.folded=true, else passed by): from [EDGE_NEAR]
	 * blocks short of the north or south edge, the far terrain past it is what the server's generator has there, and what's on the
	 * map where that really is; flown over, you're there, heading the other way by the grid, and what's in sight is as
	 * it was. Shot before the edge and after.
	 */
	@ClientGameTest
	fun ClientGameTestContext.farTerrainOverFold() {
		if (!ClientTestInput.selected("farTerrainOverFold")) return
		if (!System.getProperty("astronautics.folded").toBoolean()) return
		// (A seed with land along its folds: many have none.)
		withTestWorld(seed = "20", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF) }
			val shape = computeOnClient { mc -> PlanetGravity.of(mc.level!!)!!.shape }
			check(shape.folded) { "the overworld doesn't fold" }
			// (Which way it's flown over: −1 the north edge, 1 the south.)
			var way = -1
			// (Dry land on both sides of it, well off its corners: on any half of either edge.)
			var x = 0
			onServer { server ->
				val o = server.overworld(); val gen = o.chunkSource.generator; val state = o.chunkSource.randomState()
				fun dry(x: Int, z: Int) = gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, o, state) > gen.seaLevel + 2
				val found = (shape.half / 8 until shape.half * 7 / 8 step 512).asSequence().flatMap { at -> listOf(at to -1, -at to -1, at to 1, -at to 1) }
					.filter { (x, way) -> state.router().continents().compute(DensityFunction.SinglePointContext(x, 64, way * shape.halfZ)) > 0.05 }
					.firstOrNull { (x, way) -> listOf(-300, -120, 80, 300).all { d -> dry(x, way * (shape.halfZ + d)) } }
				if (found != null) { x = found.first; way = found.second }
			}
			check(x != 0) { "no land along the folds" }
			val edge = way * shape.halfZ
			val from = edge - way * EDGE_NEAR
			val past = if (x > 0) shape.half - x else -shape.half - x
			var ground = 64
			onServer { ground = it.overworld().getChunk(x shr 4, from shr 4).getHeight(Heightmap.Types.WORLD_SURFACE, x and 15, from and 15) + 1 }
			val y = ground + 100
			fun settle() {
				var ticks = 0; var still = 0
				while (ticks < WAIT_TICKS && still < 3) {
					waitTicks(20); ticks += 20
					still = if (computeOnClient { mc -> VoxelLod.progress(mc.level!!).second > 0 }) 0 else still + 1
				}
				CreateAstronautics.LOGGER.info("Far terrain over the fold: settled ({}) after {} ticks", still >= 3, ticks)
				waitTicks(100)
			}
			command("execute in minecraft:overworld run tp @p $x $y $from ${if (way < 0) 180 else 0} 15")
			val before = computeOnClient { LodTerrain.acrossDrawn }
			settle()
			check(computeOnClient { LodTerrain.acrossDrawn } > before) { "the far terrain never drawn over the fold" }
			takeScreenshot("far_terrain_fold_before")
			// (Past it: its columns there, against the generator's there; and against the map's own where that is.)
			var same = 0; var asked = 0
			for (d in listOf(200, 260, 320, 400)) for (e in listOf(-120, 0, 120)) {
				val px = x + e; val pz = edge + way * d
				val move = shape.onto(px.toLong(), pz.toLong())
				var truth = 0
				onServer { val o = it.overworld(); truth = o.chunkSource.generator.getBaseHeight(px, pz, Heightmap.Types.OCEAN_FLOOR_WG, o, o.chunkSource.randomState()) - 1 }
				val here = computeOnClient { mc -> VoxelLod.columnAt(mc.level!!, px, pz) }
				val there = computeOnClient { mc -> VoxelLod.columnAt(mc.level!!, move.blockX(px.toLong()).toInt(), move.blockZ(pz.toLong()).toInt()) }
				CreateAstronautics.LOGGER.info("Far terrain over the fold at {} {}: {} | on the map, {} | the generator's top {}", px, pz, here, there, truth)
				val finest = Regex("top (-?\\d+)").find(here)?.groupValues?.get(1)?.toInt() ?: continue
				asked++
				if (abs(finest - truth) <= 6) same++
			}
			// (Over it: turned, still going, and the same in sight.)
			// (Pushed on till it's over, and not after: on would be back again.)
			var ticks = 0
			while (ticks < 400 && computeOnClient { mc ->
				val short = abs(mc.player!!.x - x) < 64.0
				if (short) mc.player!!.setDeltaMovement(0.0, 0.0, way * 1.0)
				short
			}) { waitTicks(1); ticks++ }
			runOnClient { it.player!!.deltaMovement = Vec3.ZERO }
			takeScreenshot("far_terrain_fold_crossed")
			val (at, yaw) = computeOnClient { it.player!!.position() to it.player!!.yRot }
			val drawn = computeOnClient { mc -> VoxelLod.progress(mc.level!!) }
			CreateAstronautics.LOGGER.info("Far terrain over the fold: crossed after {} ticks to {}, facing {}; {} sections drawn, {} to come; {} of {} columns as they should be", ticks, at, yaw, drawn.first, drawn.second, same, asked)
			settle()
			takeScreenshot("far_terrain_fold_after")
			check(abs(at.x - past) < 2.0) { "crossed at $x to ${at.x}, not $past" }
			check(abs(Mth.wrapDegrees(yaw - if (way < 0) 0f else 180f)) < 5f) { "crossed facing $yaw, not turned" }
			check(asked >= 6 && same >= asked * 3 / 4) { "$same of $asked columns past the fold are the generator's" }
		}
	}

	/**
	 * One of the four places a fold turns about (-Dastronautics.folded=true, else passed by): a floor laid round it, a red
	 * pillar south of it, a blue one west and a yellow one east, shot standing by it looking over the edge, back, and
	 * along it. (To be looked at: each is seen again over the edge, turned half round.)
	 */
	@ClientGameTest
	fun ClientGameTestContext.foldCorner() {
		if (!ClientTestInput.selected("foldCorner")) return
		if (!System.getProperty("astronautics.folded").toBoolean()) return
		withTestWorld(seed = "20", ponderflat = false, sceneView = true) {
			command("gamemode creative @a")
			command("effect give @a minecraft:night_vision infinite 0 true")
			runOnClient { it.options.cloudStatus().set(CloudStatus.OFF) }
			val shape = computeOnClient { mc -> PlanetGravity.of(mc.level!!)!!.shape }
			check(shape.folded) { "the overworld doesn't fold" }
			val x = shape.half / 2; val z = -shape.halfZ
			runOnClient { it.player!!.abilities.flying = true; it.player!!.onUpdateAbilities() }
			command("execute in minecraft:overworld run tp @p $x 90 ${z + 6} 180 10")
			waitTicks(200)
			fun fill(x0: Int, x1: Int, y0: Int, y1: Int, z0: Int, z1: Int, block: String) = command("execute in minecraft:overworld run fill ${x + x0} $y0 ${z + z0} ${x + x1} $y1 ${z + z1} minecraft:$block")
			fill(-20, 19, 80, 80, 0, 19, "white_concrete")
			for (d in 0 until 20 step 4) fill(-20, 19, 80, 80, d, d, "gray_concrete")
			fill(-1, 0, 81, 86, 14, 15, "red_concrete")
			fill(-14, -13, 81, 86, 5, 6, "blue_concrete")
			fill(12, 13, 81, 86, 5, 6, "yellow_concrete")
			fun shot(name: String, dx: Double, y: Double, dz: Double, yaw: Int, pitch: Int) {
				command("execute in minecraft:overworld run tp @p ${x + dx} $y ${z + dz} $yaw $pitch")
				waitTicks(200)
				CreateAstronautics.LOGGER.info("Fold corner: {} from {}", name, computeOnClient { it.player!!.position() })
				takeScreenshot("fold_corner_$name")
			}
			shot("over_the_edge", 0.0, 81.0, 7.0, 180, 5)
			shot("back", 0.0, 81.0, 1.0, 0, 5)
			shot("along", -9.0, 83.0, 1.0, -90, 15)
		}
	}

	/** The ground's top at [x], 0 in the overworld (its chunk made if it isn't). */
	private fun TestSingleplayerContext.groundAt(x: Int): Int {
		var y = 64
		onServer { y = it.overworld().getChunk(x shr 4, 0).getHeight(Heightmap.Types.WORLD_SURFACE, x and 15, 0) + 1 }
		return y
	}

	/** A shot across the map's edge: [back] blocks short of it, [up] over the ground, looking down [pitch] degrees. */
	private data class EdgeShot(val name: String, val back: Int, val up: Int, val pitch: Int)

	private companion object {
		const val HIGH = 2000.0
		const val LOW = 60
		const val AWAY = 600
		const val WAIT_TICKS = 3600
		const val EDGE_BACK = 300
		const val EDGE_NEAR = 80
	}
}
