package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.flight.FlightClient
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.MultiblockMain
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModule
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlModules
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.FittedModule
import net.kernelpanicsoft.astronautics.content.flight.panel.PanelSlot
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipSettings
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import org.joml.Quaterniond
import org.joml.Vector3d
import org.joml.Vector3f
import org.lwjgl.glfw.GLFW

/** A helm and its modules, a reaction wheel at work and a styled thruster as they're drawn; and a helm worked by its player's own hands. */
@Suppress("unused")
class FlightPartsClientTest {
	private val setup = listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set noon")

	/** A U of panels open to the south, its front middle panel at [front]: its corners three small modules each, the yoke ahead, the navball at the right. */
	private fun helm(level: ServerLevel, front: BlockPos) {
		fun panel(pos: BlockPos, facing: Direction) {
			val state = AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(ControlPanelBlock.FACING, facing)
			level.setBlock(pos, Block.updateFromNeighbourShapes(state, level, pos), Block.UPDATE_ALL)
		}
		panel(front.west().south(), Direction.WEST); panel(front.east().south(), Direction.EAST)
		for (pos in listOf(front.west(), front, front.east())) panel(pos, Direction.NORTH)
		fun fit(pos: BlockPos, module: ControlModule, slot: PanelSlot) = (level.getBlockEntity(pos) as ControlPanelBlockEntity).fit(FittedModule(slot, module))
		fit(front, ControlModules.YOKE.get(), PanelSlot.FAR_LEFT)
		// (The left corner: its lever ahead, its gauge in the bend, the cut button on its near slot.)
		fit(front.west(), ControlModules.THROTTLE.get(), PanelSlot.FAR_RIGHT)
		fit(front.west(), ControlModules.GAUGE.get(), PanelSlot.FAR_LEFT)
		fit(front.west(), ControlModules.CUTOFF.get(), PanelSlot.NEAR_LEFT)
		// (The right corner: the switches, and gauges in the bend and near; the navball, a wide one, on the straight panel at the right.)
		fit(front.east(), ControlModules.SWITCHES.get(), PanelSlot.FAR_LEFT)
		fit(front.east(), ControlModules.GAUGE.get(), PanelSlot.FAR_RIGHT)
		fit(front.east(), ControlModules.GAUGE.get(), PanelSlot.NEAR_RIGHT)
		(level.getBlockEntity(front.east()) as ControlPanelBlockEntity).let { it.fit(it.on(PanelSlot.NEAR_RIGHT)!!.fitted.next(0)!!) }
		fit(front.east().south(), ControlModules.NAVBALL.get(), PanelSlot.FAR_LEFT)
		ShipPanels.set(level, front, ControlChannels.THROTTLE.get(), 0.6f)
		ShipPanels.set(level, front, ControlChannels.RCS.get(), 1f)
	}

	@ClientGameTest
	fun ClientGameTestContext.flightParts() {
		if (!ClientTestInput.selected("flightParts")) return
		withTestWorld {
			for (line in setup + listOf("gamemode spectator @p", "tp @p 6.5 -57.2 5.4 180 35")) command(line)
			val front = BlockPos(6, -59, 2)
			val gyro = BlockPos(2, -59, 3)
			onServer { server ->
				val level = server.overworld()
				helm(level, front)
				(level.getBlockEntity(front) as ControlPanelBlockEntity).show(Vector3f(0.5f, 0.0f, 0.6f))
				level.setBlock(front.south(2), AstronauticsBlocks.HELM_SEAT.get().defaultBlockState(), Block.UPDATE_ALL)
				// (Three in a row, the last styled as copper, a navball across it and the one before; and round an outer corner.)
				for (k in 0..2) level.setBlock(BlockPos(11 + k, -59, 2), AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState(), Block.UPDATE_ALL)
				(level.getBlockEntity(BlockPos(13, -59, 2)) as FlightPartBlockEntity).style(Blocks.COPPER_BLOCK.defaultBlockState())
				level.setBlock(BlockPos(11, -59, 1), AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(ControlPanelBlock.FACING, Direction.WEST), Block.UPDATE_ALL)
				(level.getBlockEntity(BlockPos(12, -59, 2)) as ControlPanelBlockEntity).fit(FittedModule(PanelSlot.FAR_RIGHT, ControlModules.NAVBALL.get()))
				level.setBlock(gyro, AstronauticsBlocks.GYROSCOPE.get().defaultBlockState(), Block.UPDATE_ALL)
				(level.getBlockEntity(gyro) as? GyroscopeBlockEntity)?.drive(y = 0.9f)
				(level.getBlockEntity(gyro) as? FlightPartBlockEntity)?.style(Blocks.BRICKS.defaultBlockState())
			}
			// (A ship turned 30 degrees: white concrete either side of a thruster styled as it, which should shade as they do, and a helm.)
			onServer { server ->
				val level = server.overworld()
				val blocks = (0..2).map { BlockPos(2 + it, -59, 10) }
				level.setBlock(blocks[0], Blocks.WHITE_CONCRETE.defaultBlockState(), Block.UPDATE_ALL)
				level.setBlock(blocks[2], Blocks.WHITE_CONCRETE.defaultBlockState(), Block.UPDATE_ALL)
				val thruster = AstronauticsBlocks.HYDROGEN_THRUSTER.get().defaultBlockState().setValue(DirectionalBlock.FACING, Direction.UP)
				level.setBlock(blocks[1], thruster, Block.UPDATE_ALL)
				(level.getBlockEntity(blocks[1]) as? FlightPartBlockEntity)?.style(Blocks.WHITE_CONCRETE.defaultBlockState())
				val all = (blocks + (AstronauticsBlocks.HYDROGEN_THRUSTER.get() as MultiblockMain).spaces(blocks[1], thruster)).toMutableList()
				(AstronauticsBlocks.HYDROGEN_THRUSTER.get() as MultiblockMain).build(level, blocks[1], thruster)
				val aboard = BlockPos(6, -59, 10)
				helm(level, aboard)
				all += listOf(aboard, aboard.west(), aboard.east(), aboard.west().south(), aboard.east().south())
				val ship = SubLevelAssemblyHelper.assembleBlocks(level, blocks[1], all, BoundingBox3i(BlockPos(2, -59, 10), BlockPos(7, -58, 11)))
				RigidBodyHandle.of(ship)?.teleport(Vector3d(ship.logicalPose().position()), Quaterniond().rotateY(toRadians(30.0)))
			}
			waitTicks(30)
			settle()
			takeScreenshot("helm")
			for ((name, at) in listOf("helm_seated" to "6.5 -58.9 4.3 180 30", "helm_above" to "6.5 -57.4 3.6 180 65", "helm_left" to "6.3 -58.9 3.1 150 45", "helm_right" to "6.7 -58.9 3.1 -150 45", "helm_navball" to "6.6 -58.9 3.5 -90 40",
				"helm_behind" to "9.5 -57.4 -1.0 45 30", "helm_outer" to "12.5 -57.6 4.6 170 35", "helm_ship" to "7.0 -57.0 13.5 170 35", "helm_ship_shading" to "3.5 -57.0 6.5 0 35", "helm_gyro" to "2.5 -58.0 0.6 0 30")) {
				command("tp @p $at")
				waitTicks(20)
				takeScreenshot(name)
			}
			command("time set midnight")
			command("tp @p 6.5 -58.9 4.3 180 30")
			waitTicks(30)
			takeScreenshot("helm_night")
		}
	}

	/**
	 * A ship on the ground, its player sat at its helm: they click the yoke with their own hands and have it; hold the nose-up key and the
	 * ship's told so; Z opens the throttle; they stay in their seat though Shift's down, and the inventory's key doesn't open it; Escape
	 * lets go, and doesn't stop the game.
	 */
	@ClientGameTest
	fun ClientGameTestContext.helmInHand() {
		if (!ClientTestInput.selected("helmInHand")) return
		withTestWorld {
			for (line in setup + listOf("gamemode creative @p", "tp @p 6.5 -58 6.5 180 30")) command(line)
			onServer { server ->
				val level = server.overworld()
				for (x in 4..8) for (z in 1..5) level.setBlock(BlockPos(x, -59, z), Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_ALL)
				helm(level, BlockPos(6, -58, 2))
				ShipPanels.set(level, BlockPos(6, -58, 2), ControlChannels.THROTTLE.get(), 0f)
				level.setBlock(BlockPos(6, -58, 3), AstronauticsBlocks.HELM_SEAT.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH), Block.UPDATE_ALL)
				level.setBlock(BlockPos(4, -58, 5), AstronauticsBlocks.GYROSCOPE.get().defaultBlockState(), Block.UPDATE_ALL)
				val all = BlockPos.betweenClosed(BlockPos(4, -59, 1), BlockPos(8, -58, 5)).map { it.immutable() }.filter { !level.getBlockState(it).isAir }
				SubLevelAssemblyHelper.assembleBlocks(level, BlockPos(6, -59, 3), all, BoundingBox3i(BlockPos(4, -59, 1), BlockPos(8, -58, 5)))
			}
			waitTicks(20)
			fun panel(server: MinecraftServer): ControlPanelBlockEntity {
				val level = server.overworld()
				return Flight.loaded(level).mapNotNull { level.getBlockEntity(it) as? ControlPanelBlockEntity }.first { it.flies }
			}
			onServer { server -> SeatBlock.sitDown(server.overworld(), panel(server).blockPos.south(), server.playerList.players.first()) }
			waitTicks(10)
			computeOnClient { it.player!!.yRot = 180f; it.player!!.xRot = 38f }
			waitTicks(5)
			takeScreenshot("hand_before")
			runOnClient { it.gui.chat.clearMessages(true) }
			// (Their own click, on whatever their eyes are on.)
			val hit = computeOnClient { mc ->
				val hit = mc.hitResult
				if (hit is BlockHitResult && hit.type == HitResult.Type.BLOCK) mc.gameMode!!.useItemOn(mc.player!!, InteractionHand.MAIN_HAND, hit)
				"$hit ${(hit as? BlockHitResult)?.let { mc.level!!.getBlockState(it.blockPos) }}"
			}
			waitTicks(5)
			check(computeOnClient { FlightClient.helm != null }) { "clicking the yoke didn't take it (looking at $hit)" }
			fun key(code: Int, down: Boolean) = computeOnClient { mc -> mc.keyboardHandler.keyPress(mc.window.window, code, 0, if (down) GLFW.GLFW_PRESS else GLFW.GLFW_RELEASE, 0) }
			key(GLFW.GLFW_KEY_S, true); key(GLFW.GLFW_KEY_E, true); key(GLFW.GLFW_KEY_LEFT_SHIFT, true)
			waitTicks(10)
			takeScreenshot("hand_flying")
			var turn = Vector3f()
			var throttle = 0f
			var seated = false
			onServer { server ->
				turn = Vector3f(panel(server).turn); throttle = panel(server).settings[ControlChannels.THROTTLE.get()]
				seated = server.playerList.players.first().isPassenger
			}
			CreateAstronautics.LOGGER.info("Helm in hand: turn {}, throttle {}, seated {}", turn, throttle, seated)
			val screen = computeOnClient { it.screen?.javaClass?.simpleName }
			key(GLFW.GLFW_KEY_S, false); key(GLFW.GLFW_KEY_E, false); key(GLFW.GLFW_KEY_LEFT_SHIFT, false)
			check(turn.x > 0.9f && turn.z > 0.9f) { "holding nose up and roll right turned the yoke $turn" }
			check(throttle in 0.1f..0.6f) { "half a second of Shift put the throttle at $throttle" }
			check(seated) { "Shift had them out of their seat" }
			check(screen == null) { "the roll key opened $screen" }
			// (The hotbar: the jets' key twice, once to pick and once to do; then the marks' page, and prograde on it.)
			fun press(code: Int) { key(code, true); key(code, false); waitTicks(3) }
			val held = computeOnClient { it.player!!.inventory.selected }
			press(GLFW.GLFW_KEY_3)
			takeScreenshot("hand_bar")
			var settings = ShipSettings()
			fun look() = onServer { server -> settings = panel(server).settings }
			look()
			check(settings.on(ControlChannels.RCS.get())) { "picking the jets on the hotbar switched them" }
			press(GLFW.GLFW_KEY_3)
			look()
			check(!settings.on(ControlChannels.RCS.get())) { "the jets' key again didn't switch them" }
			press(GLFW.GLFW_KEY_2); press(GLFW.GLFW_KEY_2); press(GLFW.GLFW_KEY_2)
			takeScreenshot("hand_bar_marks")
			press(GLFW.GLFW_KEY_2)
			look()
			check(FlightMark.of(settings[ControlChannels.SAS_MODE.get()]) == FlightMark.PROGRADE && settings.on(ControlChannels.SAS.get())) { "prograde picked and done, SAS is at ${settings[ControlChannels.SAS_MODE.get()]}" }
			check(computeOnClient { it.player!!.inventory.selected } == held) { "the ship's hotbar moved the player's own" }
			press(GLFW.GLFW_KEY_9); press(GLFW.GLFW_KEY_9)
			key(GLFW.GLFW_KEY_Z, true); key(GLFW.GLFW_KEY_Z, false)
			waitTicks(5)
			onServer { server -> throttle = panel(server).settings[ControlChannels.THROTTLE.get()]; turn = Vector3f(panel(server).turn) }
			check(throttle == 1f) { "Z put the throttle at $throttle" }
			check(turn.length() < 0.05f) { "the keys let go left the yoke at $turn" }
			key(GLFW.GLFW_KEY_ESCAPE, true); key(GLFW.GLFW_KEY_ESCAPE, false)
			waitTicks(5)
			check(computeOnClient { FlightClient.helm == null && it.screen == null }) { "Escape: helm ${computeOnClient { FlightClient.helm }}, screen ${computeOnClient { it.screen }}" }
			check(computeOnClient { it.player!!.isPassenger }) { "letting go had them out of their seat" }
		}
	}
}
