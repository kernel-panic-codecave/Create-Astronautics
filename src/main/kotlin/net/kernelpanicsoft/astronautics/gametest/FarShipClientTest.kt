package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.FarShipView
import net.kernelpanicsoft.astronautics.client.space.ShipLods
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.space.Elsewhere
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SurfaceCrossing
import net.minecraft.server.level.ServerLevel
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.fml.ModList
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.abs

/** A ship seen from farther and farther off (FarShipView): itself near, from voxels past where Sable sends it, coarser as it's farther. */
@Suppress("unused")
class FarShipClientTest {
	@ClientGameTest
	fun ClientGameTestContext.farShips() {
		if (!ClientTestInput.selected("farShips")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val pack = ModList.get().isLoaded("iris")
			val name = if (pack) "pack_farship" else "farship"
			if (pack) { PackSeen.reload(); waitTicks(60) }
			val earth = computeOnClient {
				val galaxy = GalaxyWorld.client!!
				SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }.path
			}
			command("execute as @p at @p run astronautics planet orbit $earth")
			for (i in 0 until 40) {
				if (computeOnClient { it.level?.dimension()?.let(LocalFrames::clientFrame) != null }) break
				waitTicks(5)
			}
			waitTicks(40)
			var where = ""
			onServer { server ->
				val level = server.playerList.players.first().serverLevel()
				where = level.dimension().location().toString()
				check(LocalFrames.idOf(level.dimension()) != null) { "not in a frame: $where" }
				for (x in -3..3) for (z in -2..2) level.setChunkForced(x, z, true)
				val blocks = ArrayList<BlockPos>()
				fun put(x: Int, y: Int, z: Int, state: BlockState) = BlockPos(x, y, z).let { if (it !in blocks) blocks += it; level.setBlock(it, state, 2) }
				// (A hull open at one end, glass over its middle, an arch under it and a mast a block thick on top.)
				for (x in -20..20) for (y in 0..8) for (z in -5..5) {
					if (y != 0 && y != 8 && z != -5 && z != 5 && x != -20) continue
					put(x, y, z, (if (y == 8 && x in -8..8 && z in -3..3) Blocks.GLASS else if (y == 4) Blocks.ORANGE_CONCRETE else Blocks.WHITE_CONCRETE).defaultBlockState())
				}
				for (y in 9..20) put(-14, y, 0, Blocks.IRON_BLOCK.defaultBlockState())
				for (y in -8..-1) for (x in intArrayOf(-12, 12)) for (z in -2..2) put(x, y, z, Blocks.BLUE_CONCRETE.defaultBlockState())
				for (x in -12..12) for (z in -2..2) put(x, -9, z, Blocks.BLUE_CONCRETE.defaultBlockState())
				SubLevelAssemblyHelper.assembleBlocks(level, BlockPos(0, 0, 0), blocks,
					BoundingBox3i(BlockPos(-20, -9, -5), BlockPos(20, 20, 5)))
			}
			val problems = ArrayList<String>()
			for (distance in (System.getProperty("astronautics.farship")?.split(',')?.map(String::toInt) ?: listOf(60, 280, 330, 340, 700, 1500, 3000))) {
				// (From its open end, a little under it.)
				val k = distance / 60.0
				// (Round where it is: the frame's recentred as you go off from it.)
				var ship = Vector3d()
				onServer { server -> ship = Vector3d(LocalFrames.ships(server.playerList.players.first().serverLevel()).single().logicalPose().position()) }
				command("execute in $where run tp @p ${ship.x + 48 * k} ${ship.y - 14 * k} ${ship.z + 33 * k} facing ${ship.x} ${ship.y} ${ship.z}")
				waitTicks(160)
				takeScreenshot("${name}_${distance.toString().padStart(4, '0')}")
				val (level, itself) = computeOnClient { mc -> ShipLods.seen(mc.level!!).values.firstOrNull() to SubLevelContainer.getContainer(mc.level!!)!!.allSubLevels.count { !it.isRemoved } }
				CreateAstronautics.LOGGER.info("Far ship from {}: {} itself here, voxels at level {}", distance, itself, level)
				if (distance < 300 && level != null) problems += "drawn from voxels from $distance blocks, though it's here"
				if (distance > 330 && level == null) problems += "not drawn from $distance blocks"
			}
			// (Turned, built on and set going, from 700 blocks off: the copy as the ship itself is.)
			lateinit var id: UUID
			fun beside(k: Double) {
				var at = Vector3d()
				onServer { server -> at = Vector3d(LocalFrames.ships(server.playerList.players.first().serverLevel()).single().logicalPose().position()) }
				command("execute in $where run tp @p ${at.x + 48 * k} ${at.y - 14 * k} ${at.z + 33 * k} facing ${at.x} ${at.y} ${at.z}")
				waitTicks(160)
			}
			beside(700 / 60.0)
			onServer { server ->
				val level = server.playerList.players.first().serverLevel()
				val ship = LocalFrames.ships(level).single()
				id = ship.uniqueId
				val middle = ship.plot.centerBlock
				for (x in -6..6) for (y in 0..12) level.setBlock(middle.offset(x, y, 6), Blocks.RED_CONCRETE.defaultBlockState(), 2)
				(SubLevelContainer.getContainer(level) as ServerSubLevelContainer).physicsSystem().pipeline
					.teleport(ship, Vector3d(ship.logicalPose().position()), Quaterniond().rotateXYZ(0.5, 0.7, 0.4))
			}
			waitTicks(100)
			beside(700 / 60.0)
			takeScreenshot("${name}_turned_0700")
			onServer { server -> RigidBodyHandle.of(LocalFrames.ships(server.playerList.players.first().serverLevel()).single())!!.addLinearAndAngularVelocity(Vector3d(0.0, 20.0, 0.0), Vector3d()) }
			waitTicks(20)
			// (By the clock, not the ticks: a frame's never just a tick after another. In blocks a second.)
			val steps = ArrayList<Double>()
			var then = System.nanoTime()
			val began = then
			var last = computeOnClient { Vector3d(FarShipView.place(id)!!.first) }
			val first = last
			repeat(40) { waitTicks(1); val now = computeOnClient { Vector3d(FarShipView.place(id)!!.first) }; val at = System.nanoTime(); steps += (now.y - last.y) / ((at - then) / 1e9); then = at; last = now }
			val gone = (last.y - first.y) / ((then - began) / 1e9)
			CreateAstronautics.LOGGER.info("Far ship going: {} blocks a second, tick by tick {}", gone, steps.map { it.toInt() })
			if (steps.min() < 0.0) problems += "a far ship goes back and forth: $steps"
			if (gone !in 14.0..26.0) problems += "a far ship at 20 blocks a second goes $gone"
			onServer { server -> RigidBodyHandle.of(LocalFrames.ships(server.playerList.players.first().serverLevel()).single())!!.addLinearAndAngularVelocity(Vector3d(0.0, -20.0, 0.0), Vector3d()) }
			beside(1.0)
			takeScreenshot("${name}_turned_0060")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}

	/** A long ship built in [level] round [at], its chunks kept: its id. */
	private fun build(level: ServerLevel, at: BlockPos): UUID {
		for (x in -5..5) for (z in -2..2) level.setChunkForced((at.x shr 4) + x, (at.z shr 4) + z, true)
		val before = LocalFrames.ships(level).mapTo(HashSet()) { it.uniqueId }
		val blocks = ArrayList<BlockPos>()
		for (x in -60..60) for (y in 0..16) for (z in -10..10) {
			if (y != 0 && y != 16 && z != -10 && z != 10 && x != -60 && x != 60) continue
			val block = if (y in 7..9) Blocks.ORANGE_CONCRETE else if (x > 40) Blocks.RED_CONCRETE else Blocks.WHITE_CONCRETE
			blocks += at.offset(x, y, z).also { level.setBlock(it, block.defaultBlockState(), 2) }
		}
		SubLevelAssemblyHelper.assembleBlocks(level, at, blocks, BoundingBox3i(at.offset(-60, 0, -10), at.offset(60, 16, 10)))
		return LocalFrames.ships(level).single { it.uniqueId !in before }.uniqueId
	}

	/** A ship put away with its chunks, 1 500 blocks off, still seen; and so after the world's been left and opened again, those never loaded since. */
	@ClientGameTest
	fun ClientGameTestContext.shipsKept() {
		if (!ClientTestInput.selected("shipsKept")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val name = if (ModList.get().isLoaded("iris")) { PackSeen.reload(); waitTicks(60); "pack_kept" } else "kept"
			val earth = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }.path }
			command("execute as @p at @p run astronautics planet orbit $earth")
			waitTicks(100)
			lateinit var id: UUID
			var where = ""
			onServer { server -> server.playerList.players.first().serverLevel().let { where = it.dimension().location().toString(); id = build(it, BlockPos(0, 0, 0)) } }
			waitTicks(60)
			var at = Vector3d()
			onServer { server -> at = Vector3d(LocalFrames.ships(server.playerList.players.first().serverLevel()).single().logicalPose().position()) }
			command("execute in $where run tp @p ${at.x + 1100} ${at.y + 300} ${at.z + 1000} facing ${at.x} ${at.y} ${at.z}")
			waitTicks(100)
			onServer { server -> server.playerList.players.first().serverLevel().let { level -> for (chunk in level.forcedChunks.toLongArray()) level.setChunkForced(ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false) } }
			val problems = ArrayList<String>()
			fun look(what: String) {
				waitTicks(200)
				var loaded = 0
				onServer { server -> loaded = LocalFrames.ships(server.playerList.players.first().serverLevel()).size }
				takeScreenshot("${name}_$what")
				val level = computeOnClient { mc -> ShipLods.seen(mc.level!!)[id] }
				CreateAstronautics.LOGGER.info("Far ship kept, {}: voxels at level {}, {} loaded", what, level, loaded)
				if (level == null) problems += "$what: not drawn"
				if (loaded != 0) problems += "$what: its chunks are loaded"
			}
			look("before")
			reopen()
			look("after")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}

	/** Ships in other levels: one in another frame, from yours; one over the ground, from under it; one on the ground, from along it and from orbit. */
	@ClientGameTest
	fun ClientGameTestContext.shipsElsewhere() {
		if (!ClientTestInput.selected("shipsElsewhere")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			for (setup in listOf("gamemode spectator @a", "gamerule doWeatherCycle false", "weather clear", "time set noon")) command(setup)
			val pack = ModList.get().isLoaded("iris")
			val name = if (pack) "pack_elsewhere" else "elsewhere"
			if (pack) { PackSeen.reload(); waitTicks(60) }
			val problems = ArrayList<String>()
			lateinit var id: UUID
			fun away(): Vector3d? = computeOnClient { mc ->
				val eye = mc.gameRenderer.mainCamera.position
				FarShipView.away(mc.level!!, Vector3d(eye.x, eye.y, eye.z), id)
			}
			/** Turned to look at the ship, wherever it is. */
			fun face(what: String): Vector3d? {
				val to = away()
				if (to == null) { problems += "$what: not told of it"; return null }
				onServer { server ->
					val player = server.playerList.players.first()
					server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
						"execute in ${player.level().dimension().location()} run tp ${player.scoreboardName} ${player.x} ${player.y} ${player.z} facing ${player.x + to.x} ${player.eyeY + to.y} ${player.z + to.z}")
				}
				return to
			}
			fun look(what: String, shape: Boolean) {
				val to = face(what) ?: return
				waitTicks(4)
				takeScreenshot("${name}_$what")
				val (level, points) = computeOnClient { mc -> ShipLods.seen(mc.level!!)[id] to FarShipView.points }
				CreateAstronautics.LOGGER.info("Far ship elsewhere, {}: {} blocks off, voxels at level {}, {} points, at pixel {}", what, to.length().toInt(), level, points, computeOnClient { FarShipView.pixel })
				if (shape && level == null) problems += "$what: not drawn"
			}

			// (In a frame 9 000 blocks along the same orbit.)
			val earth = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }.path }
			command("execute as @p at @p run astronautics planet orbit $earth")
			waitTicks(100)
			var expected = 0.0
			onServer { server ->
				val mine = LocalFrames.frame(server, server.playerList.players.first().level().dimension())!!
				val t = LocalFrames.now(server)
				val r = DoubleArray(3); val v = DoubleArray(3)
				mine.at(t, r, v)
				val a = 9000.0 / (Vector3d(r[0], r[1], r[2]).length() * Grid.scale(GalaxyWorld.of(server), mine.parent))
				fun on(p: DoubleArray) = Vector3d(p[0], p[1], p[2]).rotateY(a).let { doubleArrayOf(it.x, it.y, it.z) }
				val (_, level) = LocalFrames.make(server, mine.parent, on(r), on(v))
				id = build(level, BlockPos(0, 0, 0))
				expected = 9000.0
			}
			waitTicks(200)
			away()?.let { if (it.length() !in expected - 200.0..expected + 200.0) problems += "a ship $expected off is ${it.length()} off" }
			look("frame", true)
			// (Smooth: on one orbit, as far off as it was, whatever's told when.)
			val offs = ArrayList<Double>()
			repeat(60) { waitTicks(1); away()?.let { offs += it.length() } }
			CreateAstronautics.LOGGER.info("Far ship elsewhere, how far off: {}", offs.map { "%.3f".format(it) })
			if (offs.isEmpty() || offs.zipWithNext { a, b -> abs(b - a) }.max() > 0.5) problems += "a ship in another frame jumps: $offs"

			// (Too far off on that orbit to have a shape: a point.)
			onServer { server ->
				val mine = LocalFrames.frame(server, server.playerList.players.first().level().dimension())!!
				val r = DoubleArray(3); val v = DoubleArray(3)
				mine.at(LocalFrames.now(server), r, v)
				val a = -200_000.0 / (Vector3d(r[0], r[1], r[2]).length() * Grid.scale(GalaxyWorld.of(server), mine.parent))
				fun on(p: DoubleArray) = Vector3d(p[0], p[1], p[2]).rotateY(a).let { doubleArrayOf(it.x, it.y, it.z) }
				id = build(LocalFrames.make(server, mine.parent, on(r), on(v)).second, BlockPos(0, 0, 0))
			}
			waitTicks(200)
			look("point", false)
			if (computeOnClient { FarShipView.points } != 1) problems += "a ship too far off for a shape is no point"

			// (Over the ground, going up as it goes round with it, from just under where the ground's level ends.)
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			onServer { server ->
				val overworld = server.overworld()
				val t = LocalFrames.now(server)
				val key = SphereFrames.mapKey(galaxy.home.id, earth)
				val grid = Grid.scale(galaxy, key)
				val top = SurfaceCrossing.top(overworld)
				val chart = Elsewhere.of(galaxy, { LocalFrames.frame(server, it) }, overworld.dimension(), overworld.seaLevel, Vector3d(1000.0, top + 3000.0, 1000.0), t)!!
				val then = Elsewhere.of(galaxy, { LocalFrames.frame(server, it) }, overworld.dimension(), overworld.seaLevel, Vector3d(1000.0, top + 3100.0, 1000.0), t + 1.0)!!
				val play = SystemDimensions.play(galaxy.system(galaxy.home))
				val body = play.body(earth)!!
				val c = DoubleArray(3).also { play.position(body, t, it) }
				val d = DoubleArray(3).also { play.position(body, t + 1.0, it) }
				val k = SphereFrames.SYSTEM_GRID / grid
				val r = DoubleArray(3) { (chart.at[it] - c[it]) * k }
				val v = DoubleArray(3) { (then.at[it] - d[it]) * k - r[it] }
				val (_, level) = LocalFrames.make(server, key, r, v)
				id = build(level, BlockPos(0, 0, 0))
				server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "execute in minecraft:overworld run tp @a 600 ${top - 300} 700")
			}
			waitTicks(160)
			look("above", true)
			command("execute in minecraft:overworld run tp @p 600 200 700")
			waitTicks(80)
			look("above_far", false)

			// (On the ground, along it; then from orbit over it.)
			onServer { server ->
				for (x in -6..6) for (z in -6..6) for (y in 20 until 220) server.overworld().setBlock(BlockPos(2000 + x, y, 2000 + z), Blocks.STONE.defaultBlockState(), 2)
				id = build(server.overworld(), BlockPos(2000, 220, 2000))
			}
			command("execute in minecraft:overworld run tp @p 2000 260 3200")
			waitTicks(300)
			look("ground", true)
			onServer { server ->
				val overworld = server.overworld()
				val t = LocalFrames.now(server)
				val key = SphereFrames.mapKey(galaxy.home.id, earth)
				val play = SystemDimensions.play(galaxy.system(galaxy.home))
				val body = play.body(earth)!!
				val top = SurfaceCrossing.top(overworld)
				val k = SphereFrames.SYSTEM_GRID / Grid.scale(galaxy, key)
				fun over(up: Double, at: Double): DoubleArray {
					val place = Elsewhere.of(galaxy, { LocalFrames.frame(server, it) }, overworld.dimension(), overworld.seaLevel, Vector3d(2000.0, top + up, 6000.0), at)!!.at
					val c = DoubleArray(3).also { play.position(body, at, it) }
					return DoubleArray(3) { (place[it] - c[it]) * k }
				}
				val r = over(1000.0, t)
				val v = over(1100.0, t + 1.0).let { n -> DoubleArray(3) { n[it] - r[it] } }
				val (_, level) = LocalFrames.make(server, key, r, v)
				server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "execute in ${level.dimension().location()} run tp @a 0 0 0")
			}
			waitTicks(160)
			look("ground_from_orbit", false)
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}
}
