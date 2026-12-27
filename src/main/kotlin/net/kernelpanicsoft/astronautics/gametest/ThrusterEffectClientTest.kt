package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlock
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import java.nio.file.Path

/**
 * Thrusters' Flare effects (ThrusterRenderer): every small and large kind firing upwards in a row, by day and by night,
 * cold and hot (their nozzles glowing after a while at full throttle), each a screenshot; they drew something bright.
 */
@Suppress("unused")
class ThrusterEffectClientTest {
	@ClientGameTest
	fun ClientGameTestContext.thrusterEffects() {
		if (!ClientTestInput.selected("thrusterEffects")) return
		withTestWorld {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set noon",
				"gamemode spectator @p", "tp @p 9.5 -55.5 -6.5 0 4")) command(setup)
			val kinds = listOf(AstronauticsBlocks.ION_THRUSTER, AstronauticsBlocks.HYDROGEN_THRUSTER, AstronauticsBlocks.ATMOSPHERIC_THRUSTER,
				AstronauticsBlocks.LARGE_ION_THRUSTER, AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER, AstronauticsBlocks.LARGE_ATMOSPHERIC_THRUSTER)
			val placed = ArrayList<BlockPos>()
			onServer { server ->
				val level = server.overworld()
				for ((i, kind) in kinds.withIndex()) {
					val block = kind.get()
					val large = i >= 3
					val pos = BlockPos(3 + (i % 3) * 6, if (large) -58 else -59, if (large) 6 else 0)
					val state = block.defaultBlockState().setValue(DirectionalBlock.FACING, Direction.UP)
					level.setBlock(pos, state, Block.UPDATE_ALL)
					(block as ThrusterBlock).build(level, pos, state)
					placed += pos
				}
			}
			waitTicks(40)
			settle()
			val offShot = takeScreenshot("thrusters_off")
			// (Its far ground its own concrete too, and never over it: no grass in it anywhere.)
			val green = fraction(offShot) { r, g, b -> g > 1.4 * r && g > 1.4 * b }
			check(green < 0.001) { "far ground that isn't the world's own: $green of the picture green" }
			fun fire(value: Double) = onServer { server ->
				for (pos in placed) (server.overworld().getBlockEntity(pos) as? ThrusterBlockEntity)?.fire(value)
			}
			fire(1.0)
			waitTicks(10)
			val coldShot = takeScreenshot("thrusters_cold")
			waitTicks(200)
			val hotShot = takeScreenshot("thrusters_hot")
			command("time set midnight")
			waitTicks(20)
			val nightShot = takeScreenshot("thrusters_night")
			fire(0.4)
			waitTicks(40)
			takeScreenshot("thrusters_night_low")
			val bright = { shot: Path -> fraction(shot) { r, g, b -> maxOf(r, g, b) > 200 && r + g + b > 450 } }
			val glowing = { shot: Path -> fraction(shot) { r, g, b -> r > 150 && g < 140 && b < 90 } }
			val night = bright(nightShot)
			CreateAstronautics.LOGGER.info("Thruster effects: bright fraction cold {}, hot {}, night {}; glowing hot {}", "%.4f".format(bright(coldShot)),
				"%.4f".format(bright(hotShot)), "%.4f".format(night), "%.4f".format(glowing(hotShot)))
			check(night > 0.002) { "no flames at night ($night)" }
		}
	}
}
