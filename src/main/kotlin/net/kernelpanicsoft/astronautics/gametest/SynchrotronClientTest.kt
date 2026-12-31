package net.kernelpanicsoft.astronautics.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.flight.AcceleratorLook
import net.kernelpanicsoft.astronautics.client.flight.FlightMeshes
import net.kernelpanicsoft.astronautics.client.flight.SynchrotronLook
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.synchrotron.Accelerator
import net.kernelpanicsoft.astronautics.content.synchrotron.AcceleratorChamberBlockEntity
import net.kernelpanicsoft.astronautics.content.synchrotron.Synchrotron
import net.kernelpanicsoft.astronautics.content.synchrotron.SynchrotronChamberBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/** The synchrotron's look (SynchrotronLook): where its ring's to be, shown as it's laid; rings of three sizes, still and running, by day and by night; its items. All a picture each. */
@Suppress("unused")
class SynchrotronClientTest {
	@ClientGameTest
	fun ClientGameTestContext.synchrotron() {
		if (!ClientTestInput.selected("synchrotron")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000", "gamemode creative @p")) command(setup)
			val small = BlockPos(0, -60, 0)
			val middling = BlockPos(20, -60, 0)
			val large = BlockPos(0, -60, -90)
			val bare = BlockPos(-20, -60, 0)
			fun degrees(radians: Double) = radians * 180.0 / PI
			/** Looks at [at] from [x], [y], [z] off it. */
			fun look(name: String?, at: Vector3d, x: Double, y: Double, z: Double) {
				command("tp @p ${at.x + x} ${at.y + y - 1.62} ${at.z + z} ${degrees(atan2(x, -z))} ${degrees(atan2(y, hypot(x, z)))}")
				waitTicks(15)
				name?.let { takeScreenshot("synchrotron_$it") }
			}
			fun middle(pos: BlockPos) = Vector3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
			fun ring(chamber: BlockPos, radius: Int, cavities: Int) = onServer { server ->
				val level = server.overworld()
				level.setBlock(chamber, AstronauticsBlocks.SYNCHROTRON_CHAMBER.get().defaultBlockState(), Block.UPDATE_ALL)
				if (radius > 0) Synchrotron.build(level, chamber, Direction.SOUTH, radius, cavities)
			}
			ring(small, 4, 1)
			ring(middling, 12, 3)
			ring(large, 40, 2)
			ring(bare, 0, 0)
			// (A player laying one: from the bare chamber, looking at the ground across from it.)
			command("item replace entity @p weapon.mainhand with astronautics:synchrotron_magnet 64")
			command("gamemode creative @p")
			look(null, middle(bare), 0.0, 1.2, -1.2)
			fun hand() = computeOnClient { mc -> mc.hitResult.let { hit -> if (hit is BlockHitResult && hit.type == HitResult.Type.BLOCK) mc.gameMode!!.useItemOn(mc.player!!, InteractionHand.MAIN_HAND, hit) } }
			hand()
			look("laying", Vector3d(bare.x + 0.5, -60.0, bare.z + 11.5), 0.6, 2.4, 2.4)
			hand()
			waitTicks(20)
			command("gamemode spectator @p")
			look("laid", Vector3d(bare.x + 0.5, -59.0, bare.z + 6.5), 9.0, 8.0, 9.0)
			computeOnClient { minecraft ->
				val level = minecraft.level!!
				val laid = level.getBlockEntity(bare) as SynchrotronChamberBlockEntity
				check(laid.radius in 5..6 && laid.fitted == 0) { "laid ${laid.radius} from its middle, its cavities ${laid.fitted}" }
				val parts = SynchrotronLook.parts(level.getBlockEntity(middling) as SynchrotronChamberBlockEntity)
				check(parts.all { it.mesh in FlightMeshes.meshes } && parts.count { it.mesh.path == "synch_cavity/metal" } == 3 && parts.count { it.mesh.path == "synch_magnet/coil" } == Synchrotron.pieces(12) - 4) { "a ring's drawn of ${parts.groupingBy { it.mesh.path }.eachCount()}" }
				CreateAstronautics.LOGGER.info("Synchrotron: 40 across from its middle, {} parts, {} faces", SynchrotronLook.parts(level.getBlockEntity(large) as SynchrotronChamberBlockEntity).let { all -> all.size }, SynchrotronLook.parts(level.getBlockEntity(large) as SynchrotronChamberBlockEntity).sumOf { FlightMeshes.meshes.getValue(it.mesh).quads.size })
			}
			look("small", Vector3d(0.5, -59.0, 4.5), 5.0, 5.5, 7.5)
			look("chamber", middle(small), -1.8, 1.1, -1.6)
			onServer { server ->
				val level = server.overworld()
				for (chamber in listOf(small, middling, large)) {
					val entity = level.getBlockEntity(chamber) as SynchrotronChamberBlockEntity
					entity.items.setStackInSlot(SynchrotronChamberBlockEntity.METAL, ItemStack(Items.IRON_BLOCK, 64))
					for (at in entity.cavities()) {
						level.setBlock(at.above(), AllBlocks.CREATIVE_MOTOR.defaultState.setValue(CreativeMotorBlock.FACING, Direction.DOWN), Block.UPDATE_ALL)
						(level.getBlockEntity(at.above()) as CreativeMotorBlockEntity).generatedSpeed.setValue(256)
					}
				}
			}
			waitTicks(440)
			look("chamber_on", middle(small), -1.8, 1.1, -1.6)
			look("cavity", middle(BlockPos(20, -60, 24)), 1.6, 1.4, 2.2)
			look("magnets", Vector3d(12.0, -59.5, 3.5), -2.6, 1.8, -2.0)
			look("middling", Vector3d(20.5, -59.0, 12.5), 12.0, 11.0, 17.0)
			look("large", Vector3d(0.5, -59.0, -50.0), 30.0, 26.0, 48.0)
			command("time set midnight")
			waitTicks(30)
			look("night", Vector3d(20.5, -59.0, 12.5), 12.0, 11.0, 17.0)
			look("night_inside", Vector3d(20.5, -59.0, 23.5), -4.0, 1.5, -9.0)
			command("time set 3000")
			for ((i, id) in listOf("synchrotron_chamber", "synchrotron_magnet", "synchrotron_cavity", "degenerate_matter").withIndex()) command("summon item_display ${10 + i * 1.2} -58.5 60.5 {item:{id:\"astronautics:$id\",count:1},item_display:\"gui\",billboard:\"center\"}")
			look("items", Vector3d(11.8, -58.0, 60.5), 0.0, 0.3, 2.6)
		}
	}

	/** The accelerator's look (AcceleratorLook): where its ring's to be, one laid with nothing to drive it, and one fed by a lesser one a synchrotron feeds, running; by day and by night. A picture each. */
	@ClientGameTest
	fun ClientGameTestContext.accelerator() {
		if (!ClientTestInput.selected("accelerator")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000", "gamemode creative @p")) command(setup)
			val wide = BlockPos(0, -60, 0)
			val lesser = BlockPos(30, -60, 40)
			val synchrotron = BlockPos(30, -60, 52)
			val bare = BlockPos(-40, -60, -40)
			fun degrees(radians: Double) = radians * 180.0 / PI
			fun look(name: String?, at: Vector3d, x: Double, y: Double, z: Double) {
				command("tp @p ${at.x + x} ${at.y + y - 1.62} ${at.z + z} ${degrees(atan2(x, -z))} ${degrees(atan2(y, hypot(x, z)))}")
				waitTicks(15)
				name?.let { takeScreenshot("accelerator_$it") }
			}
			fun middle(pos: BlockPos) = Vector3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)
			onServer { server ->
				val level = server.overworld()
				for (at in listOf(wide, lesser, bare)) level.setBlock(at, AstronauticsBlocks.ACCELERATOR_CHAMBER.get().defaultBlockState(), Block.UPDATE_ALL)
				level.setBlock(synchrotron, AstronauticsBlocks.SYNCHROTRON_CHAMBER.get().defaultBlockState(), Block.UPDATE_ALL)
			}
			command("item replace entity @p weapon.mainhand with astronautics:containment_ring 64")
			look("folded", middle(bare), 1.4, 1.2, -1.6)
			look(null, middle(bare), 0.0, 1.2, -1.2)
			fun hand() = computeOnClient { mc -> mc.hitResult.let { hit -> if (hit is BlockHitResult && hit.type == HitResult.Type.BLOCK) mc.gameMode!!.useItemOn(mc.player!!, InteractionHand.MAIN_HAND, hit) } }
			hand()
			look("laying", Vector3d(bare.x + 0.5, -60.0, bare.z + 24.5), 0.6, 2.4, 2.4)
			hand()
			waitTicks(20)
			command("gamemode spectator @p")
			look("laid", Vector3d(bare.x + 0.5, -59.0, bare.z + 12.5), 14.0, 12.0, 14.0)
			onServer { server ->
				val level = server.overworld()
				Accelerator.build(level, wide, Direction.SOUTH, 64, 5)
				Accelerator.build(level, lesser, Direction.SOUTH, 24, 5)
				Synchrotron.build(level, synchrotron, Direction.SOUTH, 12, 3)
				val player = server.playerList.players.single()
				player.setGameMode(GameType.CREATIVE)
				fun at(pos: BlockPos) = Accelerator.ring(level, pos)!!
				check(Accelerator.join(level, player, at(lesser), at(wide)) == null && Accelerator.join(level, player, at(synchrotron), at(lesser)) == null) { "they can't be led into one another" }
				player.setGameMode(GameType.SPECTATOR)
				for (place in (level.getBlockEntity(synchrotron) as SynchrotronChamberBlockEntity).quarters()) {
					level.setBlock(place.above(), AllBlocks.CREATIVE_MOTOR.defaultState.setValue(CreativeMotorBlock.FACING, Direction.DOWN), Block.UPDATE_ALL)
					(level.getBlockEntity(place.above()) as CreativeMotorBlockEntity).generatedSpeed.setValue(256)
				}
				(level.getBlockEntity(wide) as AcceleratorChamberBlockEntity).items.setStackInSlot(AcceleratorChamberBlockEntity.PRESSED, ItemStack(AstronauticsBlocks.DEGENERATE_MATTER.get(), 16))
			}
			look("frame", Vector3d(0.5, -58.5, 0.5), -3.4, 2.0, -3.8)
			computeOnClient { minecraft ->
				val level = minecraft.level!!
				val laid = level.getBlockEntity(bare) as AcceleratorChamberBlockEntity
				check(laid.radius in 12..13 && laid.fitted == 0) { "laid ${laid.radius} from its middle, its boosters ${laid.fitted}" }
				val parts = AcceleratorLook.parts(level.getBlockEntity(wide) as AcceleratorChamberBlockEntity)
				CreateAstronautics.LOGGER.info("Accelerator: 64 across from its middle, {} parts, {} faces: {}", parts.size, parts.sumOf { FlightMeshes.meshes.getValue(it.mesh).quads.size }, parts.groupingBy { it.mesh.path }.eachCount())
				check(parts.count { it.mesh.path == "accel_booster/heat_coil" } == 5 && parts.any { it.mesh.path.startsWith("accel_line/") }) { "its boosters or its lines aren't drawn" }
			}
			waitTicks(1300)
			look("frame_on", Vector3d(0.5, -58.5, 0.5), -3.4, 2.0, -3.8)
			look("bead", Vector3d(0.5, -58.4, 0.5), -1.5, 0.5, -1.9)
			look("rings", Vector3d(-14.0, -58.5, 1.5), 4.0, 2.2, -4.5)
			look("booster", middle(BlockPos(-55, -60, 32)), 4.5, 2.6, 2.0)
			look("lines", Vector3d(57.0, -59.0, 64.5), -4.0, 4.0, -7.0)
			look("fed", Vector3d(30.5, -59.0, 64.5), 24.0, 20.0, 30.0)
			look("whole", Vector3d(0.5, -59.0, 64.5), 50.0, 52.0, 76.0)
			command("time set midnight")
			waitTicks(30)
			look("night", Vector3d(0.5, -59.0, 64.5), 50.0, 52.0, 76.0)
			look("night_inside", Vector3d(-20.0, -58.0, 3.5), 14.0, 2.5, 10.0)
			command("time set 3000")
			for ((i, id) in listOf("accelerator_chamber", "containment_ring", "accelerator_booster", "beam_line", "exotic_matter").withIndex()) command("summon item_display ${-80 + i * 1.2} -58.5 60.5 {item:{id:\"astronautics:$id\",count:1},item_display:\"gui\",billboard:\"center\"}")
			look("items", Vector3d(-77.6, -58.0, 60.5), 0.0, 0.3, 3.0)
		}
	}
}
