package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.FarShipView
import net.kernelpanicsoft.astronautics.client.space.ShipLods
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.fml.ModList
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.UUID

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
				val (level, itself) = computeOnClient { mc -> ShipLods.seen(mc.level!!).values.firstOrNull() to SubLevelContainer.getContainer(mc.level!!)!!.allSubLevels.count { !it.isRemoved } }
				CreateAstronautics.LOGGER.info("Far ship from {}: {} itself here, voxels at level {}", distance, itself, level)
				if (distance < 300 && level != null) problems += "drawn from voxels from $distance blocks, though it's here"
				if (distance > 330 && level == null) problems += "not drawn from $distance blocks"
			}
			// (Turned, built on and set going, from 700 blocks off: the copy as the ship itself is.)
			lateinit var id: UUID
			fun beside(k: Double) {
				var at = Vector3d()
				onServer { server -> at = Vector3d(LocalFrames.ships(server.playerList.players.first().serverLevel()).single().logicalPose().position()) }
				command("execute in $where run tp @p ${at.x + 48 * k} ${at.y - 14 * k} ${at.z + 33 * k} facing ${at.x} ${at.y} ${at.z}")
				waitTicks(160)
			}
			beside(700 / 60.0)
			onServer { server ->
				val level = server.playerList.players.first().serverLevel()
				val ship = LocalFrames.ships(level).single()
				id = ship.uniqueId
				val middle = ship.plot.centerBlock
				for (x in -6..6) for (y in 0..12) level.setBlock(middle.offset(x, y, 6), Blocks.RED_CONCRETE.defaultBlockState(), 2)
				(SubLevelContainer.getContainer(level) as ServerSubLevelContainer).physicsSystem().pipeline
					.teleport(ship, Vector3d(ship.logicalPose().position()), Quaterniond().rotateXYZ(0.5, 0.7, 0.4))
			}
			waitTicks(100)
			beside(700 / 60.0)
			takeScreenshot("${name}_turned_0700")
			onServer { server -> RigidBodyHandle.of(LocalFrames.ships(server.playerList.players.first().serverLevel()).single())!!.addLinearAndAngularVelocity(Vector3d(0.0, 20.0, 0.0), Vector3d()) }
			waitTicks(20)
			// (By the clock, not the ticks: a frame's never just a tick after another. In blocks a second.)
			val steps = ArrayList<Double>()
			var then = System.nanoTime()
			val began = then
			var last = computeOnClient { Vector3d(FarShipView.place(id)!!.first) }
			val first = last
			repeat(40) { waitTicks(1); val now = computeOnClient { Vector3d(FarShipView.place(id)!!.first) }; val at = System.nanoTime(); steps += (now.y - last.y) / ((at - then) / 1e9); then = at; last = now }
			val gone = (last.y - first.y) / ((then - began) / 1e9)
			CreateAstronautics.LOGGER.info("Far ship going: {} blocks a second, tick by tick {}", gone, steps.map { it.toInt() })
			if (steps.min() < 0.0) problems += "a far ship goes back and forth: $steps"
			if (gone !in 14.0..26.0) problems += "a far ship at 20 blocks a second goes $gone"
			onServer { server -> RigidBodyHandle.of(LocalFrames.ships(server.playerList.players.first().serverLevel()).single())!!.addLinearAndAngularVelocity(Vector3d(0.0, -20.0, 0.0), Vector3d()) }
			beside(1.0)
			takeScreenshot("${name}_turned_0060")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}
}
