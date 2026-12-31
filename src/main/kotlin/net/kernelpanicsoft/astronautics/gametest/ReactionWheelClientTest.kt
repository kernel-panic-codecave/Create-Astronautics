package net.kernelpanicsoft.astronautics.gametest

import com.mojang.blaze3d.platform.NativeImage
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.flight.FlightEffects
import net.kernelpanicsoft.astronautics.client.flight.FlightMeshes
import net.kernelpanicsoft.astronautics.client.flight.GyroscopeEffect
import net.kernelpanicsoft.astronautics.client.flight.GyroscopeLook
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import org.joml.Quaterniond
import org.joml.Vector3d
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs

/**
 * Reaction wheels (the gyroscope block): one turning its ship about the upright axis, one in a wall of smooth stone styled
 * as it, one on a ship turned 30 degrees, and the item, as in an inventory. Drawn by day and night; the wheels on the axis
 * it's working about spin many times as fast as the others, which idle.
 */
@Suppress("unused")
class ReactionWheelClientTest {
	@ClientGameTest
	fun ClientGameTestContext.reactionWheel() {
		if (!ClientTestInput.selected("reactionWheel")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000",
				"gamemode spectator @p", "tp @p 4.7 -60.3 2.3 144 32")) command(setup)
			val working = BlockPos(3, -60, 0)
			val styled = BlockPos(7, -60, 0)
			val wheel = AstronauticsBlocks.GYROSCOPE.get().defaultBlockState()
			onServer { server ->
				val level = server.overworld()
				level.setBlock(working, wheel, Block.UPDATE_ALL)
				(level.getBlockEntity(working) as GyroscopeBlockEntity).drive(y = 0.9f)
				for (x in 6..8) for (y in 0..1) if (x != 7 || y != 0) level.setBlock(BlockPos(x, -60 + y, 0), Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL)
				level.setBlock(styled, wheel, Block.UPDATE_ALL)
				(level.getBlockEntity(styled) as GyroscopeBlockEntity).style(Blocks.SMOOTH_STONE.defaultBlockState())
				val blocks = (0..2).map { BlockPos(11 + it, -60, 0) }
				for (pos in blocks) level.setBlock(pos, if (pos == blocks[1]) wheel else Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL)
				val ship = SubLevelAssemblyHelper.assembleBlocks(level, blocks[1], blocks, BoundingBox3i(blocks[0], blocks[2]))
				RigidBodyHandle.of(ship)?.teleport(Vector3d(ship.logicalPose().position()), Quaterniond().rotateY(toRadians(30.0)))
			}
			command("summon item_display 1.0 -59.5 0.5 {item:{id:\"astronautics:gyroscope\",count:1},item_display:\"gui\",billboard:\"center\"}")
			waitTicks(40)
			settle()
			takeScreenshot("reaction_wheel")
			waitTicks(3)
			takeScreenshot("reaction_wheel_later")
			val speeds = computeOnClient { minecraft ->
				check(GyroscopeLook.meshes().all(FlightMeshes.meshes::containsKey)) { "the reaction wheel's meshes aren't all there" }
				val entity = minecraft.level!!.getBlockEntity(working) as GyroscopeBlockEntity
				(FlightEffects.of(entity, GyroscopeLook) as GyroscopeEffect).let { effect -> Direction.Axis.entries.map { abs(effect.speed(it)) } }
			}
			CreateAstronautics.LOGGER.info("Reaction wheel: its wheels' speeds {}", speeds)
			val (x, y, z) = speeds
			for ((name, at) in listOf("item" to "1.0 -60.9 2.2 180 8", "styled" to "8.6 -60.4 3.0 155 18", "ship" to "13.4 -60.1 2.6 150 30", "all" to "6.5 -56.5 8.5 180 25")) {
				command("tp @p $at")
				waitTicks(20)
				takeScreenshot("reaction_wheel_$name")
			}
			for (setup in listOf("setblock 2 -59 -1 lantern", "time set midnight", "tp @p 4.7 -60.3 2.3 144 32")) command(setup)
			waitTicks(40)
			takeScreenshot("reaction_wheel_night")
			// (A lamp put down between flight parts that were there already and ones put there after: both lit by it alike.)
			for (setup in listOf("setblock 2 -60 20 astronautics:gyroscope", "setblock 2 -60 22 astronautics:hydrogen_thruster[facing=up]")) command(setup)
			waitTicks(20)
			command("setblock 3 -60 21 lantern")
			waitTicks(20)
			for (setup in listOf("setblock 4 -60 20 astronautics:gyroscope", "setblock 4 -60 22 astronautics:hydrogen_thruster[facing=up]", "tp @p 3.5 -58.5 25.5 180 35")) command(setup)
			waitTicks(40)
			val lamp = takeScreenshot("reaction_wheel_lamp")
			val evenly = brightness(lamp, 0.32..0.42) / brightness(lamp, 0.58..0.68)
			CreateAstronautics.LOGGER.info("Reaction wheel: parts there before their lamp {} as bright as those after", evenly)
			check(evenly > 0.9) { "flight parts there before their lamp are $evenly as bright as those put there after" }
			check(y > 5f * x && y > 5f * z) { "the wheels it's working with spin at $y, the others at $x and $z" }
		}
	}

	/** The mean brightness of [shot]'s middle rows, over [across] of its width. */
	private fun brightness(shot: Path, across: ClosedFloatingPointRange<Double>): Double =
		Files.newInputStream(shot).use { NativeImage.read(it) }.use { image ->
			var sum = 0L
			var count = 0
			for (y in (image.height * 0.38).toInt() until (image.height * 0.7).toInt()) for (x in (image.width * across.start).toInt() until (image.width * across.endInclusive).toInt()) {
				val abgr = image.getPixelRGBA(x, y)
				sum += (abgr and 0xFF) + (abgr shr 8 and 0xFF) + (abgr shr 16 and 0xFF)
				count++
			}
			sum.toDouble() / count
		}
}
