package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.FarShipView
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.fml.ModList
import org.joml.Vector3d

/** A ship seen from farther and farther off (FarShipView): itself near, from voxels past where Sable sends it, coarser as it's farther. */
@Suppress("unused")
class FarShipClientTest {
	@ClientGameTest
	fun ClientGameTestContext.farShips() {
		if (!ClientTestInput.selected("farShips")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val pack = ModList.get().isLoaded("iris")
			val name = if (pack) "pack_farship" else "farship"
			if (pack) { PackSeen.reload(); waitTicks(60) }
			val earth = computeOnClient {
				val galaxy = GalaxyWorld.client!!
				SystemDimensions.play(galaxy.system(galaxy.home)).bodies.single { it.body?.overworld == true }.path
			}
			command("execute as @p at @p run astronautics planet orbit $earth")
			for (i in 0 until 40) {
				if (computeOnClient { it.level?.dimension()?.let(LocalFrames::clientFrame) != null }) break
				waitTicks(5)
			}
			waitTicks(40)
			var where = ""
			onServer { server ->
				val level = server.playerList.players.first().serverLevel()
				where = level.dimension().location().toString()
				check(LocalFrames.idOf(level.dimension()) != null) { "not in a frame: $where" }
				for (x in -3..3) for (z in -2..2) level.setChunkForced(x, z, true)
				val blocks = ArrayList<BlockPos>()
				fun put(x: Int, y: Int, z: Int, state: BlockState) = BlockPos(x, y, z).let { if (it !in blocks) blocks += it; level.setBlock(it, state, 2) }
				// (A hull open at one end, glass over its middle, an arch under it and a mast a block thick on top.)
				for (x in -20..20) for (y in 0..8) for (z in -5..5) {
					if (y != 0 && y != 8 && z != -5 && z != 5 && x != -20) continue
					put(x, y, z, (if (y == 8 && x in -8..8 && z in -3..3) Blocks.GLASS else if (y == 4) Blocks.ORANGE_CONCRETE else Blocks.WHITE_CONCRETE).defaultBlockState())
				}
				for (y in 9..20) put(-14, y, 0, Blocks.IRON_BLOCK.defaultBlockState())
				for (y in -8..-1) for (x in intArrayOf(-12, 12)) for (z in -2..2) put(x, y, z, Blocks.BLUE_CONCRETE.defaultBlockState())
				for (x in -12..12) for (z in -2..2) put(x, -9, z, Blocks.BLUE_CONCRETE.defaultBlockState())
				SubLevelAssemblyHelper.assembleBlocks(level, BlockPos(0, 0, 0), blocks,
					BoundingBox3i(BlockPos(-20, -9, -5), BlockPos(20, 20, 5)))
			}
			val problems = ArrayList<String>()
			for (distance in (System.getProperty("astronautics.farship")?.split(',')?.map(String::toInt) ?: listOf(60, 280, 330, 340, 700, 1500, 3000))) {
				// (From its open end, a little under it.)
				val k = distance / 60.0
				// (Round where it is: the frame's recentred as you go off from it.)
				var ship = Vector3d()
				onServer { server -> ship = Vector3d(LocalFrames.ships(server.playerList.players.first().serverLevel()).single().logicalPose().position()) }
				command("execute in $where run tp @p ${ship.x + 48 * k} ${ship.y - 14 * k} ${ship.z + 33 * k} facing ${ship.x} ${ship.y} ${ship.z}")
				waitTicks(160)
				takeScreenshot("${name}_${distance.toString().padStart(4, '0')}")
				val (level, itself) = computeOnClient { mc -> FarShipView.seen.values.firstOrNull() to SubLevelContainer.getContainer(mc.level!!)!!.allSubLevels.count { !it.isRemoved } }
				CreateAstronautics.LOGGER.info("Far ship from {}: {} itself here, voxels at level {}", distance, itself, level)
				if (distance < 300 && level != null) problems += "drawn from voxels from $distance blocks, though it's here"
				if (distance > 330 && level == null) problems += "not drawn from $distance blocks"
			}
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}
}
