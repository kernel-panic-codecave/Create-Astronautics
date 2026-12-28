package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.astronautics.physics.toRadians
import org.joml.Quaterniond
import net.minecraft.world.level.block.DirectionalBlock
import net.kernelpanicsoft.astronautics.content.flight.MultiblockMain
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import com.simibubi.create.content.contraptions.actors.seat.SeatBlock
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.CockpitBlock
import net.kernelpanicsoft.astronautics.content.flight.CockpitBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import org.joml.Vector3d
import java.nio.file.Path

/**
 * Cockpits' and the gyroscope's Flare effects: a console cockpit and a pod, each sat in (an armor stand: its holograms
 * on) with its pilot pulling back, rolling right and thrusting forward (its yoke turned and pushed), and a gyroscope
 * working hard (its gimbal swung, its rotor spinning); seen from behind the seats, idle and moving. They drew.
 */
@Suppress("unused")
class FlightPartsClientTest {
	@ClientGameTest
	fun ClientGameTestContext.flightParts() {
		if (!ClientTestInput.selected("flightParts")) return
		withTestWorld {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set noon",
				"gamemode spectator @p", "tp @p 6.0 -56.4 -3.2 0 30")) command(setup)
			val console = BlockPos(4, -59, 2)
			val pod = BlockPos(8, -59, 2)
			val gyro = BlockPos(2, -59, 3)
			onServer { server ->
				val level = server.overworld()
				for ((pos, block) in listOf(console to AstronauticsBlocks.CONTROL_SEAT.get(), pod to AstronauticsBlocks.COCKPIT.get())) {
					val state = block.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH)
					level.setBlock(pos, state, Block.UPDATE_ALL)
					(block as CockpitBlock).build(level, pos, state)
					val pilot = EntityType.ARMOR_STAND.create(level)!!
					pilot.moveTo(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
					level.addFreshEntity(pilot)
					SeatBlock.sitDown(level, pos, pilot)
					(level.getBlockEntity(pos) as? CockpitBlockEntity)?.show(PilotInput(Vector3d(0.0, 0.0, 1.0), Vector3d(0.8, 0.0, 0.8), true))
				}
				level.setBlock(gyro, AstronauticsBlocks.GYROSCOPE.get().defaultBlockState(), Block.UPDATE_ALL)
				(level.getBlockEntity(gyro) as? GyroscopeBlockEntity)?.drive(0.9f)
				// (Styled as other blocks, as copycats: the seat polished andesite, the cockpit copper, the gyroscope bricks.)
				(level.getBlockEntity(console) as? FlightPartBlockEntity)?.style(Blocks.POLISHED_ANDESITE.defaultBlockState())
				(level.getBlockEntity(pod) as? FlightPartBlockEntity)?.style(Blocks.COPPER_BLOCK.defaultBlockState())
				(level.getBlockEntity(gyro) as? FlightPartBlockEntity)?.style(Blocks.BRICKS.defaultBlockState())
			}
			// (A ship turned 30 degrees: white concrete either side of a thruster styled as it, which should shade as they do.)
			onServer { server ->
				val level = server.overworld()
				val blocks = (0..2).map { BlockPos(2 + it, -59, 8) }
				level.setBlock(blocks[0], Blocks.WHITE_CONCRETE.defaultBlockState(), Block.UPDATE_ALL)
				level.setBlock(blocks[2], Blocks.WHITE_CONCRETE.defaultBlockState(), Block.UPDATE_ALL)
				val thruster = AstronauticsBlocks.HYDROGEN_THRUSTER.get().defaultBlockState().setValue(DirectionalBlock.FACING, Direction.UP)
				level.setBlock(blocks[1], thruster, Block.UPDATE_ALL)
				(level.getBlockEntity(blocks[1]) as? FlightPartBlockEntity)?.style(Blocks.WHITE_CONCRETE.defaultBlockState())
				val all = blocks + (AstronauticsBlocks.HYDROGEN_THRUSTER.get() as MultiblockMain).spaces(blocks[1], thruster)
				(AstronauticsBlocks.HYDROGEN_THRUSTER.get() as MultiblockMain).build(level, blocks[1], thruster)
				val bounds = BoundingBox3i(BlockPos(2, -59, 8), BlockPos(4, -58, 8))
				val ship = SubLevelAssemblyHelper.assembleBlocks(level, blocks[1], all, bounds)
				RigidBodyHandle.of(ship)?.teleport(Vector3d(ship.logicalPose().position()), Quaterniond().rotateY(toRadians(30.0)))
			}
			waitTicks(30)
			settle()
			val first = takeScreenshot("flight_parts")
			waitTicks(40)
			takeScreenshot("flight_parts_later")
			// (Close: over the console pilot's shoulder, at its holograms.)
			command("tp @p 4.5 -59.25 2.55 0 0")
			waitTicks(20)
			val close = takeScreenshot("flight_parts_close")
			command("tp @p 8.5 -59.25 2.55 0 0")
			waitTicks(20)
			takeScreenshot("flight_parts_cockpit_view")
			command("tp @p 10.6 -57.6 5.6 135 25")
			waitTicks(20)
			takeScreenshot("flight_parts_cockpit_front")
			command("tp @p 3.5 -57.0 5.5 0 35")
			waitTicks(20)
			takeScreenshot("flight_parts_ship_shading")
			command("tp @p 2.5 -58.0 1.6 0 30")
			waitTicks(20)
			takeScreenshot("flight_parts_gyro")
			val holo = { shot: Path -> fraction(shot) { r, g, b -> b > 190 && g > 150 && r < 110 } }
			CreateAstronautics.LOGGER.info("Flight parts: holo fraction {}, close to {}", "%.4f".format(holo(first)), "%.4f".format(holo(close)))
			// (Bluer than the sky, which counts for none; some 0.012 to 0.017 of the view close to, only a few lines from farther.)
			check(holo(close) > 0.004) { "no holograms" }
		}
	}
}
