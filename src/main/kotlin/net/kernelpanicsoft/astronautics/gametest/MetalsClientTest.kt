package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks

/** Inconel and its metals, by eye: the casing's faces joined round a hole and a corner, the blocks beside Create's, the ore in its stone, the items on a wall. */
@Suppress("unused")
class MetalsClientTest {
	@ClientGameTest
	fun ClientGameTestContext.metals() {
		if (!ClientTestInput.selected("metals")) return
		withTestWorld {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000", "gamemode spectator @p")) command(setup)
			onServer { server ->
				val level = server.overworld()
				fun set(x: Int, y: Int, z: Int, block: Block) = level.setBlock(BlockPos(x, y - 60, z), block.defaultBlockState(), Block.UPDATE_ALL)
				// (A wall of casing with a window and a notch, a step out of it.)
				for (x in 0..4) for (y in 0..4) if (!(x == 2 && y == 2) && !(x == 4 && y == 4)) set(x, y, 8, AstronauticsBlocks.INCONEL_CASING.get())
				set(0, 0, 7, AstronauticsBlocks.INCONEL_CASING.get())
				val row = listOf(AllBlocks.BRASS_BLOCK.get(), AstronauticsBlocks.INCONEL_BLOCK.get(), AstronauticsBlocks.NICKEL_BLOCK.get(), AstronauticsBlocks.CHROMIUM_BLOCK.get(), AstronauticsBlocks.RAW_NICKEL_BLOCK.get(), Blocks.IRON_BLOCK)
				row.forEachIndexed { i, block -> set(6 + i, 0, 7, block); set(6 + i, 1, 8, block); set(6 + i, 0, 8, block) }
				for (x in 0..3) for (y in 0..3) {
					set(13 + x, y, 8, if (x in 1..2 && y in 1..2) AstronauticsBlocks.NICKEL_ORE.get() else Blocks.STONE)
					set(18 + x, y, 8, if (x in 1..2 && y in 1..2) AstronauticsBlocks.DEEPSLATE_NICKEL_ORE.get() else Blocks.DEEPSLATE)
				}
				// (Another section's, of the game's own ore: drawn when nickel's is, or the drawing's late and not nickel's fault.)
				for (x in 0..3) for (y in 0..3) set(34 + x, y, 8, if (x in 1..2 && y in 1..2) Blocks.DEEPSLATE_IRON_ORE else Blocks.DEEPSLATE)
				val items = AstronauticsBlocks.METAL_ITEMS.filter { it.id.path.let { id -> !id.endsWith("block") && !id.endsWith("ore") } }
				items.forEachIndexed { i, item ->
					val x = 6 + i % 6; val y = 3 + i / 6
					set(x, y, 8, Blocks.SMOOTH_STONE)
					level.addFreshEntity(ItemFrame(level, BlockPos(x, y - 60, 7), Direction.NORTH).apply { setItem(ItemStack(item.get()), false); isInvisible = true })
				}
			}
			for ((name, at) in listOf("metals_casing" to "2.5 -58.5 2.6 0 12", "metals_blocks" to "9.0 -57.4 3.6 0 14", "metals_ore" to "17.5 -58.8 3.4 0 8", "metals_ore_game" to "36.0 -58.8 3.4 0 8", "metals_ore_later" to "17.5 -58.8 3.4 0 8")) {
				command("tp @p $at")
				waitTicks(if (name == "metals_ore_later") 300 else 30)
				settle()
				takeScreenshot(name)
			}
		}
	}
}
