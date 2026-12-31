package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.flight.FlightMeshes
import net.kernelpanicsoft.astronautics.client.flight.ThrusterLook
import net.kernelpanicsoft.astronautics.client.flight.WarpLook
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.ImpulseEngineBlock
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The impulse engine's and the warp drives' looks (ImpulseDeck, WarpLook): a deck of three and one alone, still and at full throttle, by day and by night;
 * drives of one to four tiers, one lying down, the compact one, idle and running; both aboard a ship; their items. All a picture each.
 */
@Suppress("unused")
class DrivesClientTest {
	@ClientGameTest
	fun ClientGameTestContext.drives() {
		if (!ClientTestInput.selected("drives")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000", "gamemode spectator @p")) command(setup)
			val deck = (0..2).map { BlockPos(it, -59, 0) }
			val alone = BlockPos(6, -59, 0)
			val compact = BlockPos(10, -59, 0)
			// (Each on the ground on its lowest tier, well apart.)
			val cores = (1..WarpDrive.TIERS).map { BlockPos(intArrayOf(0, 12, 26, 44)[it - 1], -60 + it, -30) }
			val lying = BlockPos(-14, -57, -30)
			val bare = BlockPos(-22, -59, -30)
			fun engine(facing: Direction, along: Direction.Axis) = ImpulseEngineBlock.laid(AstronauticsBlocks.IMPULSE_ENGINE.get().defaultBlockState().setValue(ImpulseEngineBlock.FACING, facing), along)
			val core = AstronauticsBlocks.WARP_CORE.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH)
			val coil = AstronauticsBlocks.WARP_COIL.get().defaultBlockState()
			onServer { server ->
				val level = server.overworld()
				for (pos in deck) level.setBlock(pos, engine(Direction.SOUTH, Direction.Axis.X), Block.UPDATE_ALL)
				level.setBlock(alone, engine(Direction.SOUTH, Direction.Axis.X), Block.UPDATE_ALL)
				level.setBlock(compact, AstronauticsBlocks.COMPACT_WARP_DRIVE.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.SOUTH), Block.UPDATE_ALL)
				for ((i, at) in cores.withIndex()) {
					level.setBlock(at, core, Block.UPDATE_ALL)
					for (pos in WarpDrive.coils(at, Direction.Axis.Y, i + 1)) level.setBlock(pos, coil, Block.UPDATE_ALL)
				}
				level.setBlock(lying, core, Block.UPDATE_ALL)
				for (pos in WarpDrive.coils(lying, Direction.Axis.X, 2)) level.setBlock(pos, coil, Block.UPDATE_ALL)
				level.setBlock(bare, core, Block.UPDATE_ALL)
				for (x in 0..1) level.setBlock(bare.offset(2 + x, 0, 0), coil, Block.UPDATE_ALL)
				// (A ship: a slab of stone, a deck at its back and a drive of a tier on it.)
				val blocks = ArrayList<BlockPos>()
				fun ship(pos: BlockPos, state: BlockState) { level.setBlock(pos, state, Block.UPDATE_ALL); blocks += pos }
				val at = BlockPos(30, -56, 6)
				for (x in -2..2) for (z in -3..3) ship(at.offset(x, -2, z), Blocks.SMOOTH_STONE.defaultBlockState())
				for (x in -1..1) ship(at.offset(x, -1, 3), engine(Direction.SOUTH, Direction.Axis.X))
				ship(at, core.setValue(BlockStateProperties.FACING, Direction.NORTH))
				for (pos in WarpDrive.coils(at, Direction.Axis.Y, 1)) ship(pos, coil)
				SubLevelAssemblyHelper.assembleBlocks(level, at, blocks, BoundingBox3i(at.offset(-2, -2, -3), at.offset(2, 1, 3)))
			}
			for ((i, id) in listOf("impulse_engine", "warp_core", "warp_coil", "compact_warp_drive").withIndex()) command("summon item_display ${10 + i * 1.2} -58.5 40.5 {item:{id:\"astronautics:$id\",count:1},item_display:\"gui\",billboard:\"center\"}")
			fun degrees(radians: Double) = radians * 180.0 / PI
			/** Looks at [at] from [x], [y], [z] off it. */
			fun look(name: String, at: Vector3d, x: Double, y: Double, z: Double) {
				command("tp @p ${at.x + x} ${at.y + y - 1.62} ${at.z + z} ${degrees(atan2(x, -z))} ${degrees(atan2(y, hypot(x, z)))}")
				waitTicks(15)
				takeScreenshot("drives_$name")
			}
			fun middle(pos: BlockPos) = Vector3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
			waitTicks(40)
			settle()
			computeOnClient { minecraft ->
				val level = minecraft.level!!
				val drive = level.getBlockEntity(cores[3]) as WarpCoreBlockEntity
				check(drive.tier == WarpDrive.TIERS) { "a drive of four tiers is of ${drive.tier}" }
				check((level.getBlockEntity(lying) as WarpCoreBlockEntity).let { it.tier == 2 && it.axis == Direction.Axis.X }) { "a drive lying down isn't built" }
				check((1..WarpDrive.TIERS).all { n -> WarpLook.parts(drive).any { it.mesh.path == "warp_tier_$n/casing" } } && WarpLook.parts(drive).count { it.lit != null } > 30) { "a drive's drawn of ${WarpLook.parts(drive).map { it.mesh.path }.distinct()}" }
				val parts = ThrusterLook.parts(level.getBlockEntity(deck[1]) as ThrusterBlockEntity)
				check(parts.all { it.mesh in FlightMeshes.meshes } && parts.any { it.mesh.path.startsWith("impulse_deck_join") } && parts.none { it.mesh.path.startsWith("impulse_deck_end") }) { "a deck's middle's drawn of ${parts.map { it.mesh.path }}" }
			}
			fun fire(value: Double) = onServer { server -> for (pos in deck + alone) (server.overworld().getBlockEntity(pos) as ThrusterBlockEntity).fire(value, 0) }
			fun run(on: Boolean) = onServer { server ->
				for (pos in listOf(compact, lying) + cores) {
					(server.overworld().getBlockEntity(pos) as WarpCoreBlockEntity).setting.setValue(90)
					// (By a lever's worth under it, or behind.)
					server.overworld().setBlock(pos.north(), (if (on) Blocks.REDSTONE_BLOCK else Blocks.AIR).defaultBlockState(), Block.UPDATE_ALL)
				}
			}
			val back = middle(deck[1])
			look("deck_off", back, 2.0, 1.2, 2.6)
			fire(1.0)
			waitTicks(10)
			look("deck_on", back, 2.0, 1.2, 2.6)
			look("deck_top", back, 1.2, 2.6, 0.9)
			look("deck_alone", middle(alone), -1.2, 0.8, 1.5)
			look("compact", middle(compact), 0.9, 0.6, 1.5)
			for ((i, at) in cores.withIndex()) (4.2 + 3.4 * i).let { look("tier_${i + 1}", middle(at), 0.62 * it, 0.45 * it, it) }
			look("lying", middle(lying), 3.5, 2.0, 5.5)
			look("bare", middle(bare).add(1.0, 0.0, 0.0), 0.6, 0.9, 2.6)
			run(true)
			waitTicks(60)
			look("compact_on", middle(compact), 0.9, 0.6, 1.5)
			look("tier_2_on", middle(cores[1]), 4.7, 3.4, 7.6)
			look("tier_4_on", middle(cores[3]), 8.9, 6.5, 14.4)
			look("front", middle(cores[1]), 0.4, 0.2, 1.8)
			look("ship", Vector3d(30.5, -56.0, 6.5), 4.5, 2.5, 6.0)
			look("items", Vector3d(11.8, -58.0, 40.5), 0.0, 0.3, 2.6)
			command("time set midnight")
			waitTicks(30)
			look("deck_night", back, 2.0, 1.2, 2.6)
			look("tier_4_night", middle(cores[3]), 8.9, 6.5, 14.4)
			look("all_night", Vector3d(20.0, -57.0, -30.0), -4.0, 12.0, 30.0)
			CreateAstronautics.LOGGER.info("Drives: a four tier drive is {} faces", computeOnClient { minecraft ->
				WarpLook.parts(minecraft.level!!.getBlockEntity(cores[3]) as WarpCoreBlockEntity).sumOf { FlightMeshes.meshes.getValue(it.mesh).quads.size }
			})
		}
	}
}
