package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.Create
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity
import com.simibubi.create.content.trains.station.StationBlockEntity
import com.simibubi.create.content.trains.track.TrackBlock
import com.simibubi.create.content.trains.track.TrackBlockEntity
import com.simibubi.create.content.trains.track.TrackShape
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import java.util.UUID

/** Maglev as it's drawn: its track, straight and in a curve, and its bogeys. Under a shader pack too, if there's one. */
@Suppress("unused")
class MaglevClientTest {
	@ClientGameTest
	fun ClientGameTestContext.maglevParts() {
		if (!ClientTestInput.selected("maglevParts")) return
		withTestWorld {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "gamerule doWeatherCycle false", "weather clear", "kill @e[type=!player]", "time set noon",
				"gamemode spectator @p", "tp @p 0.5 -55.5 -3.5 -25 32")) command(setup)
			onServer { server ->
				val level = server.overworld()
				lay(level, AstronauticsBlocks.MAGLEV_TRACK.get(), AstronauticsBlocks.MAGLEV_TRACK_ITEM.get(), 0)
				lay(level, AstronauticsBlocks.KRASNIKOV_TRACK.get(), AstronauticsBlocks.KRASNIKOV_TRACK_ITEM.get(), KRASNIKOV)
			}
			waitTicks(60)
			settle()
			takeScreenshot("maglev")
			command("tp @p 5.5 -57.6 0.5 50 22")
			waitTicks(40)
			takeScreenshot("maglev_bogey")
			command("time set midnight")
			waitTicks(40)
			takeScreenshot("maglev_night")
			command("tp @p ${KRASNIKOV + 5.5} -57.6 0.5 50 22")
			waitTicks(40)
			takeScreenshot("krasnikov_night")
			command("time set noon")
			waitTicks(40)
			takeScreenshot("krasnikov_bogey")
			// (Where track runs through track: a crossing, square and at 45 degrees, and a curve leaving a straight.)
			for ((name, x) in listOf("maglev" to 0, "krasnikov" to KRASNIKOV)) {
				command("tp @p ${x + 4.5} -55 10.5 35 40")
				waitTicks(40)
				takeScreenshot("${name}_crossing")
				command("tp @p ${x + 13.5} -54 1.5 40 38")
				waitTicks(40)
				takeScreenshot("${name}_junction")
				command("tp @p ${x - 5.5} -57 3.5 -40 25")
				waitTicks(40)
				takeScreenshot("${name}_slope")
			}
			// (A lamp put over a curve already drawn lights it.)
			command("time set midnight")
			command("setblock 12 ${FLOOR + 4} 7 minecraft:glowstone")
			command("tp @p 13.5 -54 1.5 40 38")
			waitTicks(40)
			takeScreenshot("maglev_curve_lamp")
		}
	}

	/** A straight with two bogeys, crossed twice and then climbing; beside it one a curve leaves. */
	private fun lay(level: ServerLevel, track: TrackBlock, item: Item, x: Int) {
		fun set(dx: Int, y: Int, z: Int, shape: TrackShape) =
			level.setBlock(BlockPos(x + dx, FLOOR + y, z), track.defaultBlockState().setValue(TrackBlock.SHAPE, shape), Block.UPDATE_ALL)
		val along = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.ZO)
		// (Laid as a player lays one: its start, then the ground where it ends.)
		val start = BlockPos(x + 9, FLOOR + 1, 2)
		level.setBlock(start, along, Block.UPDATE_ALL)
		val player = FakePlayerFactory.getMinecraft(level)
		val stack = ItemStack(item, 64)
		player.setItemInHand(InteractionHand.MAIN_HAND, stack)
		for ((pos, yaw) in listOf(start to 0f, BlockPos(x + 17, FLOOR, 10) to -90f)) {
			player.moveTo(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5, yaw, 30f)
			stack.useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(Vec3.atCenterOf(pos).add(0.0, 0.5, 0.0), Direction.UP, pos, false)))
		}
		check((level.getBlockEntity(start) as? TrackBlockEntity)?.connections?.isNotEmpty() == true) { "no curve laid" }
		for (z in 3..12) set(9, 1, z, TrackShape.ZO)
		for (z in 0..27) if (z != 14 && z != 21) set(2, 1, z, TrackShape.ZO)
		for (z in listOf(3, 7)) level.setBlock(BlockPos(x + 2, FLOOR + 2, z), track.getBogeyAnchor(level, BlockPos(x + 2, FLOOR + 1, z), along), Block.UPDATE_ALL)
		for (dx in -3..7) set(dx, 1, 14, if (dx == 2) TrackShape.CR_O else TrackShape.XO)
		for (d in -4..4) set(2 + d, 1, 21 + d, if (d == 0) TrackShape.CR_PDZ else TrackShape.PD)
		for (k in 0..3) set(-9, 1 + k, 7 + k, TrackShape.AS)
		for (z in 0..6) set(-9, 1, z, TrackShape.ZO)
	}

	/** A train of two carriages, each on one bogey, and what's between them. */
	@ClientGameTest
	fun ClientGameTestContext.maglevTrain() {
		if (!ClientTestInput.selected("maglevTrain")) return
		withTestWorld {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "gamerule doWeatherCycle false", "weather clear", "kill @e[type=!player]", "time set noon",
				"gamemode spectator @p", "tp @p -4.5 -57 10.5 -90 25")) command(setup)
			val station = BlockPos(5, FLOOR + 1, 12)
			var middle = 0.0
			onServer { server ->
				val level = server.overworld()
				for (z in 0..24) level.setBlock(BlockPos(2, FLOOR + 1, z), AstronauticsBlocks.MAGLEV_TRACK.get().defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.ZO), Block.UPDATE_ALL)
			}
			waitTicks(20)
			onServer { server ->
				val level = server.overworld()
				// (As a player lays one: the track it's for, then the ground it stands on.)
				val player = FakePlayerFactory.getMinecraft(level)
				val stack = AllBlocks.TRACK_STATION.asStack()
				player.setItemInHand(InteractionHand.MAIN_HAND, stack)
				player.moveTo(2.5, FLOOR + 2.0, 10.5, 0f, 30f)
				for (pos in listOf(BlockPos(2, FLOOR + 1, 12), station.below())) {
					stack.useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(Vec3.atCenterOf(pos).add(0.0, 0.5, 0.0), Direction.UP, pos, false)))
				}
				check(level.getBlockEntity(station) is StationBlockEntity) { "no station laid" }
			}
			waitTicks(40)
			onServer { server ->
				val level = server.overworld()
				val entity = level.getBlockEntity(station) as StationBlockEntity
				val target = entity.edgePoint.globalPosition
				val way = entity.assemblyDirection
				middle = Vec3.atCenterOf(target).z + way.stepZ * 3.5
				for (carriage in 0..1) {
					val pos = target.relative(way, 1 + 5 * carriage)
					val track = AstronauticsBlocks.MAGLEV_TRACK.get()
					level.setBlock(pos.above(), track.getBogeyAnchor(level, pos, level.getBlockState(pos)), Block.UPDATE_ALL)
					for (side in -1..1) level.setBlock(pos.above(2).relative(way, side), AllBlocks.RAILWAY_CASING.defaultState, Block.UPDATE_ALL)
					level.setBlock(pos.above(3), AllBlocks.TRAIN_CONTROLS.defaultState.setValue(BlockStateProperties.HORIZONTAL_FACING, way), Block.UPDATE_ALL)
					level.addFreshEntity(SuperGlueEntity(level, SuperGlueEntity.span(pos.above().relative(way, -1), pos.above(3).relative(way, 1))))
				}
			}
			waitTicks(5)
			onServer { server ->
				val entity = server.overworld().getBlockEntity(station) as StationBlockEntity
				check(entity.enterAssemblyMode(null)) { "the station can't assemble" }
				entity.assemble(UUID.randomUUID())
				check(entity.station?.presentTrain?.carriages?.size == 2 || Create.RAILWAYS.trains.values.any { it.carriages.size == 2 }) { "no train of two: ${entity.persistentData}" }
			}
			waitTicks(60)
			settle()
			for ((name, at) in listOf("side" to "-3.0 -58.8 $middle -90 12", "over" to "-0.5 -57.2 ${middle - 2.5} -45 38", "under" to "0.6 -59.6 $middle -90 15")) {
				command("tp @p $at")
				waitTicks(40)
				takeScreenshot("maglev_train_$name")
			}
		}
	}

	private companion object {
		/** The flat world's floor. */
		const val FLOOR = -61

		/** How far east the Krasnikov track's laid out the same. */
		const val KRASNIKOV = 40
	}
}
