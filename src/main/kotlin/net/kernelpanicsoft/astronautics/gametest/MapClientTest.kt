package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.content.trains.entity.Train
import com.simibubi.create.content.trains.station.StationScreen
import net.kernelpanicsoft.astronautics.client.map.Lines
import net.kernelpanicsoft.astronautics.map.TrainLines
import net.minecraft.client.gui.components.EditBox
import net.kernelpanicsoft.astronautics.map.Constellations
import net.kernelpanicsoft.astronautics.client.map.Sending
import net.kernelpanicsoft.astronautics.content.flight.plan.Goal
import net.minecraft.world.level.levelgen.GenerationStep
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.core.registries.Registries
import net.kernelpanicsoft.astronautics.client.map.StructureMarks
import net.kernelpanicsoft.astronautics.map.Structures
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.client.map.SignalsScreen
import net.kernelpanicsoft.astronautics.content.flight.trip.Craft
import net.kernelpanicsoft.astronautics.content.flight.trip.Signal
import net.kernelpanicsoft.astronautics.content.flight.trip.Trip
import dev.ryanhcode.sable.companion.math.JOMLConversion
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import org.lwjgl.glfw.GLFW
import org.joml.Quaterniond
import com.mojang.authlib.GameProfile
import dev.ryanhcode.sable.sublevel.SubLevel
import io.netty.channel.embedded.EmbeddedChannel
import net.kernelpanicsoft.astronautics.client.map.ConstellationView
import net.kernelpanicsoft.astronautics.client.map.Guide
import net.kernelpanicsoft.astronautics.map.ShipOwners
import net.minecraft.commands.arguments.EntityAnchorArgument
import net.minecraft.network.Connection
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.CommonListenerCookie
import net.minecraft.world.level.GameType
import net.neoforged.neoforge.network.registration.NetworkRegistry
import org.joml.Vector3d
import net.kernelpanicsoft.astronautics.client.flight.FlightClient
import net.kernelpanicsoft.astronautics.client.flight.NavballPick
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.minecraft.client.Minecraft
import java.nio.file.Path
import net.minecraft.client.Screenshot
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.FittedModule
import net.kernelpanicsoft.astronautics.content.flight.panel.PanelSlot
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.archie.gametest.TestSingleplayerContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.OrbitTracker
import net.kernelpanicsoft.astronautics.client.map.MapClient
import net.kernelpanicsoft.astronautics.client.map.MapOptionsScreen
import net.kernelpanicsoft.astronautics.client.map.MapScreen
import net.kernelpanicsoft.astronautics.client.map.MapSpot
import net.kernelpanicsoft.astronautics.client.map.MapSurvey
import net.kernelpanicsoft.astronautics.client.map.Minimap
import net.kernelpanicsoft.astronautics.client.map.Navball
import net.kernelpanicsoft.astronautics.client.map.Profile
import net.kernelpanicsoft.astronautics.client.map.SystemView
import net.kernelpanicsoft.astronautics.client.map.Waypoint
import net.kernelpanicsoft.astronautics.client.map.WaypointScreen
import net.kernelpanicsoft.astronautics.client.space.VoxelLod
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.MinimapShape
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.land.Land
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.map.Satellites
import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlocks
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlockEntity
import net.kernelpanicsoft.astronautics.client.map.SatelliteScreen
import net.kernelpanicsoft.astronautics.client.map.Surveyed
import net.kernelpanicsoft.astronautics.client.map.Routes
import net.kernelpanicsoft.astronautics.physics.land.Walk
import net.kernelpanicsoft.astronautics.map.MapKey
import net.kernelpanicsoft.astronautics.map.MapTile
import net.kernelpanicsoft.astronautics.map.SharedMaps
import net.kernelpanicsoft.astronautics.physics.galaxy.Conic
import net.kernelpanicsoft.astronautics.physics.galaxy.Constellation
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.space.FarShips
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import java.util.UUID
import kotlin.math.sqrt
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.TimeWarp
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.client.map.WarpBar
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.kernelpanicsoft.astronautics.world.PlanetSurfaces
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.client.tutorial.TutorialSteps
import net.neoforged.fml.ModList
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.random.Random
import net.kernelpanicsoft.astronautics.content.flight.MultiblockMain
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Trajectory
import net.minecraft.world.level.block.DirectionalBlock
import kotlin.math.sqrt

/**
 * The ground's map (client/map): what's loaded round the player is mapped as it is, what's built shows, ground that isn't loaded any more
 * is still there, and all of it again after the world's left and come back to; with pictures of the screen and the minimap.
 */
@Suppress("unused")
class MapClientTest {
	/** Somewhere worth a map: hills with rivers or a lake between them, neither hot nor cold, all along the walk from there. */
	private fun start(server: MinecraftServer): Pair<Int, Int> {
		val level = server.overworld()
		val land = PlanetSurfaces.land(level.chunkSource.randomState()) ?: error("no realistic land")
		val random = Random(3)
		// (The best of what's tried: something like a seventh of it water, some 90 blocks from low to high, half of it woods.)
		return generateSequence { random.nextInt(2_400_000) - 1_200_000 to random.nextInt(1_600_000) - 800_000 }.take(20_000).filter { (x, z) -> land.column(x, z).height in 66.0..120.0 }.take(500).minBy { (x, z) ->
			val all = (-3..10).flatMap { i -> (-4..7).map { j -> land.column(x + 110 * i, z + 110 * j) } }
			val wet = all.count { it.water != Land.NONE || it.height < 62 } / all.size.toDouble()
			val high = all.maxOf { it.height } - all.minOf { it.height }
			val woods = (0..8).count { i -> level.getUncachedNoiseBiome(x + 110 * i shr 2, 20, z + 55 * i shr 2).unwrapKey().get().location().path.let { "forest" in it || "taiga" in it } } / 9.0
			6 * abs(wet - 0.15) + abs(high - 90) / 90 + 2 * abs(woods - 0.5)
		}
	}

	/** What the map has at ([x], [z]). */
	private fun at(x: Int, z: Int): MapSpot? {
		val answer = CompletableFuture<MapSpot?>()
		(MapClient.here ?: error("no map here")).map.ask(x, z) { answer.complete(it) }
		return answer.get(60, TimeUnit.SECONDS)
	}

	/** Waits till every chunk that's come has been read, and the pictures of it are made. */
	private fun ClientGameTestContext.mapped() {
		for (i in 0 until 1200) {
			if (computeOnClient { it.levelRenderer.hasRenderedAllSections() && MapSurvey.waiting == 0 }) break
			waitTick()
		}
		waitTicks(100)
	}

	/** The navball in space: in orbit round Earth, going east, its prograde mark is where the way you go is; and it's on the map too. */
	@ClientGameTest
	fun ClientGameTestContext.navball() {
		if (!ClientTestInput.selected("navball")) return
		val under = if (ModList.get().isLoaded("iris")) "_pack" else ""
		withTestWorld {
			val config = AstronauticsConfig.Client.Map
			val kept = config.minimap
			try {
				command("gamemode spectator @a")
				val earth = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true } }
				command("execute as @p at @p run astronautics planet orbit ${earth.path}")
				for (i in 0 until 40) { if (computeOnClient { it.level?.dimension()?.let(LocalFrames::clientFrame) != null }) break; waitTicks(5) }
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); it.player!!.yRot = 180f; it.player!!.xRot = 10f; config.minimap = true; Minimap.hidden = false }
				waitTicks(80)
				val at = computeOnClient { Navball.attitude() } ?: error("no attitude in space")
				val marks = at.marks.toMap()
				val prograde = marks[FlightMark.PROGRADE] ?: error("no prograde: going ${at.velocity}")
				CreateAstronautics.LOGGER.info("Map: columns apart, navball: over {}, {} up, {} a second, prograde {} of the nose, {} of up, {} of east", at.body?.name, at.altitude,
					at.velocity!!.length(), prograde.dot(at.forward), prograde.dot(at.sky), prograde.dot(at.east))
				check(at.body?.name == earth.name) { "it's over ${at.body?.name}" }
				check(abs(prograde.dot(at.sky)) < 0.02) { "on a round orbit, prograde's ${prograde.dot(at.sky)} up" }
				check(prograde.dot(at.east) > 0.7) { "an orbit going east, prograde's ${prograde.dot(at.east)} east" }
				check(abs(marks[FlightMark.NORMAL]!!.dot(at.sky)) < 0.02 && marks[FlightMark.RADIAL_OUT]!!.dot(at.sky) > 0.99) { "its marks aren't at right angles" }
				takeScreenshot("map_navball$under")
				// (Looking along the way it goes.)
				runOnClient { mc -> mc.player!!.let { it.yRot = toDegrees(atan2(-prograde.x, prograde.z)).toFloat(); it.xRot = -toDegrees(asin(prograde.y)).toFloat() } }
				waitTicks(20)
				val along = computeOnClient { Navball.attitude()!!.let { now -> now.marks.toMap()[FlightMark.PROGRADE]!!.dot(now.forward) } }
				check(along > 0.98) { "looking prograde, its mark's $along of the nose" }
				takeScreenshot("map_navball_prograde$under")
				runOnClient { it.setScreen(MapScreen(null)) }
				// (It opens on the system, round the body it's by, the way ahead drawn.)
				waitTicks(60)
				val (round, ahead) = computeOnClient { (it.screen as MapScreen).system?.focus?.name to OrbitTracker.current?.points?.size }
				check(round == earth.name && (ahead ?: 0) > 10) { "opened in orbit, it's on $round, $ahead points of the orbit ahead" }
				takeScreenshot("map_system_orbit$under")
				runOnClient { (it.screen as MapScreen).toGalaxy(40.0) }
				// (Its stars are found off the game's thread.)
				for (i in 0 until 60) { if (computeOnClient { (it.screen as MapScreen).galaxy!!.shownIds.isNotEmpty() }) break; waitTicks(20) }
				check(computeOnClient { (it.screen as MapScreen).galaxy!!.shownIds.isNotEmpty() }) { "no stars on the map from space" }
				waitTicks(20)
				takeScreenshot("map_navball_screen$under")
				runOnClient { it.setScreen(null) }
				if (under.isEmpty()) flown(this)
			} finally {
				runOnClient { it.setScreen(null); config.minimap = kept; Minimap.hidden = true }
			}
		}
	}

	/** Burns planned standing on the ground, the game held still meanwhile: they go on the orbit it'd be come up to, and are kept for when it has. */
	@ClientGameTest
	fun ClientGameTestContext.groundPlan() {
		if (!ClientTestInput.selected("groundPlan")) return
		withTestWorld {
			command("gamemode creative @a")
			waitTicks(40)
			onServer { server ->
				val player = server.playerList.players.first()
				val level = player.serverLevel()
				val at = player.blockPosition().offset(4, 2, 0)
				val all = ArrayList<BlockPos>()
				for (dx in -1..1) for (dz in -1..1) at.offset(dx, 0, dz).also { level.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_ALL); all += it }
				level.setBlock(at.above(), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
				all += at.above()
				SubLevelAssemblyHelper.assembleBlocks(level, at, all, BoundingBox3i(at.offset(-1, 0, -1), at.offset(1, 1, 1)))
			}
			waitTicks(40)
			fun computer(level: Level) = Flight.loaded(level).firstNotNullOf { level.getBlockEntity(it) as? FlightComputerBlockEntity }
			fun map(mc: Minecraft) = mc.screen as MapScreen
			fun clicked(at: (MapScreen) -> Pair<Double, Double>) = runOnClient { mc -> at(map(mc)).let { (x, y) -> mc.screen!!.mouseClicked(x, y, 0); mc.screen!!.mouseReleased(x, y, 0) } }
			runOnClient { it.setScreen(MapScreen(MapClient.here)); map(it).toSystem() }
			for (i in 0 until 60) { if (computeOnClient { map(it).system!!.plan.here }) break; waitTicks(5) }
			check(computeOnClient { map(it).system!!.plan.here }) { "from the ground there's no way to plan on" }
			runOnClient { mc -> map(mc).system!!.let { v -> v.look(v.focus, 0.9, 1.1, 5.0 * v.focus.radius) } }
			waitTicks(30)
			takeScreenshot("map_ground_orbit")
			val was = computeOnClient { mc -> map(mc).system!!.plan.path!!.arcs[0].let { it.conic.periapsis / it.body.radius } }
			check(abs(was - 1.04) < 0.01) { "it'd be come up to $was radii" }
			// (Held still: nothing goes on, the client's ticks neither, but it's still planned.)
			runOnClient { map(it).keyPressed(GLFW.GLFW_KEY_SPACE, 0, 0) }
			Thread.sleep(500)
			val then = computeOnClient { it.level!!.gameTime }
			Thread.sleep(1000)
			check(computeOnClient { it.isPaused && it.level!!.gameTime == then }) { "paused on the map, the game goes on" }
			clicked { map -> map.system!!.plan.let { plan -> plan.shown(plan.path!!.arcs[0].let { it.from + 0.6 * it.conic.period })!! } }
			runOnClient { mc -> map(mc).system!!.plan.let { plan -> plan.set(plan.path!!.arcs[0].let { Burn(it.to, prograde = 0.06 * sqrt(it.body.gm / it.body.radius)) }) } }
			Thread.sleep(1000)
			// (Taken here: the harness's waits for ticks.)
			runOnClient { mc -> Screenshot.takeScreenshot(mc.mainRenderTarget).use { it.writeToFile(Path.of("build/gametests/screenshots/captures/astronautics_mapclienttest.groundplan_map_ground_paused.png").also { to -> Files.createDirectories(to.parent) }) } }
			runOnClient { map(it).pause() }
			waitTicks(40)
			check(computeOnClient { !it.isPaused && it.level!!.gameTime > then }) { "let on again, the game's still held" }
			var told = ""
			onServer { server -> computer(server.playerList.players.first().serverLevel()).plan.let { told = "${it.before} ${it.burns.size} ${it.burns.firstOrNull()?.time}" } }
			val lap = computeOnClient { mc -> map(mc).system!!.plan.path!!.arcs[0].conic.period }
			CreateAstronautics.LOGGER.info("Map: columns apart, planned on the ground: {}, a lap {} s", told, lap)
			onServer { server -> computer(server.playerList.players.first().serverLevel()).plan.let { plan -> check(plan.before && abs(plan.burns.single().time / lap - 0.6) < 0.05) { "planned on the ground: $told, a lap $lap s" } } }
			check(computeOnClient { map(it).system!!.plan.path!!.burnt } == 1) { "what's planned isn't on the way that's drawn" }
			// (It's too heavy to fly: told so, its plan's kept.)
			runOnClient { map(it).system!!.plan.go() }
			waitTicks(20)
			takeScreenshot("map_ground_up")
			check(computeOnClient { mc -> computer(mc.level!!).plan.let { it.before && it.burns.size == 1 } }) { "sent up, its burns are gone" }
			runOnClient { it.setScreen(null) }
		}
	}

	/** Flying a ship, the navball's nose is the ship's, whichever way it's turned and whichever way the pilot looks. */
	private fun ClientGameTestContext.flown(world: TestSingleplayerContext) {
		world.command("gamemode creative @a")
		waitTicks(10)
		val seat = AstronauticsBlocks.HELM_SEAT.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH)
		val panel = AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(ControlPanelBlock.FACING, Direction.NORTH)
		world.onServer { server ->
			val player = server.playerList.players.first()
			val level = player.serverLevel()
			val at = player.blockPosition()
			val all = ArrayList<BlockPos>()
			for (dx in -2..2) for (dz in -2..2) at.offset(dx, -1, dz).also { level.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_ALL); all += it }
			level.setBlock(at, seat, Block.UPDATE_ALL)
			level.setBlock(at.north(), panel, Block.UPDATE_ALL)
			(level.getBlockEntity(at.north()) as ControlPanelBlockEntity).fit(FittedModule(PanelSlot.FAR_LEFT, ControlModules.YOKE.get()))
			// (A navball beside it, and what turns it.)
			level.setBlock(at.north().east(), panel, Block.UPDATE_ALL)
			(level.getBlockEntity(at.north().east()) as ControlPanelBlockEntity).fit(FittedModule(PanelSlot.FAR_LEFT, ControlModules.NAVBALL.get()))
			// (And a flight plan's screen, its computer, and an engine for it.)
			level.setBlock(at.north().west(), panel, Block.UPDATE_ALL)
			(level.getBlockEntity(at.north().west()) as ControlPanelBlockEntity).fit(FittedModule(PanelSlot.FAR_LEFT, ControlModules.PLAN.get()))
			all += at.north().west()
			at.south(2).let { level.setBlock(it, AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL); all += it }
			at.offset(0, -1, 3).let { pos ->
				val engine = AstronauticsBlocks.ION_THRUSTER.get().defaultBlockState().setValue(DirectionalBlock.FACING, Direction.SOUTH)
				level.setBlock(pos, engine, Block.UPDATE_ALL)
				val main = engine.block as MultiblockMain
				main.build(level, pos, engine)
				all += pos; all += main.spaces(pos, engine)
			}
			for (side in listOf(at.west(2), at.east(2))) level.setBlock(side, AstronauticsBlocks.GYROSCOPE.get().defaultBlockState(), Block.UPDATE_ALL).also { all += side }
			all += at; all += at.north(); all += at.north().east()
			SubLevelAssemblyHelper.assembleBlocks(level, at.below(), all, BoundingBox3i(BlockPos(all.minOf { it.x }, all.minOf { it.y }, all.minOf { it.z }), BlockPos(all.maxOf { it.x }, all.maxOf { it.y }, all.maxOf { it.z })))
		}
		waitTicks(40)
		var helm = BlockPos.ZERO
		world.onServer { server ->
			val player = server.playerList.players.first()
			val level = player.serverLevel()
			helm = Flight.loaded(level).first { (level.getBlockEntity(it) as? ControlPanelBlockEntity)?.flies == true }
			SeatBlock.sitDown(level, helm.south(), player)
		}
		waitTicks(20)
		// (Their own click takes the yoke.)
		runOnClient { mc -> mc.gameMode!!.useItemOn(mc.player!!, InteractionHand.MAIN_HAND, BlockHitResult(Vec3.atLowerCornerOf(helm).add(0.5, 0.75, 0.25), Direction.UP, helm, false)) }
		waitTicks(10)
		check(computeOnClient { FlightClient.helm } == helm) { "clicked, the yoke isn't in hand" }
		val ahead = ControlPanelBlock.forward(panel).let { Vector3d(it.stepX.toDouble(), 0.0, it.stepZ.toDouble()) }
		for ((n, turn) in listOf(Quaterniond(), Quaterniond().rotateYXZ(1.1, 0.5, 0.3)).withIndex()) {
			world.onServer { server ->
				val ship = LocalFrames.ships(server.playerList.players.first().serverLevel()).single()
				val at = ship.logicalPose().position()
				RigidBodyHandle.of(ship)?.let { h -> h.teleport(Vector3d(at.x(), at.y(), at.z()), Quaterniond(turn)); h.addLinearAndAngularVelocity(Vector3d(), h.getAngularVelocity(Vector3d()).negate()) }
			}
			waitTicks(20)
			runOnClient { it.player!!.yRot += 40f }
			waitTicks(5)
			val pose = Quaterniond()
			world.onServer { server -> pose.set(LocalFrames.ships(server.playerList.players.first().serverLevel()).single().logicalPose().orientation()) }
			val nose = pose.transform(Vector3d(ahead))
			val now = computeOnClient { mc -> check(mc.player!!.isPassenger && FlightClient.helm != null) { "not at the helm" }; Navball.attitude()!! }
			CreateAstronautics.LOGGER.info("Map: columns apart, navball flown: the ship's nose {}, the ball's {}, over {}, going {}", nose, now.forward, now.body?.name, now.velocity)
			check(now.altitude < 1.0e6) { "from a ship's seat it's said to be ${now.altitude} up" }
			check(now.forward.dot(nose) > 0.999) { "the ship's nose is $nose, the navball's ${now.forward}" }
			check(n == 0 || nose.dot(ahead) < 0.9) { "the ship wasn't turned" }
			takeScreenshot("map_navball_ship$n")
		}
		marked(world)
		planned(world)
		sentOff(world)
		world.onServer { server -> server.playerList.players.first().stopRiding() }
		shipOrbits(world)
	}

	/** Marks clicked on the panel's navball, one after another as they come into sight: SAS turns the ship's nose to each, and keeps it there round its orbit. */
	private fun ClientGameTestContext.marked(world: TestSingleplayerContext) {
		fun ball(mc: Minecraft) = (mc.level!!.getBlockEntity(FlightClient.helm!!.east()) as ControlPanelBlockEntity).let { it to it.modules.single() }
		for (n in 0 until 3) {
			val (mark, at) = computeOnClient { mc -> ball(mc).let { (panel, fitted) ->
				FlightMark.entries.filter { it != (FlightMark.of(panel.settings[ControlChannels.SAS_MODE.get()])) }.firstNotNullOfOrNull { mark -> NavballPick.where(panel, fitted, mark)?.let { mark to it } }
			} } ?: error("no mark in sight on the navball")
			// (Where a look at it from their eye meets the panel's shape, as the game has it.)
			val done = computeOnClient { mc ->
				val (panel, fitted) = ball(mc)
				val eye = NavballPick.eye(panel)!!.let { Vec3(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }.add(Vec3.atLowerCornerOf(panel.blockPos))
				val hit = panel.blockState.getShape(mc.level!!, panel.blockPos).clip(eye, eye.lerp(at, 1.5), panel.blockPos) ?: error("a look at $mark on the ball misses the panel")
				"${mc.gameMode!!.useItemOn(mc.player!!, InteractionHand.MAIN_HAND, hit)}, picked ${NavballPick.mark(panel, fitted, hit.location)}"
			}
			waitTicks(5)
			val set = computeOnClient { mc -> FlightMark.of(ball(mc).first.settings[ControlChannels.SAS_MODE.get()]) }
			check(set == mark) { "$mark clicked on the navball, SAS holds $set ($done)" }
			waitTicks(160)
			val off = computeOnClient { Navball.attitude()!!.let { now -> now.marks.toMap()[mark]!!.dot(now.forward) } }
			CreateAstronautics.LOGGER.info("Map: columns apart, navball's {} clicked: the nose is {} of it", mark, off)
			check(off > 0.995) { "SAS held to $mark, the nose is $off of it" }
			// (Turned a bit off it, so the next is in sight.)
			runOnClient { it.player!!.xRot = 45f; it.player!!.yRot += 35f }
			waitTicks(5)
			takeScreenshot("map_navball_held$n")
			runOnClient { it.player!!.yRot -= 35f }
			if (n < 2) { nudge(world); waitTicks(4) }
		}
	}

	/**
	 * A flight planned on the map: its path clicked, a burn's there; pulled by its marks and set in its panel, the way on goes with it, out
	 * to the Moon's; and the panel's screen and navball have it too.
	 */
	private fun ClientGameTestContext.planned(world: TestSingleplayerContext) {
		fun plan(mc: Minecraft) = (mc.screen as MapScreen).system!!.plan
		runOnClient { it.setScreen(MapScreen(null)) }
		for (i in 0 until 60) { if (computeOnClient { plan(it).here }) break; waitTicks(5) }
		check(computeOnClient { plan(it).here }) { "a computer aboard, there's no plan to be made" }
		runOnClient { mc -> (mc.screen as MapScreen).system!!.let { it.look(it.focus, 0.9, 1.1, 5.0 * it.focus.radius) } }
		waitTicks(20)
		takeScreenshot("map_plan_none")
		// (Clicked a bit on along it, wherever that's in sight.)
		val (t, at) = computeOnClient { mc ->
			val now = (mc.screen as MapScreen).system!!.now
			val lap = plan(mc).path!!.arcs[0].conic.period
			(4..36).firstNotNullOfOrNull { n -> (now + lap * n / 40).let { t -> plan(mc).shown(t)?.let { t to it } } }
		} ?: error("none of its path's in sight")
		runOnClient { mc -> mc.screen!!.let { it.mouseClicked(at.first, at.second, 0); it.mouseReleased(at.first, at.second, 0) } }
		waitTicks(20)
		val burn = computeOnClient { mc -> plan(mc).path!!.arcs[0] }
		check(burn.end == Trajectory.End.BURN && abs(burn.to - t) < 0.05 * burn.conic.period) { "clicked at $t, the burn's at ${burn.to} (${burn.end})" }
		// (A bit, and enough to get to the Moon's distance.)
		for ((name, part) in listOf("raised" to 0.12, "moon" to 0.405)) {
			runOnClient { mc -> plan(mc).let { p -> p.set(Burn(burn.to, prograde = part * sqrt(burn.body.gm / (burn.body.radius + burn.conic.periapsis) * 2))) } }
			waitTicks(30)
			if (name == "moon") runOnClient { mc -> (mc.screen as MapScreen).system!!.let { it.back(170.0 * it.focus.radius) } }
			waitTicks(40)
			CreateAstronautics.LOGGER.info("Map: columns apart, plan {}: {}", name, computeOnClient { mc -> plan(mc).path!!.arcs.joinToString { "${it.body} ${it.end} ${it.conic.periapsis / it.body.radius} to ${it.conic.apoapsis / it.body.radius}" } })
			takeScreenshot("map_plan_$name")
		}
		// (The server has it, and tells of it.)
		val far = computeOnClient { mc -> plan(mc).path!!.arcs[1].conic.apoapsis / burn.body.radius }
		check(far > 10.0) { "burnt, its orbit's farthest is $far radii" }
		runOnClient { it.setScreen(null) }
		waitTicks(30)
		val (left, marked) = computeOnClient { mc -> FlightComputers.guiding(mc.level!!, FlightClient.helm!!)?.guide?.left to Navball.attitude()!!.marks.toMap()[FlightMark.BURN] }
		CreateAstronautics.LOGGER.info("Map: columns apart, plan told: {} a second left, its mark {}", left, marked)
		check(left != null && left > 10.0 && marked != null) { "the plan made, the ship's told nothing of it: $left, $marked" }
		runOnClient { it.player!!.xRot = 40f; it.player!!.yRot -= 25f }
		waitTicks(10)
		takeScreenshot("map_plan_panel")
		// (A lap on, time enough to turn to it. Time run on to it, from the map; stopped in time to turn to it.)
		runOnClient { it.setScreen(MapScreen(null)) }
		waitTicks(30)
		world.onServer { server ->
			val level = server.playerList.players.first().serverLevel()
			val computer = Flight.loaded(level).firstNotNullOf { level.getBlockEntity(it) as? FlightComputerBlockEntity }
			FlightComputers.edit(level, computer.blockPos, computer.plan.star, listOf(Burn(burn.to + 1.5 * burn.conic.period, prograde = 0.02 * sqrt(burn.body.gm / burn.body.radius))))
		}
		waitTicks(30)
		runOnClient { mc -> WarpBar.shown(6).let { (x, y) -> mc.screen!!.mouseClicked(x, y, 0) } }
		waitTicks(25)
		check(computeOnClient { WarpBar.pace() } > 5.0) { "time warp clicked, the ship's at the game's pace: ${computeOnClient { TimeWarp.told.held }}" }
		takeScreenshot("map_warp")
		runOnClient { it.setScreen(null) }
		waitTicks(5)
		takeScreenshot("map_warp_over")
		for (i in 0 until 200) { if (computeOnClient { TimeWarp.told.asked } <= 1.0) break; waitTicks(5) }
		waitTicks(10)
		val before = computeOnClient { mc -> FlightComputers.guiding(mc.level!!, FlightClient.helm!!)?.guide?.let { it.from - SpaceClock.seconds(mc.level!!) } }
		CreateAstronautics.LOGGER.info("Map: columns apart, time warp stopped for {}, {} s before the burn", computeOnClient { TimeWarp.told.held }, before)
		takeScreenshot("map_warp_burn")
		check(before != null && before in 45.0..61.0) { "time warp stopped $before s before the burn" }
		world.onServer { server ->
			val level = server.playerList.players.first().serverLevel()
			val computer = Flight.loaded(level).first { level.getBlockEntity(it) is FlightComputerBlockEntity }
			FlightComputers.edit(level, computer, 0L, emptyList())
		}
		waitTicks(10)
	}

	/** The Moon picked on the map and gone to: the way there's found and shown, and stopped again. */
	private fun ClientGameTestContext.sentOff(world: TestSingleplayerContext) {
		fun view(mc: Minecraft) = (mc.screen as MapScreen).system!!
		runOnClient { it.setScreen(MapScreen(null)) }
		for (i in 0 until 60) { if (computeOnClient { view(it).plan.here }) break; waitTicks(5) }
		waitTicks(20)
		takeScreenshot("map_go_here")
		runOnClient { mc -> view(mc).let { v -> v.go(v.play.bodies.single { it.name == "Moon" }) } }
		waitTicks(50)
		runOnClient { mc -> view(mc).plan.higher().let { (x, y) -> repeat(2) { mc.screen!!.mouseClicked(x, y, 0); mc.screen!!.mouseReleased(x, y, 0) } } }
		waitTicks(10)
		takeScreenshot("map_go_moon")
		runOnClient { mc -> view(mc).plan.goes().let { (x, y) -> mc.screen!!.mouseClicked(x, y, 0); mc.screen!!.mouseReleased(x, y, 0) } }
		for (i in 0 until 40) { if (computeOnClient { view(it).plan.path?.burnt ?: 0 } > 0) break; waitTicks(5) }
		waitTicks(20)
		val arcs = computeOnClient { mc -> view(mc).plan.path!!.arcs.joinToString { "${it.body} ${it.end} ${it.conic.periapsis / it.body.radius} to ${it.conic.apoapsis / it.body.radius}" } }
		CreateAstronautics.LOGGER.info("Map: columns apart, sent to the Moon: {}", arcs)
		takeScreenshot("map_go_there")
		runOnClient { mc -> view(mc).let { v -> v.look(v.play.bodies.single { it.body?.overworld == true }, 0.9, 1.1, 170.0 * v.play.bodies.single { it.body?.overworld == true }.radius) } }
		waitTicks(40)
		takeScreenshot("map_go_way")
		check("Moon LAP" in arcs) { "sent to the Moon, its way's $arcs" }
		runOnClient { mc -> view(mc).plan.go() }
		waitTicks(20)
		val left = computeOnClient { mc -> FlightComputers.guiding(mc.level!!, FlightClient.helm!!)!!.plan }
		check(left.empty) { "stopped, there's still ${left.goal} and ${left.burns.size} burns" }
		runOnClient { it.setScreen(null) }
		waitTicks(5)
	}

	/** SAS back to its heading, and the ship put askew of its marks. */
	private fun nudge(world: TestSingleplayerContext) = world.onServer { server ->
		val level = server.playerList.players.first().serverLevel()
		val ship = LocalFrames.ships(level).single()
		RigidBodyHandle.of(ship)?.let { h -> h.teleport(Vector3d(ship.logicalPose().position()), Quaterniond(ship.logicalPose().orientation()).rotateYXZ(0.7, 0.5, 0.0)) }
	}

	/** The ship left behind, round Earth, seen on the map from the Moon: its orbit is where it is, and it's to be clicked. */
	private fun ClientGameTestContext.shipOrbits(world: TestSingleplayerContext) {
		world.command("gamemode spectator @a")
		val moon = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.first { it.parent?.body?.overworld == true } }
		world.command("execute as @p at @p run astronautics planet orbit ${moon.path}")
		waitTicks(100)
		runOnClient { it.setScreen(MapScreen(null)) }
		waitTicks(60)
		val focus = computeOnClient { mc -> (mc.screen as MapScreen).system!!.let { view -> val was = view.focus; view.go(view.play.bodies.single { it.body?.overworld == true }, 12.0 * was.parent!!.radius); was.name } }
		check(focus == moon.name) { "opened round ${moon.name}, it's on $focus" }
		waitTicks(60)
		val track = computeOnClient { mc -> (mc.screen as MapScreen).system!!.ships.singleOrNull() } ?: error("the ship left round Earth isn't told of")
		val high = { r: Double -> (r - track.body.radius) * SphereFrames.SYSTEM_GRID }
		val ends = hypot(hypot(track.points.first()[0] - track.points.last()[0], track.points.first()[1] - track.points.last()[1]), track.points.first()[2] - track.points.last()[2])
		CreateAstronautics.LOGGER.info("Map: columns apart, ship round {}: {} to {} up, a lap of {} s, its ends {} radii apart", track.body.name, high(track.state.periapsis), high(track.state.apoapsis), track.state.period, ends / track.body.radius)
		check(track.body.body?.overworld == true && high(track.state.periapsis) > 10_000 && track.state.e < 0.05 && ends < 1e-3 * track.body.radius) { "its orbit isn't the round one it was left on: e ${track.state.e}" }
		takeScreenshot("map_system_ship")
		for (i in 0 until 60) { if (computeOnClient { (it.screen as MapScreen).system!!.shownShip(track.ship.id) != null }) break; waitTicks(20) }
		val at = computeOnClient { (it.screen as MapScreen).system!!.shownShip(track.ship.id) }
		if (at == null) CreateAstronautics.LOGGER.info("Map: columns apart, ship behind Earth all the while")
		else {
			runOnClient { mc -> mc.screen!!.let { it.mouseClicked(at.first, at.second, 0); it.mouseReleased(at.first, at.second, 0) } }
			waitTicks(60)
			check(computeOnClient { (it.screen as MapScreen).system!!.told().string.startsWith("Round ") }) { "the ship clicked, what's told is ${computeOnClient { (it.screen as MapScreen).system!!.told().string }}" }
			takeScreenshot("map_system_ship_picked")
		}
		runOnClient { it.setScreen(null) }
	}

	/** Waits till the close-up's all there: nothing more of it to come, for a while. */
	private fun ClientGameTestContext.drawnUp() {
		var still = 0
		for (i in 0 until 240) {
			waitTicks(5)
			still = if (computeOnClient { VoxelLod.mapProgress(it.level!!).let { (drawn, coming, _) -> drawn > 0 && coming == 0 } }) still + 1 else 0
			if (still > 8) break
		}
	}

	/** The map zoomed right in, open: the ground itself, where the mouse is on it told right, turned and leant; and what it costs. */
	private fun ClientGameTestContext.closeUp(world: TestSingleplayerContext, px: Int, pz: Int, under: String) {
		val config = AstronauticsConfig.Client.Map
		val was = config.closeUp
		val limit = computeOnClient { it.options.framerateLimit().get() }
		try {
			fun look(blocks: Double, turned: Double = 0.0, leant: Double? = null) {
				runOnClient { (it.screen as MapScreen).let { map -> map.look(px + 20.0, pz + 30.0, blocks); map.closeUp!!.set(turned, leant) } }
				drawnUp()
			}
			runOnClient { config.closeUp = true }
			for ((name, blocks) in listOf("fading" to 0.58, "wide" to 0.45, "leaning" to 0.24, "near" to 0.1)) {
				look(blocks)
				takeScreenshot("map_close_$name$under")
			}
			look(0.24, turned = 2.2, leant = 1.0)
			takeScreenshot("map_close_turned$under")
			// (Lit by its star, as the globe is: low in the evening, and by lamps alone at night.)
			for (hour in listOf("11500", "midnight")) {
				world.command("time set $hour")
				waitTicks(20)
				look(0.24)
				takeScreenshot("map_close_at_$hour$under")
			}
			world.command("time set noon")
			waitTicks(20)
			// (What the mouse is on: a block there, its top put back on the screen, is where the mouse is.)
			for (leant in listOf(0.0, 0.8)) {
				look(0.24, leant = leant)
				val (spot, mouse) = computeOnClient { mc -> (mc.screen as MapScreen).closeUp!!.pointed to (mc.mouseHandler.xpos() * mc.window.guiScaledWidth / mc.window.screenWidth to mc.mouseHandler.ypos() * mc.window.guiScaledHeight / mc.window.screenHeight) }
				val (wx, wz) = spot ?: error("the mouse at $mouse isn't on anything, leant $leant")
				val height = at(floor(wx).toInt(), floor(wz).toInt())?.height ?: error("nothing mapped at $wx, $wz")
				val back = computeOnClient { (it.screen as MapScreen).closeUp!!.eye!!.screen(wx, height + 1.0, wz) }!!
				CreateAstronautics.LOGGER.info("Map: columns apart, close up leant {}: the mouse at {} is on {}, {} high, which is at {}", leant, mouse, spot, height, back)
				if (leant == 0.0) check(abs(back.first - mouse.first) < 6 && abs(back.second - mouse.second) < 6) { "the mouse at $mouse is said to be on what's at $back" }
			}
			runOnClient { it.options.framerateLimit().set(260) }
			// (What it costs: painted, and close up.)
			val rates = listOf(1.0, 0.45, 0.24, 1.0, 0.45, 0.24).map { blocks ->
				runOnClient { (it.screen as MapScreen).look(px + 20.0, pz + 30.0, blocks) }
				waitTicks(60)
				blocks to (0 until 4).map { waitTicks(20); computeOnClient { mc -> mc.fps } }.average()
			}
			CreateAstronautics.LOGGER.info("Map: columns apart, frames a second by blocks a pixel: {}; {} close up", rates, computeOnClient { VoxelLod.mapProgress(it.level!!) })
		} finally { runOnClient { config.closeUp = was; it.options.framerateLimit().set(limit) } }
	}

	/** Which view the map's on. */
	private fun ClientGameTestContext.shown(): String = computeOnClient { shown(it.screen as MapScreen) }
	private fun shown(map: MapScreen): String = if (map.galaxy != null) "galaxy" else if (map.system != null) "system" else "ground"

	/** Scrolled [by] at a time from view [from] till it's another, which has to be [to]. */
	private fun ClientGameTestContext.scrolled(by: Double, from: String, to: String) {
		check(shown() == from) { "it's the ${shown()}, not the $from" }
		var times = 0
		while (shown() == from && times < 200) { runOnClient { mc -> mc.screen!!.let { if (shown(it as MapScreen) == from) it.mouseScrolled(100.0, 100.0, 0.0, by) } }; times++; waitTicks(2) }
		check(shown() == to) { "scrolled $times times by $by from the $from, it's the ${shown()}" }
		CreateAstronautics.LOGGER.info("Map: columns apart, scrolled {} times from the {} to the {}", times, from, to)
	}

	/** The map of the star's system: from the ground out to the globe over the same place, its bodies and orbits, each to be clicked, and back down to it. */
	@ClientGameTest
	fun ClientGameTestContext.systemView() {
		if (!ClientTestInput.selected("systemView")) return
		val pack = ModList.get().isLoaded("iris")
		val under = if (pack) "_pack" else ""
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			val limit = computeOnClient { it.options.framerateLimit().get() }
			try {
				command("gamemode spectator @a")
				command("time set noon")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); Minimap.hidden = true }
				var from = 0 to 0
				onServer { from = start(it) }
				command("tp @a ${from.first} 200 ${from.second} 30 35")
				waitTicks(100)
				if (pack) { PackSeen.reload(); waitTicks(60); check(computeOnClient { PackSeen.inUse() }) { "no shader pack in use" } }
				mapped()
				runOnClient { it.options.framerateLimit().set(260); it.setScreen(MapScreen(MapClient.here!!)) }
				fun <T> view(get: (SystemView) -> T): T = computeOnClient { get((it.screen as MapScreen).system!!) }
				/** The globe looked at made as fine as it's to be. */
				fun settled() {
					val name = computeOnClient { it.level!!.dimension().location().toString() + VoxelLod.GLOBE }
					var still = 0
					for (i in 0 until 90) { waitTicks(20); still = if (computeOnClient { VoxelLod.progress(name).let { (drawn, coming, _) -> drawn > 0 && coming == 0 } }) still + 1 else 0; if (still > 2) break }
					CreateAstronautics.LOGGER.info("Map: columns apart, system: the globe {}; {}; last {}", computeOnClient { VoxelLod.progress(name) }, computeOnClient { VoxelLod.treeStats(name) }, computeOnClient { VoxelLod.lastView?.first })
				}
				fun picture(name: String) {
					waitTicks(40)
					val fps = (0 until 3).map { waitTicks(20); computeOnClient { mc -> mc.fps } }.average()
					CreateAstronautics.LOGGER.info("Map: columns apart, system {}: {} frames a second, {} radii off {}", name, fps, view { it.distance / it.focus.radius }, view { it.focus.name })
					takeScreenshot("map_system_$name$under")
				}
				// (Over the same place either side of the change.)
				runOnClient { (it.screen as MapScreen).look(from.first.toDouble(), from.second.toDouble(), 300.0) }
				for (i in 0 until 60) { if (computeOnClient { mc -> PlanetGravity.of(mc.level!!)!!.let { Profile.of(Satellites.Planet(it.star, it.body.path), it.shape, true) } != null }) break; waitTicks(20) }
				waitTicks(40)
				takeScreenshot("map_system_ground$under")
				scrolled(-1.0, "ground", "system")
				waitTicks(3)
				takeScreenshot("map_system_crossing$under")
				// (Scrolled about the mouse, it isn't where it was opened.)
				val left = computeOnClient { (it.screen as MapScreen).middle }
				val (off, high) = computeOnClient { mc ->
					val planet = PlanetGravity.of(mc.level!!)!!
					val (x, z) = (mc.screen as MapScreen).system!!.under(planet)
					hypot(x - left.first, z - left.second) / planet.radius to (mc.screen as MapScreen).system!!.high
				}
				CreateAstronautics.LOGGER.info("Map: columns apart, system: {} radii from over where the ground's map was, {} up", off, high)
				check(off < 0.01) { "the globe's over $off radii from where the ground's map was" }
				picture("globe")
				val earth = view { it.focus }
				val radii = { n: Double -> view { it.back(n * it.focus.radius) } }
				radii(3.0); settled(); picture("greying")
				radii(5.0); settled(); picture("earth")
				radii(110.0); picture("moon")
				view { v -> v.raised = 0.72 }; picture("inner")
				view { v -> v.raised = 1.0 }; picture("whole")
				// (Another clicked: that's looked at.)
				val giant = view { v -> v.play.bodies.filter { it.body?.build?.giant == true && it.parent!!.star >= 0 }.maxBy { it.radius } }
				val at = view { it.shown(giant) } ?: error("${giant.name} isn't on the map of the whole system")
				runOnClient { mc -> mc.screen!!.let { it.mouseClicked(at.first, at.second, 0); it.mouseReleased(at.first, at.second, 0) } }
				check(view { it.focus } === giant) { "${giant.name} clicked, ${view { it.focus.name }} is looked at" }
				picture("giant")
				radii(60.0); picture("giant_moons")
				view { v -> v.go(v.play.bodies[0]) }; picture("star")
				view { v -> v.go(earth) }
				waitTicks(60)
				// (All the way in, it's the ground where it was left; out to the galaxy and back, the same.)
				scrolled(1.0, "system", "ground")
				val back = computeOnClient { mc -> (mc.screen as MapScreen).middle.let { (x, z) -> hypot(x - left.first, z - left.second) / PlanetGravity.of(mc.level!!)!!.radius } }
				CreateAstronautics.LOGGER.info("Map: columns apart, system: back on the ground {} radii from where it was left", back)
				check(back < 0.01) { "come back down $back radii from where it was left" }
				// (Another star's.)
				runOnClient { mc -> val galaxy = GalaxyWorld.client!!; val home = galaxy.position(galaxy.home, 0.0)
					(mc.screen as MapScreen).toSystem(galaxy.near(home[0], home[1], home[2], 15.0, 0.0).filter { it.id != galaxy.home.id }.maxBy { galaxy.system(it).planets.size }, far = true) }
				picture("other")
			} finally { runOnClient { it.setScreen(null); it.options.framerateLimit().set(limit) } }
		}
	}

	/**
	 * A satellite: a ship with a survey scanner on it left round Earth over its poles goes on mapping with nobody near; the ground it's passed over is in
	 * its colours on the map and the globe, and nowhere else; what those who share it have seen is in each one's map; and left out, they keep it.
	 */
	@ClientGameTest
	fun ClientGameTestContext.satellite() {
		if (!ClientTestInput.selected("satellite")) return
		val under = if (ModList.get().isLoaded("iris")) "_pack" else ""
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			val limit = computeOnClient { it.options.framerateLimit().get() }
			try {
				command("gamemode creative @a")
				command("time set noon")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); Minimap.hidden = true }
				var from = 0 to 0
				onServer { from = start(it) }
				val earth = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true } }
				command("execute as @p at @p run astronautics planet orbit ${earth.path}")
				for (i in 0 until 40) { if (computeOnClient { it.level?.dimension()?.let(LocalFrames::clientFrame) != null }) break; waitTicks(5) }
				waitTicks(40)
				var satellite: UUID? = null
				onServer { server ->
					val player = server.playerList.players.first()
					val level = player.serverLevel()
					// (Its orbit turned to go over the poles, and over where the map's looked at half a lap ago.)
					val frame = LocalFrames.frame(server, level.dimension())!!
					val t = LocalFrames.now(server)
					val r = DoubleArray(3); val v = DoubleArray(3)
					frame.at(t, r, v)
					val far = sqrt(r.sumOf { it * it }); val fast = sqrt(v.sumOf { it * it })
					val gm = frame.fall.gm
					val shape = GlobeMaps.shapeOf(earth)
					val chart = GlobeChart(shape.globe).also { it.startAt((from.first + shape.half) / shape.side.toDouble(), (from.second + shape.halfZ) / shape.sideZ.toDouble()) }
					val play = SystemDimensions.play(GalaxyWorld.of(server).system(GalaxyWorld.of(server).home))
					val lap = Conic(r, v, gm, t).period
					val out = DoubleArray(9).also { chart.frame(SphereFrames.spin(play, earth, t - lap / 2), it) }
					val then = Conic(DoubleArray(3) { out[it] * far }, DoubleArray(3) { out[6 + it] * fast }, gm, t - lap / 2)
					frame.fall = then.rebased(t)
					// (How long one takes to see it all, by how high it is.)
					if (under.isEmpty()) for (high in listOf(52_000.0, 200_000.0, 500_000.0)) {
						val off = earth.radius + high / SphereFrames.SYSTEM_GRID
						val round = Conic(DoubleArray(3) { out[it] * off }, DoubleArray(3) { out[6 + it] * sqrt(earth.gm / off) }, earth.gm, 0.0)
						val seen = Survey()
						var hours = 0; var most = 0
						while (hours < 200 && seen.share() < 0.995) { seen.sweep(round, earth.radius, SphereFrames.SYSTEM_GRID, hours * 3600.0, (hours + 1) * 3600.0) { SphereFrames.spin(play, earth, it) }; hours++; if (seen.share() < 0.9) most = hours }
						CreateAstronautics.LOGGER.info("Map: columns apart, a satellite over the poles {} up goes round in {} h, has seen 90% in {} h and {} in {} h", high, round.period / 3600, most + 1, seen.share(), hours)
					}
					val at = player.blockPosition().offset(6, 0, 0)
					val all = ArrayList<BlockPos>()
					for (dx in -1..1) for (dz in -1..1) at.offset(dx, 0, dz).also { level.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_ALL); all += it }
					at.above().also { level.setBlock(it, AstronauticsBlocks.SURVEY_SCANNER.get().defaultBlockState(), Block.UPDATE_ALL); all += it }
					(level.getBlockEntity(at.above()) as SatelliteBlockEntity).own(player)
					SubLevelAssemblyHelper.assembleBlocks(level, at, all, BoundingBox3i(BlockPos(at.x - 1, at.y, at.z - 1), BlockPos(at.x + 1, at.y + 1, at.z + 1)))
				}
				waitTicks(20)
				runOnClient { mc -> mc.player!!.yRot = -90f; mc.player!!.xRot = 0f }
				waitTicks(100)
				takeScreenshot("map_satellite_ship$under")
				onServer { server ->
					val player = server.playerList.players.first()
					val level = player.serverLevel()
					val box = LocalFrames.ships(level).single().plot.boundingBox
					val scanner = BlockPos.betweenClosed(BlockPos(box.minX(), box.minY(), box.minZ()), BlockPos(box.maxX(), box.maxY(), box.maxZ())).first { level.getBlockState(it).`is`(AstronauticsBlocks.SURVEY_SCANNER.get()) }.immutable()
					val each = Satellites.data(server).satellites.values.singleOrNull() ?: error("no satellite of a ship with a scanner on it in orbit")
					satellite = each.id
					val ores = Satellites.ores(server, each.over!!)
					CreateAstronautics.LOGGER.info("Map: columns apart, Earth's ores, blocks a chunk: {}", ores.joinToString { "${it.id} ${"%.1f".format(it.blocks)} at ${it.best}" })
					val galaxy = GalaxyWorld.of(server)
					CreateAstronautics.LOGGER.info("Map: columns apart, Mars's ores, blocks a chunk: {}", galaxy.system(galaxy.home).bodies.first { it.name == "Mars" }.let { Satellites.ores(server, Satellites.Planet(galaxy.home.id, it.path)) }.joinToString { "${it.id} ${"%.1f".format(it.blocks)} at ${it.best}" })
					fun much(ore: String) = ores.firstOrNull { it.id == "c:ores/$ore" }?.blocks ?: 0.0
					check(much("coal") > much("gold") && much("iron") > much("diamond") && much("diamond") > 0.5) { "Earth's ores aren't as the game's: $ores" }
					check(each.over?.path == earth.path && each.owner == player.uuid) { "it's over ${each.over}, ${each.ownerName}'s" }
					// (As if it had been there an hour and a half.)
					each.until -= 5400.0
					SatelliteBlocks.show(player, scanner)
				}
				waitTicks(60)
				onServer { server -> server.playerList.players.first().let { p -> LocalFrames.ships(p.serverLevel()).single().plot.boundingBox.let { box ->
					SatelliteBlocks.show(p, BlockPos.betweenClosed(BlockPos(box.minX(), box.minY(), box.minZ()), BlockPos(box.maxX(), box.maxY(), box.maxZ())).first { p.serverLevel().getBlockState(it).`is`(AstronauticsBlocks.SURVEY_SCANNER.get()) }.immutable()) } } }
				waitTicks(20)
				check(computeOnClient { it.screen is SatelliteScreen }) { "the scanner's screen didn't open" }
				takeScreenshot("map_satellite_screen$under")
				runOnClient { (it.screen as SatelliteScreen).list.picked = "c:ores/copper" }
				waitTicks(5)
				takeScreenshot("map_satellite_screen_ore$under")
				runOnClient { it.setScreen(null) }

				// (Left there: gone down to the ground it's passed over, and further on in time, nobody near it.)
				command("gamemode spectator @a")
				command("execute in minecraft:overworld run tp @a ${from.first + 60_000} 200 ${from.second} 30 35")
				waitTicks(100)
				if (under.isNotEmpty()) { PackSeen.reload(); waitTicks(60); check(computeOnClient { PackSeen.inUse() }) { "no shader pack in use" } }
				val planet = Satellites.Planet(computeOnClient { GalaxyWorld.client!!.home.id }, earth.path)
				fun share(): Double { var share = 0.0; onServer { share = Satellites.data(it).satellites[satellite]!!.seen[planet]!!.survey.share() }; return share }
				val before = share()
				waitTicks(400)
				val alone = share()
				onServer { Satellites.data(it).satellites[satellite]!!.until -= 7200.0 }
				waitTicks(60)
				var high = 0.0; var loaded = true
				onServer { server -> Satellites.data(server).satellites[satellite]!!.let { each -> high = each.high; loaded = FarShips.data(server).known.values.firstNotNullOf { it.by[each.ship] }.let { ship -> server.tickCount - ship.loaded < 10 } } }
				CreateAstronautics.LOGGER.info("Map: columns apart, satellite {} up, {}: {} of Earth, {} twenty seconds on alone, {} after two hours more", high, if (loaded) "still loaded" else "not loaded", before, alone, share())
				check(!loaded) { "the satellite's still loaded: it's no test of one with nobody near" }
				check(before > 0.0 && alone > before) { "left alone it saw nothing: $before, then $alone" }
				mapped()

				/** Looked at [blocks] a pixel round where it's passed over, all of what's seen come. */
				fun look(name: String, blocks: Double, x: Double = from.first.toDouble(), z: Double = from.second.toDouble()) {
					runOnClient { (it.screen as MapScreen).look(x, z, blocks) }
					val start = System.nanoTime()
					waitTicks(10)
					takeScreenshot("map_satellite_${name}_first$under")
					var still = 0
					for (i in 0 until 600) { waitTicks(4); still = if (computeOnClient { Surveyed.coming } == 0) still + 1 else 0; if (still > 4) break }
					CreateAstronautics.LOGGER.info("Map: columns apart, satellite {}: all there after {} s", name, (System.nanoTime() - start) / 1e9)
					waitTicks(20)
					takeScreenshot("map_satellite_$name$under")
				}
				runOnClient { it.options.framerateLimit().set(260); it.setScreen(MapScreen(MapClient.here!!)) }
				for (i in 0 until 60) { if (computeOnClient { mc -> PlanetGravity.of(mc.level!!)!!.let { p -> Profile.of(planet, p.shape, true) != null && Satellites.client(planet)?.let { s -> Profile.land(planet, p.shape, s) } != null } }) break; waitTicks(20) }
				look("wide", 260.0)
				look("near", 64.0)
				look("close", 20.0)
				check(computeOnClient { Surveyed.spot(planet, from.first, from.second) } != null) { "the ground it's passed over isn't told of" }
				structures(this, planet, from, satellite!!, under)
				look("lean", 0.24)
				for (i in 0 until 100) { if (computeOnClient { mc -> VoxelLod.mapProgress(mc.level!!).let { it.first > 0 && it.second == 0 } }) break; waitTicks(5) }
				waitTicks(20)
				takeScreenshot("map_satellite_lean$under")
				CreateAstronautics.LOGGER.info("Map: columns apart, satellite's ground close up: {} (drawn, to come, quads)", computeOnClient { mc -> VoxelLod.mapProgress(mc.level!!) })
				check(computeOnClient { mc -> VoxelLod.mapProgress(mc.level!!).first } > 0) { "none of the ground it's passed over is there close up" }
				val leant = (0 until 3).map { waitTicks(20); computeOnClient { mc -> mc.fps } }.average()
				look("half", 0.55)
				val rates = (0 until 3).map { waitTicks(20); computeOnClient { mc -> mc.fps } }.average()
				look("wide", 260.0)
				scrolled(-1.0, "ground", "system")
				fun all() { var still = 0; var n = 0; while (n++ < 300) { waitTicks(4); still = if (computeOnClient { Surveyed.coming } == 0) still + 1 else 0; if (still > 9) break }; CreateAstronautics.LOGGER.info("Map: columns apart, satellite's globe: {} to come after {} ticks", computeOnClient { Surveyed.coming }, 100 + 4 * n) }
				waitTicks(100); all()
				takeScreenshot("map_satellite_globe$under")
				check(computeOnClient { Satellites.clientOres(planet) }.any { it.id == "c:ores/iron" }) { "none of Earth's ores on the map" }
				runOnClient { (it.screen as MapScreen).list.picked = "c:ores/iron" }
				waitTicks(5)
				takeScreenshot("map_satellite_globe_ore$under")
				runOnClient { (it.screen as MapScreen).list.picked = null }
				runOnClient { (it.screen as MapScreen).system!!.back(1.9 * earth.radius) }
				waitTicks(100); all()
				takeScreenshot("map_satellite_globe_far$under")
				CreateAstronautics.LOGGER.info("Map: columns apart, satellite: {} frames a second on the ground, {} close up, {} by the globe", rates, leant, computeOnClient { it.fps })
				runOnClient { it.setScreen(null) }
				if (under.isEmpty()) shared(this, satellite!!, planet, from)
			} finally { runOnClient { it.setScreen(null); it.options.framerateLimit().set(limit) } }
		}
	}

	/** The structures under where it's passed over: those marked on the map are where the generator puts them, and no others are there; from high up, only that there's something. */
	private fun ClientGameTestContext.structures(world: TestSingleplayerContext, planet: Satellites.Planet, from: Pair<Int, Int>, satellite: UUID, under: String) {
		fun look(name: String) {
			runOnClient { (it.screen as MapScreen).look(from.first.toDouble(), from.second.toDouble(), 6.0) }
			val start = System.nanoTime()
			waitTicks(20)
			for (i in 0 until 400) { if (computeOnClient { Structures.coming } == 0) break; waitTicks(5) }
			CreateAstronautics.LOGGER.info("Map: columns apart, structures from orbit{}: {} regions still to come after {} s", name, computeOnClient { Structures.coming }, (System.nanoTime() - start) / 1e9)
			waitTicks(20)
			takeScreenshot("map_satellite_structures$name$under")
		}
		look("")
		val drawn = computeOnClient { StructureMarks.drawn }
		CreateAstronautics.LOGGER.info("Map: columns apart, structures from orbit: {} in sight, {}", drawn.size, drawn.groupingBy { it.name }.eachCount())
		check(drawn.isNotEmpty() && drawn.none { it.name.isEmpty() }) { "no structures seen, or not what they are: ${drawn.size}" }
		world.onServer { server ->
			val level = server.overworld()
			val registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE)
			val rx = from.first.floorDiv(Structures.REGION); val rz = from.second.floorDiv(Structures.REGION)
			val start = System.nanoTime()
			val told = Structures.region(level, rx, rz).join()
			// (Each one's chunk begun as the world's is, or one beside it, a village's middle being off its first piece's corner: the same there; and of those with none told of, some: none there.)
			fun there(cx: Int, cz: Int) = level.getChunk(cx, cz, ChunkStatus.STRUCTURE_STARTS).allStarts.filter { (structure, begun) -> begun.isValid && structure.step() == GenerationStep.Decoration.SURFACE_STRUCTURES }.keys.map { registry.getKey(it).toString() }
			val some = told.take(40)
			val wrong = some.filter { (-1..1).none { dx -> (-1..1).any { dz -> it.name in there((it.x shr 4) + dx, (it.z shr 4) + dz) } } }
			val chunks = told.map { (it.x shr 4) to (it.z shr 4) }.toHashSet()
			var missed = 0; var looked = 0
			for (k in 0 until 900) {
				val cx = rx * Structures.CHUNKS + (k * 37) % Structures.CHUNKS; val cz = rz * Structures.CHUNKS + (k * 101 + k / 128) % Structures.CHUNKS
				if ((-1..1).any { dx -> (-1..1).any { dz -> (cx + dx) to (cz + dz) in chunks } }) continue
				looked++
				missed += there(cx, cz).size
			}
			CreateAstronautics.LOGGER.info("Map: columns apart, structures from orbit: {} in a region, {} of {} not there: {}; {} missed in {} other chunks; {} s", told.size, wrong.size, some.size, wrong.map { it.name }, missed, looked, (System.nanoTime() - start) / 1e9)
			check(wrong.size <= some.size / 20) { "${wrong.size} of ${some.size} structures seen from orbit aren't there" }
		}
		// (Seen from higher: something's there, not what.)
		var was = ByteArray(0)
		world.onServer { Satellites.data(it).satellites[satellite]!!.seen[planet]!!.let { seen -> was = seen.survey.cells.copyOf(); for (i in was.indices) if (was[i].toInt() != 0) seen.survey.cells[i] = 9; seen.revision++ } }
		waitTicks(100)
		look("_far")
		check(computeOnClient { StructureMarks.drawn }.let { all -> all.isNotEmpty() && all.all { it.name.isEmpty() } }) { "from high up it's told what they are, or they aren't seen" }
		world.onServer { Satellites.data(it).satellites[satellite]!!.seen[planet]!!.let { seen -> for (i in was.indices) if (was[i].toInt() != 0) seen.survey.cells[i] = was[i]; seen.revision++ } }
		waitTicks(100)
	}

	/** [satellite] shared with someone who isn't here: this player's map is the server's too, and what that one's seen comes to it; then not shared, what it saw is kept. */
	private fun ClientGameTestContext.shared(world: TestSingleplayerContext, satellite: UUID, planet: Satellites.Planet, from: Pair<Int, Int>) {
		val other = UUID(1, 2)
		var level = ""
		world.onServer { server ->
			level = server.overworld().dimension().location().toString()
			Satellites.data(server).satellites[satellite]!!.chosen = mapOf(other to "Someone")
		}
		val (px, pz) = computeOnClient { it.player!!.blockX to it.player!!.blockZ }
		val mine = MapKey(0, px shr 8, pz shr 8)
		var kept: MapTile? = null
		for (i in 0 until 60) { waitTicks(20); world.onServer { kept = SharedMaps.kept(it, satellite, level, mine) }; if (kept != null) break }
		val here = kept ?: error("the player's own map never came to the server")
		val i = (pz and 255) * MapTile.SIZE + (px and 255)
		check(here.seen(i) && here.height(i).toInt() == at(px, pz)!!.height) { "the server's map isn't the player's" }
		// (Someone's been where this player hasn't.)
		val away = MapKey(0, mine.x + 5, mine.z + 3)
		val theirs = MapTile()
		for (n in 0 until 16) for (m in 0 until 16) theirs.set((32 + n) * MapTile.SIZE + 48 + m, Blocks.GOLD_BLOCK.defaultBlockState(), Blocks.AIR.defaultBlockState(), 0, 77, "minecraft:plains")
		theirs.seen(3, 2, 5)
		check(at(away.blockX.toInt() + 50, away.blockZ.toInt() + 35) == null) { "that's been seen already" }
		world.onServer { SharedMaps.give(it, satellite, level, away, theirs) }
		var spot: MapSpot? = null
		for (n in 0 until 30) { waitTicks(10); spot = at(away.blockX.toInt() + 50, away.blockZ.toInt() + 35); if (spot != null) break }
		check(spot?.block?.`is`(Blocks.GOLD_BLOCK) == true && spot!!.height == 77) { "what someone else saw isn't in the player's map: ${spot?.block}" }
		// (Taken by another who shares it with nobody: the ground it saw till then is still this player's.)
		world.onServer { server -> Satellites.data(server).satellites[satellite]!!.let { it.owner = other; it.chosen = emptyMap() } }
		waitTicks(120)
		val left = computeOnClient { Satellites.client(planet)?.share() }
		CreateAstronautics.LOGGER.info("Map: columns apart, satellite shared: {} of Earth kept once left out", left)
		check((left ?: 0.0) > 0.0) { "left out, nothing it saw is left" }
		world.onServer { server -> check(Satellites.data(server).kept.isNotEmpty()) { "nothing kept" } }
	}

	/**
	 * GPS: a ship of the player's far off, someone else ([mock]) farther, and one, two and three transmitters high over them: by one and two each is in a circle that
	 * it's really in, by three just where it is, and there's a way there; and a stranger's ship isn't on the system's map.
	 */
	@ClientGameTest
	fun ClientGameTestContext.gps() {
		if (!ClientTestInput.selected("gps")) return
		val under = if (ModList.get().isLoaded("iris")) "_complementary" else ""
		val corner = AstronauticsConfig.Client.Map.minimapCorner
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			try {
				command("gamemode creative @a")
				command("time set noon")
				command("gamerule doMobSpawning false")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); Minimap.hidden = true }
				var from = 0 to 0
				onServer { from = start(it) }
				val earth = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true } }
				fun ground(server: MinecraftServer, x: Int, z: Int) = server.overworld().let { it.getChunk(x shr 4, z shr 4); it.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) }
				fun goTo(x: Int, z: Int) {
					onServer { server -> server.playerList.players.first().let { it.teleportTo(server.overworld(), x + 0.5, ground(server, x, z) + 1.0, z + 0.5, 0f, 10f); it.abilities.flying = true; it.onUpdateAbilities() } }
					waitTicks(60)
				}
				// (What makes a satellite, the two of them.)
				goTo(from.first, from.second)
				onServer { server -> server.playerList.players.first().let { p -> for ((dx, block) in listOf(-1 to AstronauticsBlocks.SURVEY_SCANNER.get(), 1 to AstronauticsBlocks.GPS_TRANSMITTER.get())) p.serverLevel().setBlock(p.blockPosition().offset(dx, 1, 3), block.defaultBlockState(), Block.UPDATE_ALL) } }
				runOnClient { it.options.hideGui = true }
				waitTicks(20)
				takeScreenshot("map_gps_blocks$under")
				runOnClient { it.options.hideGui = false }
				goTo(from.first - 300, from.second - 200)
				var parked: UUID? = null
				onServer { server -> parked = raft(server.playerList.players.first(), null).uniqueId }
				waitTicks(40)
				var other: ServerPlayer? = null
				onServer { server -> other = mock(server, from.first + 700.5, ground(server, from.first + 700, from.second + 250) + 1.0, from.second + 250.5) }
				val id = other!!.uuid
				val places = HashMap<UUID, Vector3d>()
				fun told(id: UUID) = computeOnClient { mc -> Guide.shown(mc.player!!.x, mc.player!!.z, true).firstOrNull { it.id == id } }

				goTo(from.first, from.second)
				check(computeOnClient { Guide.sight } == 0 && told(id) == null && told(parked!!) == null) { "there are places told with no satellite" }
				for (n in 1..3) {
					command("execute as @a[name=!Someone] at @s run astronautics planet orbit ${earth.path}")
					for (i in 0 until 40) { if (computeOnClient { it.level?.dimension()?.let(LocalFrames::clientFrame) != null }) break; waitTicks(5) }
					waitTicks(20)
					onServer { server ->
						val player = server.playerList.players.first { it.uuid != id }
						val level = player.serverLevel()
						val frame = LocalFrames.frame(server, level.dimension()) ?: error("in no frame, in ${level.dimension().location()}")
						val t = LocalFrames.now(server)
						val shape = GlobeMaps.shapeOf(earth)
						val out = DoubleArray(9)
						// (High over the ground some way to either side.)
						GlobeChart(shape.globe).also { it.startAt((from.first + (n - 2) * 400_000 + shape.half) / shape.side.toDouble(), (from.second + shape.halfZ) / shape.sideZ.toDouble()) }.frame(SphereFrames.spin(SystemDimensions.play(GalaxyWorld.of(server).system(GalaxyWorld.of(server).home)), earth, t), out)
						val far = earth.radius + 6_176_000.0 / SphereFrames.SYSTEM_GRID
						put(frame, earth, Conic(DoubleArray(3) { out[it] * far }, DoubleArray(3) { out[3 + it] * sqrt(earth.gm / far) }, earth.gm, t))
						raft(player, AstronauticsBlocks.GPS_TRANSMITTER.get(), mapOf(id to "Someone"))
					}
					waitTicks(60)
					if (n == 1) { runOnClient { mc -> mc.player!!.yRot = -90f; mc.player!!.xRot = 0f }; waitTicks(20); takeScreenshot("map_gps_ship$under") }
					if (n == 3) {
						onServer { server -> server.playerList.players.first { it.uuid != id }.let { p ->
							val box = LocalFrames.ships(p.serverLevel()).single().plot.boundingBox
							SatelliteBlocks.show(p, BlockPos.betweenClosed(BlockPos(box.minX(), box.minY(), box.minZ()), BlockPos(box.maxX(), box.maxY(), box.maxZ())).first { p.serverLevel().getBlockState(it).`is`(AstronauticsBlocks.GPS_TRANSMITTER.get()) }.immutable())
						} }
						waitTicks(20)
						check(computeOnClient { it.screen is SatelliteScreen }) { "the transmitter's screen didn't open" }
						takeScreenshot("map_gps_screen$under")
						runOnClient { it.setScreen(null) }
					}
					goTo(from.first, from.second)
					waitTicks(60)
					onServer { server ->
						places[id] = other!!.let { Vector3d(it.x, it.y, it.z) }
						places[parked!!] = FarShips.data(server).known.getValue(server.overworld().dimension()).by.getValue(parked!!).let { Vector3d(it.at) }
					}
					check(computeOnClient { Guide.sight } == n) { "$n satellites up, ${computeOnClient { Guide.sight }} in view" }
					for (which in listOf(id, parked!!)) {
						val it = told(which) ?: error("$which isn't told of by $n satellites")
						val at = places.getValue(which)
						val off = hypot(it.at.x - at.x, it.at.z - at.z)
						CreateAstronautics.LOGGER.info("Map: columns apart, GPS by {}: {} is told of {} off, within {}", n, it.name.string, off, it.rough)
						check(if (n < 3) it.rough > 100.0 && off <= it.rough && off > 1.0 else it.rough == 0.0 && off < 0.5) { "by $n satellites it's $off off, within ${it.rough}" }
					}
					runOnClient { it.setScreen(MapScreen(MapClient.here!!).also { map -> map.init(it, it.window.guiScaledWidth, it.window.guiScaledHeight); map.look(from.first.toDouble(), from.second.toDouble(), if (n == 1) 16.0 else 4.0) }) }
					waitTicks(80)
					takeScreenshot("map_gps_$n$under")
					runOnClient { it.setScreen(null) }
				}

				// (The way there: clicked on the map, flown a little.)
				fun picked(at: Vector3d) = runOnClient { mc -> (mc.screen as MapScreen).let { map -> val (px, py) = map.on(at.x, at.y + 1.0, at.z)!!; map.mouseClicked(px, py, 0); map.mouseReleased(px, py, 0) } }
				runOnClient { it.setScreen(MapScreen(MapClient.here!!).also { map -> map.init(it, it.window.guiScaledWidth, it.window.guiScaledHeight); map.look(from.first + 200.0, from.second.toDouble(), 3.0) }) }
				waitTicks(40)
				picked(places.getValue(id))
				check(computeOnClient { Guide.isTo(id) }) { "clicked on, there's no way to them" }
				waitTicks(10)
				takeScreenshot("map_gps_way$under")
				runOnClient { it.setScreen(null); Minimap.hidden = false; it.player!!.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3(from.first + 700.5, it.player!!.eyeY, from.second + 250.5)) }
				onServer { it.playerList.players.first { p -> p.uuid != id }.let { p -> p.teleportTo(p.x, p.y + 40.0, p.z) } }
				waitTicks(20)
				runOnClient { it.options.keyUp.isDown = true }
				waitTicks(60)
				val words = computeOnClient { Guide.told()!!.string }
				takeScreenshot("map_gps_guided$under")
				runOnClient { it.options.keyUp.isDown = false }
				CreateAstronautics.LOGGER.info("Map: columns apart, GPS on the way: {}", words)
				check(words.startsWith("To Someone: ") && words.count { it == ',' } == 1) { "on the way, it's told: $words" }
				// (Come nearly there: the ground close up.)
				runOnClient { Minimap.hidden = true; it.setScreen(MapScreen(MapClient.here!!).also { map -> map.init(it, it.window.guiScaledWidth, it.window.guiScaledHeight); map.look(it.player!!.x, it.player!!.z, 0.4) }) }
				waitTicks(100)
				takeScreenshot("map_gps_close$under")
				runOnClient { it.setScreen(null); Guide.stop() }
				walk(this@withTestWorld, from, id, Satellites.Planet(computeOnClient { GalaxyWorld.client!!.home.id }, earth.path), under)

				// (For just anyone, they tell the player where they are, and nobody where another is; the player's own ship still is.)
				fun access(to: Satellites.Access) { onServer { server -> for (it in Satellites.data(server).satellites.values) it.access = to }; waitTicks(40) }
				access(Satellites.Access.EVERYONE)
				check(computeOnClient { Guide.sight } == 3 && told(id) == null && told(parked!!)?.rough == 0.0) { "public, ${computeOnClient { Guide.sight }} are in view, and Someone's ${told(id)?.name?.string}" }
				access(Satellites.Access.CHOSEN)
				check(told(id) != null) { "chosen again, they're not told of" }

				// (The satellites left on the system's map; one made a stranger's, not.)
				fun seen(): Int { var n = 0; onServer { server -> val p = server.playerList.players.first { it.uuid != id }; n = FarShips.data(server).known.values.sumOf { all -> all.by.keys.count { ShipOwners.shows(p, it) } } }; return n }
				val before = seen()
				onServer { server ->
					val stranger = UUID(3, 4)
					Satellites.data(server).satellites.values.first().let { it.owner = stranger; it.ownerName = "Stranger"; it.chosen = emptyMap(); ShipOwners.give(server, it.ship!!, stranger, "Stranger") }
				}
				waitTicks(40)
				check(before == 4 && seen() == 3) { "of the player's 4 ships $before may be seen, and with one a stranger's ${seen()}" }
				check(computeOnClient { Guide.sight } == 2) { "a stranger's satellite is still counted" }
			} finally { runOnClient { it.setScreen(null); it.options.keyUp.isDown = false; Minimap.hidden = false; Guide.stop(); AstronauticsConfig.Client.Map.minimapCorner = corner } }
		}
	}

	/** On foot: the way to Someone ([id]) along the land; then to a waypoint some 6 km off, over ground nobody's seen, and once it's been seen from orbit. */
	private fun ClientGameTestContext.walk(world: TestSingleplayerContext, from: Pair<Int, Int>, id: UUID, planet: Satellites.Planet, under: String) {
		fun land() {
			world.onServer { server -> server.playerList.players.first { it.uuid != id }.let { it.abilities.flying = false; it.onUpdateAbilities(); it.teleportTo(server.overworld(), from.first + 0.5, server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, from.first, from.second) + 0.5, from.second + 0.5, 0f, 10f) } }
			waitTicks(40)
		}
		/** The way found, once [ok]. */
		fun found(what: String, ok: (Routes.Route) -> Boolean): Routes.Route {
			val start = System.nanoTime()
			for (n in 0 until 200) { waitTicks(5); computeOnClient { Routes.route }?.takeIf(ok)?.let { route ->
				val w = route.way
				CreateAstronautics.LOGGER.info("Map: columns apart, way {}: {} blocks, {} s on foot, {} straight; {} places, {} finely, {} unseen, {} in water, after {} s: {}", what, w.length[0], w.seconds[0], hypot(w.x.last() - w.x[0], w.z.last() - w.z[0]), w.size, route.fine,
					w.kinds.count { it == Walk.UNSEEN }, w.kinds.count { it == Walk.WATER }, (System.nanoTime() - start) / 1e9, computeOnClient { Guide.told()!!.string })
				return route
			} }
			error("no way found, $what: ${computeOnClient { Guide.told()?.string }}, ${computeOnClient { Routes.route }?.way?.size} places")
		}
		fun shown(name: String, x: Double, z: Double, blocks: Double) {
			runOnClient { Minimap.hidden = true; it.setScreen(MapScreen(MapClient.here!!).also { map -> map.init(it, it.window.guiScaledWidth, it.window.guiScaledHeight); map.look(x, z, blocks) }) }
			waitTicks(80)
			takeScreenshot("map_walk_$name$under")
			runOnClient { it.setScreen(null); Minimap.hidden = false }
		}
		land()
		runOnClient { Guide.to(id, "Someone") }
		val near = found("to Someone") { true }
		check(near.way.length[0] in 743.0..1500.0) { "the way's ${near.way.length[0]} blocks" }
		check(near.way.kinds.none { it == Walk.LAVA }) { "through lava" }
		check(computeOnClient { Guide.told()!!.string }.endsWith("on foot")) { "it's not told as on foot" }
		runOnClient { mc -> Minimap.hidden = false; val to = Routes.ahead(16.0, 4.0).last(); mc.player!!.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3(to.x, to.y, to.z)) }
		waitTicks(20)
		takeScreenshot("map_walk_world$under")
		shown("near", from.first + 350.0, from.second + 125.0, 2.0)
		// (Off up in the air: straight there.)
		world.onServer { server -> server.playerList.players.first { it.uuid != id }.let { it.teleportTo(it.x, it.y + 30.0, it.z); it.abilities.flying = true; it.onUpdateAbilities() } }
		waitTicks(20)
		check(computeOnClient { Routes.route } == null) { "flying, it's still along the land" }
		land()
		val far = Waypoint("Far camp", from.first + 5000, 70, from.second + 3300, 0xFF70FF)
		runOnClient { MapClient.here!!.waypoints.add(far); Guide.to(far) }
		found("far, unseen") { it.unseen }
		shown("unseen", from.first + 2500.0, from.second + 1650.0, 16.0)
		world.onServer { server -> Satellites.data(server).kept.getOrPut(server.playerList.players.first { it.uuid != id }.uuid, ::HashMap)[planet] = Satellites.Seen(Survey(ByteArray(Survey.WIDE * Survey.HIGH) { 6 }), 1) }
		val seen = found("far, seen from orbit") { !it.unseen }
		check(seen.fine < seen.way.size) { "none of it's coarse" }
		check(seen.way.kinds.none { it == Walk.LAVA }) { "through lava" }
		waitTicks(100)
		shown("far", from.first + 2500.0, from.second + 1650.0, 16.0)
		runOnClient { Guide.stop(); MapClient.here!!.waypoints.remove(far) }
	}

	/**
	 * A ship sent from the map: to a waypoint from the ground's map and from the globe; not to one too near; to a member, and after them as they go; not to a
	 * stranger's ship; and to a place in a constellation.
	 */
	@ClientGameTest
	fun ClientGameTestContext.sending() {
		if (!ClientTestInput.selected("sending")) return
		val under = if (ModList.get().isLoaded("iris")) "_complementary" else ""
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			try {
				command("gamemode creative @a")
				command("time set noon")
				command("gamerule doMobSpawning false")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); Minimap.hidden = true }
				var from = 0 to 0
				onServer { from = start(it) }
				val (home, earth) = computeOnClient { val galaxy = GalaxyWorld.client!!; galaxy.home.id to SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true } }
				fun ground(server: MinecraftServer, x: Int, z: Int) = server.overworld().let { it.getChunk(x shr 4, z shr 4); it.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) }
				var other: ServerPlayer? = null
				var ship: UUID? = null
				var strange: UUID? = null
				var at = BlockPos.ZERO
				fun way(x: Double, z: Double) = computeOnClient { Sending.way(Level.OVERWORLD, x, z)!!.third.toList() }
				onServer { server ->
					val level = server.overworld()
					val player = server.playerList.players.first()
					// (Held still in the air: nowhere for it to rest on is as good as another.)
					val high = ground(server, from.first, from.second)
					player.teleportTo(level, from.first + 0.5, high + 1.0, from.second + 0.5, 0f, 10f)
					player.abilities.flying = true; player.onUpdateAbilities()
					other = mock(server, from.first + 700.5, ground(server, from.first + 700, from.second + 250) + 1.0, from.second + 250.5)
				}
				waitTicks(60)
				val id = other!!.uuid
				onServer { server ->
					val level = server.overworld()
					val player = server.playerList.players.first { it.uuid != id }
					val origin = BlockPos(from.first + 6, ground(server, from.first + 6, from.second) + 1, from.second)
					for (x in -1..4) for (z in -1..5) for (y in 0..5) level.setBlock(origin.offset(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
					for (x in -1..4) for (z in -1..5) level.setBlock(origin.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL)
					val computer = origin.offset(2, 1, 1)
					level.setBlock(computer, AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST), Block.UPDATE_ALL)
					ship = FlightGameTest().buildShipIn(level, origin, false, computer).uniqueId
					val stranger = UUID(3, 4)
					// (A stranger's, in orbit: known of by nobody here.)
					val out = Sending.way(Level.OVERWORLD, from.first.toDouble(), from.second.toDouble())!!.third
					GpsCover.over(server, earth, out) { it.owner = player.uuid; it.ownerName = player.scoreboardName; it.chosen = mapOf(id to "Someone") }
					strange = GpsCover.over(server, earth, out) { it.owner = stranger; it.ownerName = "Stranger"; ShipOwners.give(server, it.ship!!, stranger, "Stranger") }.first().let { (_, satellite) -> Satellites.data(server).satellites[satellite]!!.ship }
					Satellites.data(server).satellites.values.removeIf { it.owner == stranger }
				}
				waitTicks(60)
				check(computeOnClient { Guide.sight } == 3 && computeOnClient { Sending.lands }) { "${computeOnClient { Guide.sight }} satellites in view, and ${if (computeOnClient { Sending.lands }) "a" else "no"} ship here to send" }
				at = computeOnClient { Sending.computer()!!.blockPos }
				fun goal(): Goal? { var goal: Goal? = null; onServer { goal = (it.overworld().getBlockEntity(at) as? FlightComputerBlockEntity)?.plan?.goal }; return goal }
				fun click(x: Double, y: Double) = runOnClient { mc -> mc.screen!!.let { it.mouseClicked(x, y, 0); it.mouseReleased(x, y, 0) } }
				fun map() = runOnClient { it.setScreen(MapScreen(MapClient.here!!).also { map -> map.init(it, it.window.guiScaledWidth, it.window.guiScaledHeight); map.look(from.first + 3000.0, from.second + 2000.0, 24.0) }) }
				fun send() { val (x, y) = computeOnClient { (it.screen as MapScreen).sending() } ?: error("no button to send a ship by"); click(x, y); waitTicks(5) }
				fun off(a: List<Double>, b: List<Double>) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) }) * SphereFrames.trueRadius(earth)

				// (To a waypoint, from the ground's map.)
				val camp = Waypoint("Far camp", from.first + 7000, 70, from.second + 5000, 0xFF70FF)
				runOnClient { MapClient.here!!.waypoints.add(camp) }
				map()
				waitTicks(60)
				runOnClient { Guide.to(camp) }
				waitTicks(10)
				takeScreenshot("map_send_ground$under")
				send()
				val sent = goal()?.land ?: error("it's not been sent: ${goal()}")
				check(off(sent, way(camp.x + 0.5, camp.z + 0.5)) < 1.0) { "it's sent ${off(sent, way(camp.x + 0.5, camp.z + 0.5))} off the waypoint" }
				waitTicks(10)
				takeScreenshot("map_send_sent$under")
				send()
				check(goal() == null) { "stopped, it's still going" }

				// (Not to one it could all but walk to.)
				runOnClient { Guide.to(id, "Someone") }
				waitTicks(5)
				send()
				waitTicks(5)
				takeScreenshot("map_send_near$under")
				check(goal() == null) { "it's sent 700 blocks off by way of space" }

				// (The same waypoint, and Someone, on the globe.)
				val base = Waypoint("North base", from.first - 500_000, 70, from.second - 500_000, 0x50E0F0)
				runOnClient { MapClient.here!!.waypoints.add(base); it.setScreen(null); Guide.stop(); it.setScreen(MapScreen(MapClient.here!!)) }
				waitTicks(20)
				runOnClient { mc -> (mc.screen as MapScreen).toSystem(); (mc.screen as MapScreen).system!!.let { it.go(it.play.bodies.single { b -> b.body?.overworld == true }, 2.5 * earth.radius) } }
				waitTicks(80)
				fun spot(name: String) = computeOnClient { (it.screen as MapScreen).system!!.spots.shown(name) } ?: error("$name isn't on the globe")
				spot("Someone")
				spot("North base").let { (x, y) -> click(x, y) }
				waitTicks(10)
				val picked = computeOnClient { (it.screen as MapScreen).system!!.spots.picked?.name?.string }
				takeScreenshot("map_send_globe$under")
				check(picked == "North base") { "clicked on, it's $picked that's picked on the globe" }
				runOnClient { (it.screen as MapScreen).system!!.plan.land() }
				waitTicks(5)
				check(goal()?.land?.let { off(it, way(base.x + 0.5, base.z + 0.5)) < 1.0 } == true) { "sent there from the globe, it's to go to ${goal()}" }
				runOnClient { Sending.stop() }
				waitTicks(5)

				// (To a stranger's ship, not even asked for outright.)
				runOnClient { Sending.meet(home, strange!!) }
				waitTicks(5)
				check(goal() == null) { "it's sent to a stranger's ship" }
				runOnClient { Sending.to(strange!!) }
				waitTicks(5)
				check(goal() == null) { "it's sent after a stranger's ship" }

				// (To a place in a constellation.)
				val plan = Constellations.Plan(UUID.randomUUID(), Satellites.Kind.GPS, home, earth.path, 0.0, Constellation(6, 3, 1, 0.9, 1.9 * earth.radius), Satellites.Access.EVERYONE, emptyList())
				onServer { server -> Constellations.put(server, plan, server.playerList.players.first { it.uuid != id }.uuid, "Player") }
				runOnClient { mc -> (mc.screen as MapScreen).system!!.let { it.go(it.focus, 9.0 * earth.radius); if (!it.satellites.open) it.satellites.toggle() } }
				waitTicks(60)
				runOnClient { (it.screen as MapScreen).system!!.satellites.press("in place") }
				waitTicks(10)
				takeScreenshot("map_send_place$under")
				runOnClient { (it.screen as MapScreen).system!!.satellites.press("to place 1") }
				waitTicks(40)
				check(goal()?.ship == Constellations.place(plan.id, 0)) { "sent to the first place, it's to go to ${goal()}" }
				takeScreenshot("map_send_placed$under")
				runOnClient { (it.screen as MapScreen).system!!.satellites.press("on its way") }
				waitTicks(5)
				check(goal() == null) { "stopped, it's still going to its place" }

				// (To Someone far off, and after them.)
				var far = 0.0 to 0.0
				onServer { server -> (from.first + 9000 to from.second + 1000).let { (x, z) -> far = x + 0.5 to z + 0.5; other!!.teleportTo(server.overworld(), x + 0.5, ground(server, x, z) + 1.0, z + 0.5, 0f, 0f) } }
				waitTicks(20)
				runOnClient { Sending.to(id) }
				waitTicks(5)
				val first = goal() ?: error("it's not sent to Someone")
				val beside = off(first.land!!, way(far.first, far.second))
				check(first.beside?.who == id && beside in 8.0..60.0) { "it's sent $beside beside Someone: $first" }
				onServer { server -> (from.first + 9000 to from.second + 1400).let { (x, z) -> far = x + 0.5 to z + 0.5; other!!.teleportTo(server.overworld(), x + 0.5, ground(server, x, z) + 1.0, z + 0.5, 0f, 0f) } }
				var next = Double.NaN
				for (i in 0 until 15) { waitTicks(10); next = goal()?.land?.let { off(it, way(far.first, far.second)) } ?: error("it's no longer on its way to Someone"); if (next < 60.0) break }
				CreateAstronautics.LOGGER.info("Map: columns apart, sending: {} beside Someone, and {} once they'd gone 400 blocks on", beside, next)
				check(next in 8.0..60.0) { "Someone gone on, it's still sent $next off them" }
			} finally { runOnClient { it.setScreen(null); Minimap.hidden = false; Guide.stop() } }
		}
	}

	/** Somewhere to drive: open plains some 300 blocks north of there, neither flat nor steep, and level where it starts. */
	private fun plains(server: MinecraftServer): Pair<Int, Int> {
		val level = server.overworld()
		val land = PlanetSurfaces.land(level.chunkSource.randomState()) ?: error("no realistic land")
		val random = Random(5)
		fun open(x: Int, z: Int) = level.getUncachedNoiseBiome(x shr 2, 20, z shr 2).unwrapKey().get().location().path.endsWith("plains")
		fun high(x: Int, z: Int) = land.column(x, z).takeIf { it.water == Land.NONE && it.height > 64 }?.height
		return generateSequence { random.nextInt(2_400_000) - 1_200_000 to random.nextInt(1_600_000) - 800_000 }.take(200_000).filter { (x, z) -> open(x, z) && open(x + 50, z - 260) }.filter { (x, z) ->
			val near = (-1..1).flatMap { i -> (-1..1).map { j -> high(x + 8 * i, z + 8 * j) ?: return@filter false } }
			val way = (0..10).flatMap { k -> (-1..1).map { i -> if (!open(x + 5 * k + 40 * i, z - 26 * k)) return@filter false; high(x + 5 * k + 40 * i, z - 26 * k) ?: return@filter false } }
			near.max() - near.min() < 1.5 && way.max() - way.min() in 6.0..30.0
		}.firstOrNull() ?: error("no plains to drive over")
	}

	/** A car told on its computer's screen which links drive it, sent from the map to a waypoint over real land, and followed there. */
	@ClientGameTest
	fun ClientGameTestContext.driving() {
		if (!ClientTestInput.selected("driving")) return
		val under = if (ModList.get().isLoaded("iris")) "_complementary" else ""
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			try {
				command("gamemode creative @a")
				command("time set noon")
				command("gamerule doMobSpawning false")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); Minimap.hidden = true }
				var from = 0 to 0
				onServer { from = plains(it) }
				fun ground(server: MinecraftServer, x: Int, z: Int) = server.overworld().let { it.getChunk(x shr 4, z shr 4); it.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) }
				fun stand(x: Int, z: Int, up: Int, yaw: Float, pitch: Float) = onServer { server -> server.playerList.players.first().let { it.teleportTo(server.overworld(), x + 0.5, ground(server, x, z) + up.toDouble(), z + 0.5, yaw, pitch); it.abilities.flying = true; it.onUpdateAbilities() } }
				val camp = Waypoint("Camp", from.first + 50, 70, from.second - 260, 0xFF70FF)
				// (Seen first: a car's only sent over ground its sender knows.)
				for (k in listOf(2, 1, 0)) { stand(from.first + 25 * k, from.second - 130 * k, 20, 180f, 20f); waitTicks(40); mapped() }
				var ship: ServerSubLevel? = null
				onServer { server ->
					val level = server.overworld()
					val high = (-2..7).flatMap { i -> (-2..7).map { j -> ground(server, from.first + i, from.second + j) } }.max()
					for (x in -2..7) for (z in -2..7) for (y in 0..6) level.setBlock(BlockPos(from.first + x, high + y, from.second + z), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
					ship = TestCraft.car(level, BlockPos(from.first, high + 2, from.second))
					val player = server.playerList.players.first()
					for ((n, signal) in DRIVEN.withIndex()) player.inventory.setItem(n, TestCraft.signals(Craft.CAR).links[signal.ordinal].first.copyWithCount(16))
				}
				stand(from.first + 2, from.second + 12, 4, 180f, 20f)
				waitTicks(60)
				takeScreenshot("map_drive_car$under")
				val at = computeOnClient { Sending.computer() }?.blockPos ?: error("no computer near")
				fun click(x: Double, y: Double) { runOnClient { mc -> mc.screen!!.let { it.mouseClicked(x, y, 0); it.mouseReleased(x, y, 0) } }; waitTicks(2) }
				fun place() = JOMLConversion.toMojang(ship!!.logicalPose().position())

				// (Its signals, as they're set by hand.)
				runOnClient { it.options.keyShift.isDown = true }
				waitTicks(2)
				runOnClient { mc -> mc.level!!.getBlockState(at).useWithoutItem(mc.level!!, mc.player!!, BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false)) }
				runOnClient { it.options.keyShift.isDown = false }
				waitTicks(5)
				fun <T> screen(get: (SignalsScreen) -> T): T = computeOnClient { get(it.screen as? SignalsScreen ?: error("the signals' screen isn't open: ${it.screen}")) }
				val corner = screen { it.slot(0) }.let { (x, y) -> x - 53.0 to y - 70.0 }
				click(corner.first + 100, corner.second + 30)
				for ((n, signal) in DRIVEN.withIndex()) {
					val slot = screen { it.slot(signal.ordinal * 2) }; val own = screen { it.own(n) }
					click(slot.first + 9.0, slot.second + 9.0)
					click(own.first + 7.0, own.second + 7.0)
				}
				waitTicks(5)
				takeScreenshot("map_drive_signals$under")
				runOnClient { it.screen!!.onClose() }
				waitTicks(10)
				onServer { server ->
					val signals = TestCraft.computer(server.overworld(), ship!!.uniqueId).signals
					check(signals.craft == Craft.CAR && DRIVEN.all { signals.on(it) == TestCraft.signals(Craft.CAR).on(it) } && Signal.entries.all { it in DRIVEN || signals.on(it) == null }) { "what's set on the screen isn't what it's got: ${signals.craft}, ${signals.links}" }
				}

				// (Sent.)
				runOnClient { MapClient.here!!.waypoints.add(camp); Guide.to(camp); it.setScreen(MapScreen(MapClient.here!!).also { map -> map.init(it, it.window.guiScaledWidth, it.window.guiScaledHeight); map.look(from.first + 25.0, from.second - 130.0, 1.5) }) }
				waitTicks(60)
				computeOnClient { (it.screen as MapScreen).sending() }.let { it ?: error("no button to send the car by") }.let { (x, y) -> click(x, y) }
				var trip: Trip? = null
				for (i in 0 until 60) { waitTicks(5); trip = computeOnClient { Sending.trip }; if (trip != null) break }
				takeScreenshot("map_drive_sent$under")
				val way = trip ?: error("it's not been sent")
				runOnClient { it.setScreen(null) }
				var ticks = 0
				var last = place()
				var gone = 0.0
				while (ticks < 3000) {
					waitTicks(5); ticks += 5
					val now = place()
					gone += now.distanceTo(last); last = now
					onServer { server -> server.playerList.players.first().let { it.teleportTo(server.overworld(), now.x - 9.0, now.y + 7.0, now.z + 11.0, 218f, 25f); it.abilities.flying = true; it.onUpdateAbilities() } }
					if (ticks == 300 || ticks == 600) takeScreenshot("map_drive_way_$ticks$under")
					if (ticks % 100 == 0) CreateAstronautics.LOGGER.info("Map: columns apart, driving: {} ticks, {} {} {} from its start", ticks, (now.x - from.first).toInt(), now.y.toInt(), (now.z - from.second).toInt())
					if (computeOnClient { Sending.trip } == null) break
				}
				val off = hypot(last.x - camp.x, last.z - camp.z)
				CreateAstronautics.LOGGER.info("Map: columns apart, driving: {} blocks driven in {} ticks by {} corners, {} from the waypoint", gone, ticks, way.size, off)
				takeScreenshot("map_drive_there$under")
				check(off < 12.0) { "after $ticks ticks it's $off blocks from the waypoint" }
			} finally { runOnClient { it.setScreen(null); it.options.keyShift.isDown = false; Minimap.hidden = false; Guide.stop() } }
		}
	}

	/**
	 * A train line over real land: named and coloured on a station's own screen; drawn with its stops and train; and taken to a waypoint by its far end, on foot to
	 * its station, waiting there, aboard, and on foot again.
	 */
	@ClientGameTest
	fun ClientGameTestContext.trains() {
		if (!ClientTestInput.selected("trains")) return
		val under = if (ModList.get().isLoaded("iris")) "_complementary" else ""
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			try {
				command("gamemode creative @a")
				command("time set noon")
				command("gamerule doMobSpawning false")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); Minimap.hidden = true }
				var from = 0 to 0
				onServer { server -> from = plains(server).let { (x, z) -> x to z - 260 } }
				fun ground(server: MinecraftServer, x: Int, z: Int) = server.overworld().let { it.getChunk(x shr 4, z shr 4); it.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) }
				fun stand(x: Int, z: Int, yaw: Float, pitch: Float, up: Int = 0) = onServer { server -> server.playerList.players.first().let { it.abilities.flying = up > 0; it.onUpdateAbilities(); it.teleportTo(server.overworld(), x + 0.5, ground(server, x, z) + up.toDouble(), z + 0.5, yaw, pitch) } }
				val earth = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true } }

				// (The line: 240 blocks south, and 260 east.)
				var test: TestTrain? = null
				for ((x, z) in listOf(0 to 40, 0 to 200, 130 to 250, 270 to 250)) { stand(from.first + x, from.second + z, 0f, 30f, 30); waitTicks(40); mapped() }
				onServer { server ->
					val heights = (0..240 step 8).map { ground(server, from.first, from.second + it) } + (0..276 step 8).map { ground(server, from.first + it, from.second + 256) }
					test = TestTrain(server.overworld(), from.first, heights.sorted()[heights.size / 2] + 1, from.second, 240, 260).also { it.lay() }
				}
				// (Each part's near for a while first: track joins up in its own tick, and a station on it would be made again by that, its train under way to the old one.)
				for ((x, z) in listOf(270 to 250, 130 to 250, 10 to 220, 20 to 130, 20 to 60)) { stand(from.first + x, from.second + z, 90f, 20f, 20); waitTicks(40) }
				val stations = ArrayList<BlockPos>()
				onServer { test!!.let { stations += it.station(it.south(20), Direction.WEST, Direction.SOUTH); stations += it.station(it.south(130), Direction.WEST, Direction.NORTH); stations += it.station(it.east(240), Direction.NORTH, Direction.WEST) } }
				for ((station, name) in stations.zip(listOf("Harbour", "Mill", "Summit")).reversed()) { stand(station.x + 8, station.z + 8, 90f, 20f, 20); waitTicks(40); onServer { test!!.named(station, name) } }
				onServer { test!!.built(stations[0]) }
				waitTicks(10)
				var train: Train? = null
				onServer { train = test!!.train(stations[0]); test!!.sent(train!!, listOf("Mill", "Summit", "Harbour"), 8) }
				waitTicks(20)

				// (Named, by hand.)
				val here = stations[0]
				stand(here.x - 2, here.z + 2, -140f, 20f)
				waitTicks(20)
				runOnClient { mc -> mc.gameMode!!.useItemOn(mc.player!!, InteractionHand.MAIN_HAND, BlockHitResult(Vec3.atCenterOf(here), Direction.UP, here, false)) }
				waitTicks(20)
				runOnClient { mc ->
					val screen = mc.screen as? StationScreen ?: error("the station's screen isn't open: ${mc.screen}")
					val box = screen.children().filterIsInstance<EditBox>().last()
					check(box.isVisible) { "nothing's said to call at the station" }
					val (x, y) = box.x + 20.0 to box.y + 6.0
					screen.mouseClicked(x, y, 0); screen.mouseReleased(x, y, 0)
					for (letter in "Coast Line") { screen.keyPressed(letter.uppercaseChar().code, 0, 0); screen.charTyped(letter, 0) }
					check(mc.screen === screen && box.value == "Coast Line") { "what's typed is ${box.value}, on ${mc.screen}" }
					// (The colour after the one it'd have had.)
					screen.mouseClicked(box.x + box.width + 10.0, y, 0); screen.mouseReleased(box.x + box.width + 10.0, y, 0)
				}
				waitTicks(5)
				takeScreenshot("map_trains_station$under")
				runOnClient { it.screen!!.onClose() }
				for (i in 0 until 40) { waitTicks(5); if (computeOnClient { Lines.all.isNotEmpty() }) break }
				val line = computeOnClient { Lines.all.singleOrNull() } ?: error("no line's told of")
				check(line.name == "Coast Line" && line.stops.map { it.name } == listOf("Harbour", "Mill", "Summit") && line.runs.all { it.isNotEmpty() }) { "the line is $line" }
				runOnClient { Minimap.hidden = false }
				waitTicks(300)
				takeScreenshot("map_trains_minimap$under")
				fun shown(name: String, x: Double, z: Double, blocks: Double) {
					runOnClient { Minimap.hidden = true; it.setScreen(MapScreen(MapClient.here!!).also { map -> map.init(it, it.window.guiScaledWidth, it.window.guiScaledHeight); map.look(x, z, blocks) }) }
					waitTicks(60)
					takeScreenshot("map_trains_$name$under")
					runOnClient { it.setScreen(null); Minimap.hidden = false }
				}
				shown("line", from.first + 130.0, from.second + 130.0, 1.0)
				shown("near", from.first + 20.0, from.second + 230.0, 0.25)

				// (To a camp past its far end.)
				onServer { server -> server.playerList.players.first().let { player -> GpsCover.over(server, earth, Sending.way(Level.OVERWORLD, from.first.toDouble(), from.second.toDouble())!!.third) { it.owner = player.uuid; it.ownerName = player.scoreboardName } } }
				val camp = Waypoint("Camp", from.first + 320, 70, from.second + 275, 0xFF70FF)
				stand(from.first - 45, from.second + 50, -140f, 5f)
				waitTicks(60)
				check(computeOnClient { Guide.sight } == 3) { "${computeOnClient { Guide.sight }} satellites in view" }
				runOnClient { MapClient.here!!.waypoints.add(camp); Guide.to(camp) }
				fun told() = computeOnClient { Guide.told()?.string ?: "nothing" }
				fun log(what: String) = CreateAstronautics.LOGGER.info("Map: columns apart, trains, {}: {}", what, told())
				var n = 0
				while (computeOnClient { Lines.going } == null) { if (n++ > 400) error("it's never by train: ${told()}"); if (n % 40 == 0) log("not yet"); waitTicks(5) }
				log("to the station after ${n * 5} ticks")
				check(computeOnClient { Lines.going!!.on.name } == "Harbour" && computeOnClient { Lines.going!!.off.name } == "Summit") { "it's ${told()}" }
				for (i in 0 until 60) { if (computeOnClient { Routes.route } != null) break; waitTicks(5) }
				check(computeOnClient { Routes.route!!.blocks } < 200.0) { "the way on foot is ${computeOnClient { Routes.route!!.blocks }} blocks: not to the station" }
				takeScreenshot("map_trains_walk$under")
				shown("way", from.first + 130.0, from.second + 130.0, 1.0)
				stand(here.x - 2, here.z + 2, -110f, 10f)
				waitTicks(20)
				log("at the station")
				check(told().contains("Wait here")) { "at the station, it's ${told()}" }
				takeScreenshot("map_trains_wait$under")
				fun at(): String? { var at: String? = null; onServer { at = train!!.getCurrentStation()?.name }; return at }
				fun until(name: String, most: Int) { var k = 0; while (at() != name) { if (k++ > most / 2) error("the train hasn't come to $name in $most ticks: ${told()}"); if (k % 50 == 0) log("till $name"); waitTicks(2) } }
				// (Just come, not about to go.)
				if (at() == "Harbour") until("Mill", 2400)
				until("Harbour", 2400)
				onServer { server -> server.playerList.players.first().let { player -> train!!.carriages[0].forEachPresentEntity { it.addSittingPassenger(player, 0) } } }
				waitTicks(20)
				log("aboard")
				val whole = computeOnClient { Lines.going }
				check(whole?.aboard == true && whole.off.name == "Summit") { "aboard, it's ${told()}" }
				val boarded = computeOnClient { it.level!!.gameTime }
				val said = whole!!.first.comes
				runOnClient { it.player!!.xRot = 10f }
				until("Mill", 1200)
				waitTicks(200)
				log("under way")
				takeScreenshot("map_trains_aboard$under")
				shown("riding", from.first + 130.0, from.second + 200.0, 0.5)
				until("Summit", 1200)
				val took = (computeOnClient { it.level!!.gameTime } - boarded) / 20.0
				waitTicks(10)
				log("there")
				CreateAstronautics.LOGGER.info("Map: columns apart, trains: said to take {} s, and took {}", said, took)
				check(told().contains("Get off here")) { "there, it's ${told()}" }
				takeScreenshot("map_trains_off$under")
				check(abs(said - took) < 8.0) { "the ride was said to take $said s, and took $took" }
				onServer { server -> server.playerList.players.first().stopRiding() }
				stand(stations[2].x, stations[2].z - 3, -90f, 10f)
				for (i in 0 until 100) { waitTicks(5); if (computeOnClient { Lines.going == null && Routes.route != null }) break }
				log("on from there")
				check(computeOnClient { Lines.going } == null && told().endsWith("on foot")) { "off the train, it's ${told()}" }

				// (And no line, once it's given no name.)
				onServer { server -> TrainLines.name(server, train!!.graph, test!!.at(stations[0]).station!!, line.stops.map { it.name }, "", 0) }
				waitTicks(20)
				check(computeOnClient { Lines.all.isEmpty() }) { "there's still a line: ${computeOnClient { Lines.all }}" }
			} finally { runOnClient { it.setScreen(null); Minimap.hidden = false; Guide.stop() } }
		}
	}

	/** The satellite planner: how many it takes for an exact place anywhere on Earth, and over one side; one kept, and a place in it filled by a satellite put there. */
	@ClientGameTest
	fun ClientGameTestContext.planner() {
		if (!ClientTestInput.selected("planner")) return
		val under = if (ModList.get().isLoaded("iris")) "_complementary" else ""
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			try {
				command("gamemode creative @a")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); Minimap.hidden = true }
				val earth = computeOnClient { val galaxy = GalaxyWorld.client!!; SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true } }
				command("execute as @p at @p run astronautics planet orbit ${earth.path}")
				for (i in 0 until 40) { if (computeOnClient { it.level?.dimension()?.let(LocalFrames::clientFrame) != null }) break; waitTicks(5) }
				waitTicks(40)
				fun <T> plan(get: (ConstellationView) -> T): T = computeOnClient { get((it.screen as MapScreen).system!!.satellites) }
				fun made(): Constellation { waitTicks(5); for (i in 0 until 100) { plan { it.made() }?.let { return it }; waitTicks(5) }; error("no satellites worked out") }
				fun open(away: Double) { runOnClient { it.setScreen(MapScreen(null)) }; waitTicks(20); runOnClient { mc -> (mc.screen as MapScreen).system!!.let { it.go(it.play.bodies.single { b -> b.body?.overworld == true }, away * earth.radius); if (!it.satellites.open) it.satellites.toggle() } }; waitTicks(60) }
				open(22.0)
				val whole = made()
				CreateAstronautics.LOGGER.info("Map: columns apart, planner: all of Earth takes {}, {} of it", whole, plan { it.shares() })
				check(whole.count == 10 && plan { it.shares() } > 0.99) { "exact places all over Earth take $whole, over ${plan { it.shares() }} of it" }
				takeScreenshot("map_planner_whole$under")
				runOnClient { (it.screen as MapScreen).system!!.satellites.scroll(3, -1) }
				repeat(3) { made(); runOnClient { (it.screen as MapScreen).system!!.satellites.scroll(3, -1) } }
				check(made().count == 6 && plan { it.shares() } < 0.9) { "six do it: ${plan { it.shares() }}" }
				waitTicks(10)
				takeScreenshot("map_planner_fewer$under")
				runOnClient { (it.screen as MapScreen).system!!.satellites.press(1) }
				val side = made()
				check(side.count == 3 && side.planes == 1) { "one side takes $side" }
				waitTicks(10)
				takeScreenshot("map_planner_side$under")
				runOnClient { (it.screen as MapScreen).system!!.satellites.press(5) }
				waitTicks(5)
				runOnClient { (it.screen as MapScreen).system!!.satellites.press(6) }
				waitTicks(60)
				val kept = plan { it.kept() }.singleOrNull() ?: error("it's not been kept")
				check(kept.mine && kept.filled.isEmpty() && kept.plan.count == 3 && kept.plan.access == Satellites.Access.TEAM) { "kept, it's $kept" }
				runOnClient { it.setScreen(null) }
				// (One put where its second's to be.)
				onServer { server ->
					val player = server.playerList.players.first()
					val frame = LocalFrames.frame(server, player.level().dimension()) ?: error("in no frame")
					put(frame, earth, kept.plan.shape.orbit(1, earth.gm, kept.plan.begun, LocalFrames.now(server)))
					raft(player, AstronauticsBlocks.GPS_TRANSMITTER.get())
				}
				waitTicks(100)
				open(22.0)
				for (i in 0 until 20) { if (plan { it.kept() }.singleOrNull()?.filled?.isNotEmpty() == true) break; waitTicks(10) }
				check(plan { it.kept() }.single().filled == listOf(1)) { "with one in its second place, filled are ${plan { it.kept() }.single().filled}" }
				// (Picked from under the one being made: the settings between.)
				made()
				waitTicks(2)
				runOnClient { (it.screen as MapScreen).system!!.satellites.press(7) }
				waitTicks(10)
				// (It's been set as the plan is, that one said nobody; and set again with it.)
				fun access(): Satellites.Access { var access = Satellites.Access.CHOSEN; onServer { access = Satellites.data(it).satellites.values.single().access }; return access }
				check(access() == Satellites.Access.TEAM) { "put in its place, it's for ${access()}" }
				runOnClient { (it.screen as MapScreen).system!!.let { v -> v.look(v.focus, 0.6, 1.2, 22.0 * earth.radius) } }
				waitTicks(10)
				takeScreenshot("map_planner_filled$under")
				runOnClient { (it.screen as MapScreen).system!!.satellites.press(2) }
				waitTicks(40)
				check(access() == Satellites.Access.EVERYONE) { "its constellation's set for everyone, it's for ${access()}" }
				runOnClient { (it.screen as MapScreen).system!!.satellites.press(4) }
				waitTicks(40)
				check(plan { it.kept() }.isEmpty()) { "dropped, it's still there" }
			} finally { runOnClient { it.setScreen(null) } }
		}
	}

	/** [frame] put on [orbit] round [body] (by the system's blocks: its own are of what it falls through). */
	private fun put(frame: LocalFrames.Frame, body: PlayBody, orbit: Conic) {
		val scale = cbrt(frame.fall.gm / body.gm)
		val r = DoubleArray(3); val v = DoubleArray(3)
		orbit.at(orbit.epoch, r, v)
		frame.fall = Conic(DoubleArray(3) { r[it] * scale }, DoubleArray(3) { v[it] * scale }, frame.fall.gm, orbit.epoch)
	}

	/** A small ship six blocks east of [player], with [on] (a satellite's block, theirs and for [chosen]) on it. */
	private fun raft(player: ServerPlayer, on: Block?, chosen: Map<UUID, String> = emptyMap()): SubLevel {
		val level = player.serverLevel()
		val at = player.blockPosition().offset(6, 2, 0)
		val all = ArrayList<BlockPos>()
		for (dx in -1..1) for (dz in -1..1) at.offset(dx, 0, dz).also { level.setBlock(it, Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_ALL); all += it }
		if (on != null) {
			at.above().also { level.setBlock(it, on.defaultBlockState(), Block.UPDATE_ALL); all += it }
			(level.getBlockEntity(at.above()) as SatelliteBlockEntity).let { it.own(player); it.share(Satellites.Access.CHOSEN, chosen) }
		}
		return SubLevelAssemblyHelper.assembleBlocks(level, at, all, BoundingBox3i(BlockPos(at.x - 1, at.y, at.z - 1), BlockPos(at.x + 1, at.y + 1, at.z + 1)))
	}

	/** Someone else in the game, at ([x], [y], [z]) of the overworld, with nobody at the other end. */
	private fun mock(server: MinecraftServer, x: Double, y: Double, z: Double): ServerPlayer {
		val cookie = CommonListenerCookie.createInitial(GameProfile(UUID(5, 6), "Someone"), false)
		val player = ServerPlayer(server, server.overworld(), cookie.gameProfile(), cookie.clientInformation())
		val connection = Connection(PacketFlow.SERVERBOUND)
		EmbeddedChannel(connection)
		NetworkRegistry.configureMockConnection(connection)
		server.playerList.placeNewPlayer(connection, player, cookie)
		player.setGameMode(GameType.CREATIVE)
		player.isNoGravity = true
		player.teleportTo(server.overworld(), x, y, z, 0f, 0f)
		return player
	}

	@ClientGameTest
	fun ClientGameTestContext.groundMap() {
		if (!ClientTestInput.selected("groundMap")) return
		// (Under a shader pack, only the pictures it could change.)
		val pack = ModList.get().isLoaded("iris")
		val under = if (pack) "_pack" else ""
		withTestWorld(seed = "20", preset = PlanetLand.PRESET) {
			val config = AstronauticsConfig.Client.Map
			// (The player's own settings, put back after.)
			val kept = listOf(config.minimap, config.minimapTurns, config.grid)
			val shape = config.minimapShape; val scale = config.scale
			val distance = computeOnClient { it.options.renderDistance().get() }
			try {
				command("gamemode spectator @a")
				command("time set noon")
				runOnClient { it.tutorial.setStep(TutorialSteps.NONE); it.options.renderDistance().set(10) }
				var from = 0 to 0
				onServer { from = start(it) }
				CreateAstronautics.LOGGER.info("Map: columns from {}", from)
				command("tp @a ${from.first} 200 ${from.second} 30 35")
				waitTicks(100)
				if (pack) { PackSeen.reload(); waitTicks(60); check(computeOnClient { PackSeen.inUse() }) { "no shader pack in use" } }
				mapped()
				val (px, pz) = computeOnClient { it.player!!.blockX to it.player!!.blockZ }

				// (The map against the world, column by column.)
				var right = 0; var wrong = 0
				for (dx in -60..60 step 7) for (dz in -60..60 step 7) {
					val x = px + dx; val z = pz + dz
					val spot = at(x, z)
					val top = computeOnClient { it.level!!.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1 }
					if (spot != null && top - spot.height in 0..3) right++ else wrong++
				}
				CreateAstronautics.LOGGER.info("Map: {} columns as the world has them, {} not", right, wrong)
				check(wrong <= right / 50) { "the map's not the world's: $right columns right, $wrong wrong" }

				// (What's built shows.)
				command("fill ${px + 3} 200 ${pz + 3} ${px + 6} 200 ${pz + 6} gold_block")
				waitTicks(60)
				check(at(px + 4, pz + 4)?.block?.`is`(Blocks.GOLD_BLOCK) == true) { "what's built isn't on the map: ${at(px + 4, pz + 4)?.block}" }

				runOnClient {
					val here = MapClient.here!!
					here.waypoints.add(Waypoint("Camp", px + 40, 90, pz - 50, 0x28BE5A))
					here.waypoints.add(Waypoint("Far Hill", px - 350, 140, pz + 600, 0xE23A2E))
					Minimap.hidden = false
					config.minimap = true; config.minimapTurns = false; config.minimapShape = MinimapShape.SQUARE; config.scale = AstronauticsConfig.MapScale.AUTO
				}
				waitTicks(40)
				takeScreenshot("map_minimap_square$under")
				// (What it costs: frames a second with it and without, each over a few seconds.)
				val rates = listOf(true, false, true, false).map { on ->
					runOnClient { config.minimap = on }
					waitTicks(60)
					on to (0 until 4).map { waitTicks(20); computeOnClient { mc -> mc.fps } }.average()
				}
				CreateAstronautics.LOGGER.info("Map: columns apart, frames a second with the minimap and without: {}", rates)
				runOnClient { config.minimap = true }
				runOnClient { config.minimapTurns = true; config.minimapShape = MinimapShape.ROUND }
				waitTicks(20)
				takeScreenshot("map_minimap_round$under")
				// (Whatever the interface's scale, the minimap and the map are as big as they were; its buttons aren't.)
				val gui = computeOnClient { it.options.guiScale().get() }
				for (size in if (pack) emptyList() else listOf(2, 3)) {
					runOnClient { it.options.guiScale().set(size); it.resizeDisplay() }
					waitTicks(20)
					takeScreenshot("map_minimap_gui$size")
					runOnClient { it.setScreen(MapScreen(MapClient.here!!)) }
					waitTicks(40)
					takeScreenshot("map_screen_gui$size")
					runOnClient { it.setScreen(null) }
				}
				runOnClient { it.options.guiScale().set(gui); it.resizeDisplay() }
				waitTicks(20)
				if (pack) {
					runOnClient { it.setScreen(MapScreen(MapClient.here!!)) }
					waitTicks(40)
					takeScreenshot("map_screen$under")
					closeUp(this, px, pz, under)
					return@withTestWorld
				}

				// (A walk, so there's ground on the map that isn't loaded.)
				for (n in 1..7) {
					command("execute as @a at @s run tp @s ~128 ~ ~64")
					mapped()
				}
				val before = at(px, pz) ?: error("where it began isn't on the map")
				runOnClient { it.setScreen(MapScreen(MapClient.here!!)) }
				waitTicks(40)
				takeScreenshot("map_screen")
				// (Its list of waypoints, from the button at the bottom; and dragged.)
				runOnClient { mc -> mc.screen!!.let { it.mouseClicked(it.width / 2.0, it.height - 18.0, 0); it.mouseReleased(it.width / 2.0, it.height - 18.0, 0) } }
				runOnClient { mc -> mc.screen!!.let { it.mouseClicked(300.0, 130.0, 0); it.mouseDragged(360.0, 160.0, 0, 60.0, 30.0); it.mouseReleased(360.0, 160.0, 0) } }
				waitTicks(20)
				takeScreenshot("map_screen_list")
				for ((name, blocks) in listOf("close" to 0.25, "near" to 1.0, "wide" to 4.0, "far" to 32.0)) {
					runOnClient { (it.screen as MapScreen).look(px + 450.0, pz + 225.0, blocks) }
					waitTicks(60)
					takeScreenshot("map_screen_$name")
				}
				closeUp(this, px, pz, under)
				runOnClient { config.grid = true; (it.screen as MapScreen).look(px.toDouble(), pz.toDouble(), 0.8) }
				waitTicks(40)
				takeScreenshot("map_screen_grid")
				// (Lines of latitude and longitude from as far out as the ground goes.)
				runOnClient { config.grid = false; (it.screen as MapScreen).look(px.toDouble(), pz.toDouble(), 1000.0) }
				waitTicks(40)
				takeScreenshot("map_screen_farthest")
				runOnClient { (it.screen as MapScreen).look(px.toDouble(), pz.toDouble(), 0.5) }
				// (Scrolled out past the ground, the system, then the galaxy; and in on where you are, the same back to the ground.)
				scrolled(-1.0, "ground", "system")
				scrolled(-1.0, "system", "galaxy")
				waitTicks(100)
				takeScreenshot("map_screen_galaxy")
				scrolled(1.0, "galaxy", "system")
				scrolled(1.0, "system", "ground")
				// (By its dial: up to the galaxy, and back down to the ground, close up.)
				runOnClient { (it.screen as MapScreen).raise(1.0) }
				waitTicks(40)
				check(computeOnClient { (it.screen as MapScreen).galaxy != null }) { "raised all the way, it's not the galaxy" }
				takeScreenshot("map_screen_dial")
				runOnClient { (it.screen as MapScreen).raise(0.65) }
				waitTicks(40)
				check(shown() == "system") { "lowered to the middle, it's the ${shown()}" }
				runOnClient { (it.screen as MapScreen).raise(0.15) }
				waitTicks(40)
				check(shown() == "ground") { "lowered, it's not the ground" }
				runOnClient { config.grid = false; it.setScreen(MapOptionsScreen(it.screen as MapScreen)) }
				waitTicks(20)
				takeScreenshot("map_options")
				runOnClient { mc -> mc.setScreen(WaypointScreen(MapScreen(MapClient.here!!), MapClient.here!!.waypoints, null, Waypoint("Lookout", px, 90, pz))) }
				waitTicks(20)
				takeScreenshot("map_waypoint")
				runOnClient { it.setScreen(null) }

				// (Left and come back to: the map as it was, from its files.)
				val folder = computeOnClient { MapClient.here!!.map.dir }
				reopen()
				check(Files.isDirectory(folder.resolve("0")) && Files.isDirectory(folder.resolve("10"))) { "nothing of the map kept in $folder" }
				runOnClient { ClientTestInput.lock(it) }
				for (i in 0 until 200) { if (computeOnClient { MapClient.here != null }) break; waitTick() }
				val after = at(px, pz) ?: error("the map's forgotten where it began")
				check(after.height == before.height && after.block == before.block && after.biome == before.biome) { "the map's changed: $before, $after" }
				check(computeOnClient { MapClient.here!!.waypoints.all.map { it.name } } == listOf("Camp", "Far Hill")) { "waypoints not kept" }

				// (Another world's another map: the Nether's, under its roof.)
				command("execute in minecraft:the_nether run tp @a 40 60 40 30 20")
				waitTicks(100)
				for (i in 0 until 200) { if (computeOnClient { MapClient.here?.map?.dir != folder && MapClient.here != null }) break; waitTick() }
				mapped()
				runOnClient { it.setScreen(MapScreen(MapClient.here!!)) }
				waitTicks(40)
				takeScreenshot("map_screen_nether")
			} finally {
				runOnClient {
					it.setScreen(null)
					config.minimap = kept[0]; config.minimapTurns = kept[1]; config.grid = kept[2]; config.minimapShape = shape; config.scale = scale
					Minimap.hidden = true
					it.options.renderDistance().set(distance)
				}
			}
		}
	}

	private companion object { val DRIVEN = listOf(Signal.LEFT, Signal.RIGHT, Signal.FASTER, Signal.BRAKE) }
}
