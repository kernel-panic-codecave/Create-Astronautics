package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.client.flight.AntigravityLook
import net.kernelpanicsoft.astronautics.client.flight.FlightEffects
import net.kernelpanicsoft.astronautics.client.flight.FlightMeshes
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.AntigravityDriveBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.MultiblockMain
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipPanels
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.state.BlockState
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The antigravity drives' looks (AntigravityLook): standing, hung from a ceiling and on its side, on their motors; the compact one; still, turned and carrying all
 * they can, by day and by night; and on a ship held up by one. All a picture each.
 */
@Suppress("unused")
class AntigravityClientTest {
	@ClientGameTest
	fun ClientGameTestContext.antigravity() {
		if (!ClientTestInput.selected("antigravity")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000", "gamemode spectator @p")) command(setup)
			val standing = BlockPos(0, -58, 0)
			val hung = BlockPos(8, -56, 0)
			val aside = BlockPos(16, -57, 0)
			val compact = BlockPos(-7, -58, 0)
			val still = BlockPos(-14, -59, 0)
			val ups = mapOf(standing to Direction.UP, hung to Direction.DOWN, aside to Direction.EAST, compact to Direction.UP)
			fun motor(level: ServerLevel, at: BlockPos, way: Direction, speed: Int) {
				level.setBlock(at, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, way), Block.UPDATE_ALL)
				(level.getBlockEntity(at) as SmartBlockEntity).getBehaviour(ScrollValueBehaviour.TYPE)!!.setValue(speed)
			}
			fun full(level: ServerLevel, at: BlockPos, up: Direction): BlockState {
				val state = AstronauticsBlocks.ANTIGRAVITY_DRIVE.get().defaultBlockState().setValue(DirectionalKineticBlock.FACING, up)
				level.setBlock(at, state, Block.UPDATE_ALL)
				(state.block as MultiblockMain).build(level, at, state)
				return state
			}
			val ship = BlockPos(0, -50, -30)
			onServer { server ->
				val level = server.overworld()
				for ((at, up) in ups) motor(level, at.relative(up.opposite), up, 32)
				full(level, standing, Direction.UP); full(level, hung, Direction.DOWN); full(level, aside, Direction.EAST); full(level, still, Direction.UP)
				level.setBlock(compact, AstronauticsBlocks.COMPACT_ANTIGRAVITY_DRIVE.get().defaultBlockState(), Block.UPDATE_ALL)
				level.setBlock(still.offset(-4, 0, 0), AstronauticsBlocks.COMPACT_ANTIGRAVITY_DRIVE.get().defaultBlockState().setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X), Block.UPDATE_ALL)
				// (A slab of stone with its drive in the middle, its motor under that, and a panel in front.)
				val blocks = ArrayList<BlockPos>()
				for (x in -2..2) for (z in -3..3) ship.offset(x, 0, z).let { if (x != 0 || z != 0) { level.setBlock(it, Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL); blocks += it } }
				motor(level, ship, Direction.UP, 256); blocks += ship
				val state = full(level, ship.above(), Direction.UP)
				blocks += ship.above(); blocks += (state.block as MultiblockMain).spaces(ship.above(), state)
				ship.offset(0, 1, -3).let { level.setBlock(it, AstronauticsBlocks.CONTROL_PANEL.get().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH), Block.UPDATE_ALL); blocks += it }
				SubLevelAssemblyHelper.assembleBlocks(level, ship, blocks, BoundingBox3i(ship.offset(-2, 0, -3), ship.offset(2, 2, 3)))
			}
			// (Its panel's known once it's ticked.)
			waitTicks(5)
			onServer { server ->
				val level = server.overworld()
				val panel = Flight.loaded(level).firstOrNull { level.getBlockEntity(it) is ControlPanelBlockEntity && PilotInput.shipAt(level, it) != null }
				checkNotNull(panel) { "the ship has no panel" }
				ShipPanels.set(level, panel, ControlChannels.ANTIGRAVITY.get(), 1f)
			}
			for ((i, id) in listOf("antigravity_drive", "compact_antigravity_drive").withIndex()) command("summon item_display ${10 + i * 1.2} -58.5 40.5 {item:{id:\"astronautics:$id\",count:1},item_display:\"gui\",billboard:\"center\"}")
			fun degrees(radians: Double) = radians * 180.0 / PI
			/** Looks at [at] from [x], [y], [z] off it. */
			fun look(name: String, at: Vector3d, x: Double, y: Double, z: Double) {
				command("tp @p ${at.x + x} ${at.y + y - 1.62} ${at.z + z} ${degrees(atan2(x, -z))} ${degrees(atan2(y, hypot(x, z)))}")
				waitTicks(15)
				takeScreenshot("antigravity_$name")
			}
			/** The middle of the drive at [pos], [out] of its main block's middle the way it's up. */
			fun middle(pos: BlockPos, out: Double = 0.5) = (ups[pos] ?: Direction.UP).let { Vector3d(pos.x + 0.5 + out * it.stepX, pos.y + 0.5 + out * it.stepY, pos.z + 0.5 + out * it.stepZ) }
			fun carry(share: Double) = onServer { server -> for (at in ups.keys) (server.overworld().getBlockEntity(at) as AntigravityDriveBlockEntity).carry(share) }
			waitTicks(40)
			settle()
			computeOnClient { minecraft ->
				val level = minecraft.level!!
				for ((at, _) in ups) (level.getBlockEntity(at) as AntigravityDriveBlockEntity).let { drive ->
					check(drive.speed != 0f) { "the drive at $at isn't turned" }
					val parts = AntigravityLook.parts(drive)
					check(parts.any { it.mesh.path.endsWith("wheel/stone") } && parts.any { it.mesh.path.endsWith("wheel/shaft") } && parts.count { it.lit != null } == 2 && parts.all { it.mesh in FlightMeshes.meshes }) { "a drive's drawn of ${parts.map { it.mesh.path }}" }
				}
			}
			look("still", middle(still), 2.6, 1.8, 4.4)
			look("compact_still", middle(still.offset(-4, 0, 0), 0.0), 0.8, 0.7, 1.6)
			look("turned", middle(standing), 2.6, 1.8, 4.4)
			carry(1.0)
			waitTicks(50)
			look("carrying", middle(standing), 2.6, 1.8, 4.4)
			look("carrying_low", middle(standing), 1.0, 0.1, 4.6)
			look("hung", middle(hung), 2.6, -0.8, 4.4)
			look("aside", middle(aside), 1.6, 1.8, 4.6)
			look("compact", middle(compact, 0.0), 0.9, 0.7, 1.6)
			look("items", Vector3d(10.6, -58.5, 40.5), 0.0, 0.3, 2.0)
			val (height, effort) = computeOnClient { minecraft ->
				val level = minecraft.level!!
				val drive = Flight.loaded(level).firstNotNullOf { at -> (level.getBlockEntity(at) as? AntigravityDriveBlockEntity)?.takeIf { PilotInput.shipAt(level, at) != null } }
				drive.blockPos.y to (drive.effort to FlightEffects.of(drive, AntigravityLook).getValue("effort"))
			}
			check(effort.first > 0f && effort.second > 0f) { "the ship's drive (at $height) carries it by $effort" }
			look("ship", Vector3d(0.5, -48.5, -29.5), 4.5, 1.5, 7.0)
			command("time set midnight")
			waitTicks(30)
			look("night", middle(standing), 2.6, 1.8, 4.4)
			look("ship_night", Vector3d(0.5, -48.5, -29.5), 4.5, 1.5, 7.0)
		}
	}
}
