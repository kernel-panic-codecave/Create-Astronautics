package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.content.trains.track.TrackBlock
import com.simibubi.create.content.trains.track.TrackBlockEntity
import com.simibubi.create.content.trains.track.TrackShape
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** Maglev as it's drawn: its track, straight and in a curve, and its bogeys. Under a shader pack too, if there's one. */
@Suppress("unused")
class MaglevClientTest {
	@ClientGameTest
	fun ClientGameTestContext.maglevParts() {
		if (!ClientTestInput.selected("maglevParts")) return
		withTestWorld {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set noon",
				"gamemode spectator @p", "tp @p 0.5 -55.5 -3.5 -25 32")) command(setup)
			onServer { server ->
				val level = server.overworld()
				val track = AstronauticsBlocks.MAGLEV_TRACK.get()
				val along = track.defaultBlockState().setValue(TrackBlock.SHAPE, TrackShape.ZO)
				// (A straight with two bogeys on it, and beside it one that turns off.)
				for (z in 0..12) level.setBlock(BlockPos(2, FLOOR + 1, z), along, Block.UPDATE_ALL)
				for (z in listOf(3, 7)) level.setBlock(BlockPos(2, FLOOR + 2, z), track.getBogeyAnchor(level, BlockPos(2, FLOOR + 1, z), along), Block.UPDATE_ALL)
				val start = BlockPos(6, FLOOR + 1, 2)
				level.setBlock(start, along, Block.UPDATE_ALL)
				// (Laid as a player lays one: its start, then the ground where it ends.)
				val player = FakePlayerFactory.getMinecraft(level)
				val stack = ItemStack(AstronauticsBlocks.MAGLEV_TRACK_ITEM.get(), 64)
				player.setItemInHand(InteractionHand.MAIN_HAND, stack)
				for ((pos, yaw) in listOf(start to 0f, BlockPos(14, FLOOR, 10) to -90f)) {
					player.moveTo(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5, yaw, 30f)
					stack.useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(Vec3.atCenterOf(pos).add(0.0, 0.5, 0.0), Direction.UP, pos, false)))
				}
				check((level.getBlockEntity(start) as? TrackBlockEntity)?.connections?.isNotEmpty() == true) { "no curve laid" }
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
		}
	}

	private companion object {
		/** The flat world's floor. */
		const val FLOOR = -61
	}
}
