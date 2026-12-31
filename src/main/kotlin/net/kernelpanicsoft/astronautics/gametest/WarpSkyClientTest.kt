package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.FittedModule
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.content.flight.panel.PanelSlot
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.CameraType
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.kernelpanicsoft.astronautics.client.map.MapClient
import net.kernelpanicsoft.astronautics.client.map.MapScreen
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.Goal
import net.kernelpanicsoft.astronautics.space.ShipMotion
import net.minecraft.client.Minecraft
import org.joml.Vector3d
import kotlin.math.pow
import kotlin.math.abs

/** Aboard a ship at warp, its pilot in their seat: by the Earth at rest, then faster and faster out of the system and between the stars, and dropping out; pictures ahead, aside and behind. */
@Suppress("unused")
class WarpSkyClientTest {
	@ClientGameTest
	fun ClientGameTestContext.warpSky() {
		if (!ClientTestInput.selected("warpSky")) return
		withTestWorld(seed = "astronautics", ponderflat = false) {
			command("gamemode creative @a")
			onServer { server -> board(server) }
			waitTicks(40)
			onServer { server ->
				val player = server.playerList.players.first()
				val level = player.serverLevel()
				val box = LocalFrames.ships(level).single().plot.boundingBox
				val seat = BlockPos.betweenClosed(BlockPos(box.minX(), box.minY(), box.minZ()), BlockPos(box.maxX(), box.maxY(), box.maxZ())).first { level.getBlockState(it).`is`(AstronauticsBlocks.HELM_SEAT.get()) }.immutable()
				SeatBlock.sitDown(level, seat, player)
				Helm.take(player, seat.north())
				for (pos in WarpDrive.loaded(level)) (level.getBlockEntity(pos) as WarpCoreBlockEntity).setting.setValue(90)
			}
			/** The switch and the lever, as a pilot would have them. */
			fun set(on: Boolean, lever: Double) = onServer { server ->
				val level = server.playerList.players.first().serverLevel()
				for (pos in Flight.loaded(level)) if (level.getBlockEntity(pos) is ControlPanelBlockEntity) {
					ShipPanels.set(level, pos, ControlChannels.THROTTLE.get(), lever.toFloat())
					ShipPanels.set(level, pos, ControlChannels.WARP.get(), if (on) 1f else 0f)
				}
			}
			fun look(name: String, yaw: Float, pitch: Float = 0f, outside: Boolean = false) {
				runOnClient {
					it.options.cameraType = if (outside) CameraType.THIRD_PERSON_BACK else CameraType.FIRST_PERSON
					it.player!!.yRot = yaw; it.player!!.yRotO = yaw; it.player!!.xRot = pitch; it.player!!.xRotO = pitch
				}
				waitTicks(2)
				takeScreenshot("warp_$name")
			}
			fun round(name: String) {
				look("${name}_ahead", 180f, -15f)
				look("${name}_behind", 0f, -10f)
				look("${name}_side", 90f, -10f)
				look("${name}_out", 215f, 12f, outside = true)
				look("${name}_out_behind", 20f, 5f, outside = true)
			}
			fun told(name: String) = computeOnClient { LocalFrames.looked() }.let { frame ->
				CreateAstronautics.LOGGER.info("Warp sky: {}, in {}, going {} times light's speed ({})", name, frame?.parent?.location(), frame?.warp?.speed, frame?.warp)
				frame
			}
			for (i in 0 until 600) if (computeOnClient { SpaceSky.ready }) break else waitTick()
			waitTicks(40)
			round("rest")
			set(true, 0.17)
			waitTicks(50)
			told("just past light")
			round("slow")
			set(true, 0.56)
			waitTicks(80)
			val five = told("warp five")
			check(five?.warp?.let { abs(it.factor - 5.0) < 0.1 } == true) { "not at warp 5: ${five?.warp}" }
			round("five")
			set(true, 1.0)
			waitTicks(400)
			val out = told("between the stars")
			check(out?.parent?.let(SpaceDimensions::cellOf) != null) { "still in ${out?.parent?.location()}" }
			round("stars")
			set(false, 0.0)
			look("drop", 180f, -15f)
			for (n in 1..3) { waitTicks(5); takeScreenshot("warp_drop_$n") }
			waitTicks(60)
			check(told("out of warp")?.warp == null) { "still at warp" }
			look("after", 180f, -15f)
			runOnClient { it.options.cameraType = CameraType.FIRST_PERSON }
		}
	}

	/** Sent from by the Earth to a world of the nearest star with any, on that star's map: the pictures are what its map and its plan's screen say, before, on the way and there. */
	@ClientGameTest
	fun ClientGameTestContext.warpPilot() {
		if (!ClientTestInput.selected("warpPilot")) return
		withTestWorld(seed = "astronautics", ponderflat = false) {
			command("gamemode creative @a")
			onServer { server -> board(server) }
			waitTicks(40)
			onServer { server ->
				val player = server.playerList.players.first()
				val level = player.serverLevel()
				for (pos in WarpDrive.loaded(level)) (level.getBlockEntity(pos) as WarpCoreBlockEntity).setting.setValue(90)
				val box = LocalFrames.ships(level).single().plot.boundingBox
				val seat = BlockPos.betweenClosed(BlockPos(box.minX(), box.minY(), box.minZ()), BlockPos(box.maxX(), box.maxY(), box.maxZ())).first { level.getBlockState(it).`is`(AstronauticsBlocks.HELM_SEAT.get()) }.immutable()
				SeatBlock.sitDown(level, seat, player)
			}
			for (i in 0 until 600) if (computeOnClient { SpaceSky.ready }) break else waitTick()
			fun map(mc: Minecraft) = mc.screen as MapScreen
			fun plan(server: MinecraftServer) = server.playerList.players.first().serverLevel().let { level -> Flight.loaded(level).firstNotNullOfOrNull { level.getBlockEntity(it) as? FlightComputerBlockEntity } }?.plan
			var star = 0L
			onServer { server ->
				val galaxy = GalaxyWorld.of(server)
				val home = galaxy.position(galaxy.home, 0.0)
				star = galaxy.near(home[0], home[1], home[2], 20.0).filter { it.id != galaxy.home.id }.sortedBy { galaxy.position(it, 0.0).let { p -> (0..2).sumOf { k -> (p[k] - home[k]).pow(2) } } }
					.first { SystemDimensions.play(galaxy.system(it)).bodies.any { b -> b.star < 0 } }.id
			}
			fun open(name: String) {
				runOnClient { mc ->
					mc.setScreen(MapScreen(MapClient.here))
					map(mc).toSystem(GalaxyWorld.client!!.star(star)!!)
					map(mc).system!!.let { v -> v.look(v.play.bodies.first { it.star < 0 }.also { b -> CreateAstronautics.LOGGER.info("Warp pilot: to {}", b.name) }, 0.9, 1.1, 6.0 * v.play.bodies.first { it.star < 0 }.radius) }
				}
				waitTicks(30)
				takeScreenshot("pilot_map_$name")
			}
			open("before")
			check(computeOnClient { map(it).system!!.plan.ready }) { "from another star's map there's no sending it there" }
			runOnClient { map(it).system!!.plan.go() }
			waitTicks(20)
			var goal: Goal? = null
			onServer { goal = plan(it)?.goal }
			check(goal?.warp == true) { "told to go, its goal's $goal" }
			fun look(name: String) {
				runOnClient { it.setScreen(null); it.player!!.yRot = 200f; it.player!!.yRotO = 200f; it.player!!.xRot = 30f; it.player!!.xRotO = 30f }
				waitTicks(4)
				takeScreenshot("pilot_panel_$name")
			}
			look("turning")
			for (i in 0 until 60) { if (computeOnClient { LocalFrames.looked()?.warp?.let { it.medium > 5.0 } == true }) break; waitTicks(10) }
			look("warp")
			open("warp")
			runOnClient { it.setScreen(null) }
			for (i in 0 until 1200) { onServer { goal = plan(it)?.goal }; if (goal?.warp != true) break; waitTicks(10) }
			waitTicks(40)
			var there = 0L
			onServer { server -> server.playerList.players.first().serverLevel().let { level -> LocalFrames.ships(level).single().let { ship -> there = ShipMotion.of(level, ship, Vector3d())?.star ?: 0L } } }
			CreateAstronautics.LOGGER.info("Warp pilot: by star {}, sent to {}, its goal {}", there, star, goal)
			check(there == star) { "sent to $star, it's by $there" }
			look("there")
			open("there")
			runOnClient { it.setScreen(null) }
		}
	}

	/** A deck with a helm at its fore, a computer, what turns it, and a warp drive of two tiers under it, over the Earth, facing north, and the player by it. */
	private fun board(server: MinecraftServer) {
		val galaxy = GalaxyWorld.of(server)
		val earth = SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }
		val map = SphereFrames.mapKey(galaxy.home.id, earth.path)
		val grid = Grid.scale(galaxy, map)
		val (_, level) = LocalFrames.make(server, map, doubleArrayOf(2.0 * SphereFrames.trueRadius(earth) / grid, 0.0, 2.0 * SphereFrames.trueRadius(earth) / grid), DoubleArray(3))
		for (x in -2..2) for (z in -2..2) level.setChunkForced(x, z, true)
		val player = server.playerList.players.first()
		player.teleportTo(level, 0.5, 2.0, 0.5, setOf(), 180f, 0f)
		PlayerOrientation.reset(player, level.dimension())
		SubLevelAssemblyHelper.assembleBlocks(level, BlockPos(0, -1, 0), build(level), BoundingBox3i(BlockPos(-4, -6, -5), BlockPos(4, 0, 12)))
	}

	private fun build(level: ServerLevel): List<BlockPos> {
		val all = ArrayList<BlockPos>()
		fun put(pos: BlockPos, state: BlockState) { level.setBlock(pos, state, Block.UPDATE_ALL); all += pos }
		for (x in -3..3) for (z in -4..12) if (abs(x) < 3 || z in -2..10) put(BlockPos(x, -1, z), Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState())
		put(BlockPos.ZERO, AstronauticsBlocks.HELM_SEAT.get().defaultBlockState())
		val panel = BlockPos.ZERO.north()
		put(panel, AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState())
		(level.getBlockEntity(panel) as ControlPanelBlockEntity).fit(FittedModule(PanelSlot.FAR_LEFT, ControlModules.YOKE.get()))
		put(panel.east(), AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState())
		(level.getBlockEntity(panel.east()) as ControlPanelBlockEntity).fit(FittedModule(PanelSlot.FAR_LEFT, ControlModules.PLAN.get()))
		put(BlockPos(2, 0, 2), AstronauticsBlocks.FLIGHT_COMPUTER.get().defaultBlockState().setValue(FlightComputerBlock.PROGRAM, FlightComputerBlock.MOST))
		put(BlockPos(-2, 0, 2), AstronauticsBlocks.GYROSCOPE.get().defaultBlockState())
		val core = BlockPos(0, -4, 6)
		put(core, AstronauticsBlocks.WARP_CORE.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH))
		(level.getBlockEntity(core) as WarpCoreBlockEntity).fill()
		for (pos in WarpDrive.coils(core, Direction.Axis.Y, 2)) put(pos, AstronauticsBlocks.WARP_COIL.get().defaultBlockState())
		return all
	}
}
