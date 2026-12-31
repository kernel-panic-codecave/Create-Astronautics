package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.client.flight.FlightMeshes
import net.kernelpanicsoft.astronautics.client.flight.GyroscopeLook
import net.kernelpanicsoft.astronautics.client.flight.SheetTile
import net.kernelpanicsoft.astronautics.client.flight.SolidParts
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.FlightPartBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.MultiblockMain
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.abs
import kotlin.math.max

/**
 * Flight parts styled as Create's casings, joined as those are (JoinedStyle): a reaction wheel in a wall of brass casing, and out of it again; two side by side with nothing
 * round them; a large thruster in a wall of andesite casing, and one alone in inconel's; and a wheel in a ship's wall. A picture each.
 */
@Suppress("unused")
class JoinedStyleClientTest {
	@ClientGameTest
	fun ClientGameTestContext.stylesJoin() {
		if (!ClientTestInput.selected("stylesJoin")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000", "gamemode spectator @p")) command(setup)
			val brass = AllBlocks.BRASS_CASING.get().defaultBlockState()
			val andesite = AllBlocks.ANDESITE_CASING.get().defaultBlockState()
			val wheel = AstronauticsBlocks.GYROSCOPE.get().defaultBlockState()
			val inWall = BlockPos(0, -58, 0)
			val pair = listOf(BlockPos(6, -59, 0), BlockPos(7, -59, 0))
			val thruster = BlockPos(14, -57, 0)
			val alone = BlockPos(23, -57, 0)
			val ship = BlockPos(31, -58, 0)
			onServer { server ->
				val level = server.overworld()
				fun style(at: BlockPos, material: BlockState) = (level.getBlockEntity(at) as FlightPartBlockEntity).style(material)
				fun wall(level: ServerLevel, middle: BlockPos, reach: Int, hole: Int, material: BlockState): List<BlockPos> {
					val blocks = (-reach..reach).flatMap { x -> (-reach..reach).map { y -> middle.offset(x, y, 0) } }.filter { max(abs(it.x - middle.x), abs(it.y - middle.y)) > hole }
					for (at in blocks) level.setBlock(at, material, Block.UPDATE_ALL)
					return blocks
				}
				wall(level, inWall, 1, 0, brass)
				level.setBlock(inWall, wheel, Block.UPDATE_ALL)
				for (at in pair) { level.setBlock(at, wheel, Block.UPDATE_ALL); style(at, brass) }
				for ((at, material) in listOf(thruster to andesite, alone to AstronauticsBlocks.INCONEL_CASING.get().defaultBlockState())) {
					val state = AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER.get().defaultBlockState().setValue(DirectionalBlock.FACING, Direction.SOUTH)
					level.setBlock(at, state, Block.UPDATE_ALL)
					(state.block as MultiblockMain).build(level, at, state)
					style(at, material)
				}
				// (Its casing's the block of it away from its nozzle.)
				wall(level, thruster.north(), 2, 1, andesite)
				val blocks = wall(level, ship, 1, 0, brass) + ship
				level.setBlock(ship, wheel, Block.UPDATE_ALL)
				style(ship, brass)
				SubLevelAssemblyHelper.assembleBlocks(level, ship, blocks, BoundingBox3i(ship.offset(-1, -1, 0), ship.offset(1, 1, 0)))
			}
			fun look(name: String, at: BlockPos, from: Double, way: Int = 1) {
				command("tp @p ${at.x + 0.5 + from * 0.35} ${at.y + 0.5 + from * 0.25 - 1.62} ${at.z + 0.5 + way * from} ${if (way > 0) 160.7 else 19.3} 13.3")
				waitTicks(20)
				takeScreenshot("joined_$name")
			}
			/** The tiles the wheel at [at] has over its south face, and whether the block over it takes it for brass casing. */
			fun joined(at: BlockPos): Pair<Set<SheetTile>, Boolean> = computeOnClient { minecraft ->
				val level = minecraft.level!!
				val entity = level.getBlockEntity(at) as GyroscopeBlockEntity
				val part = GyroscopeLook.parts(entity).first { it.styleable }
				val tiles = SolidParts.skin(entity, GyroscopeLook, part).tiles
				val south = Direction.SOUTH.step()
				val front = FlightMeshes.meshes.getValue(part.mesh).quads.withIndex().filter { (_, quad) -> quad.normal.dot(south) > 0.99f && quad.corners.all { it.z > 0.49f } }
				front.mapNotNullTo(HashSet()) { tiles?.get(it.index) } to (entity.blockState.getAppearance(level, at, Direction.SOUTH, brass, at.above()).block === brass.block)
			}
			waitTicks(40)
			settle()
			check(joined(inWall) == Pair(setOf(SheetTile(0, 0)), false)) { "a wheel not styled is joined: ${joined(inWall)}" }
			look("wall_before", inWall, 4.0)
			onServer { server -> (server.overworld().getBlockEntity(inWall) as FlightPartBlockEntity).style(brass) }
			waitTicks(30)
			look("wall", inWall, 4.0)
			val (tiles, taken) = joined(inWall)
			check(tiles == setOf(SheetTile(6, 6)) && taken) { "a wheel in a wall of its casing has tiles $tiles, and is taken for casing: $taken" }
			val (two, _) = joined(pair[0])
			check(two == setOf(SheetTile(0, 2))) { "two wheels side by side: the first has tiles $two" }
			look("pair", pair[0], 3.0)
			look("thruster", thruster, 6.5)
			look("thruster_back", thruster, 6.5, -1)
			look("alone", alone, 5.5)
			look("alone_back", alone, 5.5, -1)
			look("ship", ship, 4.0)
			onServer { server -> server.overworld().setBlock(inWall.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL) }
			waitTicks(30)
			look("wall_gap", inWall, 4.0)
			check(joined(inWall).first.none { it == SheetTile(6, 6) }) { "a wheel with a gap beside it's still joined all round" }
		}
	}
}
