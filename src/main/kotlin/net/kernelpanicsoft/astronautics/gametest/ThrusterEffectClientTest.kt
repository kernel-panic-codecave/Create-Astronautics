package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.flight.ThrusterLook
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlock
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DirectionalBlock
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import java.nio.file.Path

/**
 * Thrusters' looks (ThrusterLook): each kind close by, its nozzle this way, a turbine's intake too; cold and hot; closed
 * in the hull they're in; their items. They're drawn: their meshes are all there.
 *
 * And their Flare effects (ThrusterRenderer): every small and large kind firing upwards in a row, by day and by night,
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
				AstronauticsBlocks.LARGE_ION_THRUSTER, AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER, AstronauticsBlocks.LARGE_ATMOSPHERIC_THRUSTER, AstronauticsBlocks.RCS_JET)
			val placed = ArrayList<BlockPos>()
			onServer { server ->
				val level = server.overworld()
				for ((i, kind) in kinds.withIndex()) {
					val block = kind.get()
					val large = i in 3..5
					val pos = if (i == 6) BlockPos(12, -60, -1) else BlockPos(3 + (i % 3) * 6, if (large) -58 else -59, if (large) 6 else 0)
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
				for (pos in placed) (server.overworld().getBlockEntity(pos) as? ThrusterBlockEntity)?.let { t -> t.kind.nozzles.indices.forEach { t.fire(value, it) } }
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

	private fun degrees(radians: Double) = radians * 180.0 / PI

	@ClientGameTest
	fun ClientGameTestContext.thrusterLooks() {
		if (!ClientTestInput.selected("thrusterLooks")) return
		withTestWorld(sceneView = true) {
			for (setup in listOf("gamerule doDaylightCycle false", "gamerule doMobSpawning false", "kill @e[type=!player]", "time set 3000", "gamemode spectator @p")) command(setup)
			val kinds = listOf(AstronauticsBlocks.HYDROGEN_THRUSTER, AstronauticsBlocks.ION_THRUSTER, AstronauticsBlocks.ATMOSPHERIC_THRUSTER, AstronauticsBlocks.RCS_JET,
				AstronauticsBlocks.LARGE_HYDROGEN_THRUSTER, AstronauticsBlocks.LARGE_ION_THRUSTER, AstronauticsBlocks.LARGE_ATMOSPHERIC_THRUSTER)
			val large = { i: Int -> i >= 4 }
			val at = kinds.indices.map { BlockPos(it * 8, if (large(it)) -58 else -59, 0) }
			val wall = BlockPos(0, -58, 20)
			val inWall = listOf(BlockPos(-3, -58, 20), BlockPos(3, -58, 20), BlockPos(3, -59, 20))
			onServer { server ->
				val level = server.overworld()
				fun place(kind: Int, pos: BlockPos) {
					val block = kinds[kind].get()
					val state = block.defaultBlockState().setValue(DirectionalBlock.FACING, Direction.SOUTH)
					level.setBlock(pos, state, Block.UPDATE_ALL)
					block.build(level, pos, state)
				}
				for (i in kinds.indices) place(i, at[i])
				// (A wall of stone, the large one's plate and the others' in it, styled as it.)
				for (x in -4..4) for (y in -60..-56) if ((abs(x) > 1 || y !in -59..-57) && inWall.take(2).none { it.x == x && it.y == y })
					level.setBlock(BlockPos(x, y, 19), Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL)
				level.setBlock(at[3].north(), Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_ALL)
				place(4, wall)
				for ((kind, pos) in listOf(0, 1).zip(inWall)) place(kind, pos.north())
				// (And closed ones, one in a dark metal, standing by.)
				for ((i, kind) in listOf(0, 1, 2, 4, 5, 6).withIndex()) {
					val pos = BlockPos(i * 6, if (large(kind)) -58 else -59, -20)
					place(kind, pos)
					(level.getBlockEntity(pos) as ThrusterBlockEntity).style((if (i == 1) Blocks.POLISHED_DEEPSLATE else BuiltInRegistries.BLOCK.get(CreateAstronautics.id("inconel_casing"))
						.takeIf { it != Blocks.AIR } ?: Blocks.POLISHED_DEEPSLATE).defaultBlockState())
				}
				place(3, inWall[2])
				for (pos in listOf(wall, inWall[2]) + inWall.take(2).map { it.north() }) (level.getBlockEntity(pos) as ThrusterBlockEntity).style(Blocks.SMOOTH_STONE.defaultBlockState())
			}
			for ((i, kind) in kinds.withIndex()) command("summon item_display ${10 + i * 1.2} -58.5 40.5 {item:{id:\"${kind.id}\",count:1},item_display:\"gui\",billboard:\"center\"}")
			/** Looks at the middle of what's at [pos], from [x], [y], [z] off it. */
			fun look(pos: Vector3d, x: Double, y: Double, z: Double) {
				val yaw = degrees(atan2(x, -z))
				val pitch = degrees(atan2(y, hypot(x, z)))
				command("tp @p ${pos.x + x} ${pos.y + y - 1.62} ${pos.z + z} $yaw $pitch")
				waitTicks(15)
			}
			waitTicks(40)
			settle()
			computeOnClient {
				for (kind in kinds) {
					val model = kind.get().kind.model
					for (material in listOf(null, Blocks.STONE.defaultBlockState())) {
						val parts = ThrusterLook.parts(model, material).map { it.mesh.path.substringAfterLast('/') }
						check(parts.size >= 5 && ("panel" in parts || "casing" in parts) && "nozzle" in parts) { "$model, as $material, is drawn of $parts alone" }
						check(material == null || kind.get().kind.rcs || ThrusterLook.parts(model, material).all { "_closed/" in it.mesh.path }) { "$model isn't closed by a block" }
					}
				}
			}
			for ((i, kind) in kinds.withIndex()) {
				val name = kind.id.path
				val size = if (large(i)) 2.4 else if (i == 3) 0.8 else 1.0
				val middle = Vector3d(at[i].x + 0.5, at[i].y + 0.5, at[i].z + (if (large(i) || i == 3) 0.5 else 1.0))
				look(middle, 1.7 * size, 1.0 * size, 2.2 * size)
				takeScreenshot("look_$name")
				if (i == 2 || i == 6) {
					look(middle, 1.7 * size, 1.0 * size, -2.2 * size)
					takeScreenshot("look_${name}_intake")
				}
			}
			onServer { server ->
				for (pos in at) (server.overworld().getBlockEntity(pos) as ThrusterBlockEntity).let { t -> t.kind.nozzles.indices.forEach { t.fire(1.0, it) } }
			}
			waitTicks(200)
			for (i in listOf(0, 1, 3, 4)) {
				val size = if (large(i)) 2.8 else 1.2
				look(Vector3d(at[i].x + 0.5, at[i].y + 0.5, at[i].z + 1.0), 2.2 * size, 1.0 * size, 1.7 * size)
				takeScreenshot("look_${kinds[i].id.path}_hot")
			}
			// (Their nozzles tilted as far as they go, flame and all.)
			onServer { server ->
				val lean = 5.0 * PI / 180.0
				for (i in listOf(0, 2, 4, 6)) (server.overworld().getBlockEntity(at[i]) as ThrusterBlockEntity).aim(Vector3d(-sin(lean), 0.0, -cos(lean)))
			}
			waitTicks(30)
			for (i in listOf(0, 2, 4, 6)) {
				val size = if (large(i)) 2.8 else 1.2
				look(Vector3d(at[i].x + 0.5, at[i].y + 0.5, at[i].z + 1.0), 0.4 * size, 3.0 * size, 0.1 * size)
				takeScreenshot("look_${kinds[i].id.path}_tilted")
			}
			for ((i, kind) in listOf(0, 1, 2, 4, 5, 6).withIndex()) {
				val size = if (large(kind)) 2.4 else 1.0
				look(Vector3d(i * 6 + 0.5, if (large(kind)) -57.5 else -58.5, -19.0), 1.7 * size, 1.0 * size, 2.2 * size)
				takeScreenshot("look_${kinds[kind].id.path}_closed")
			}
			look(Vector3d(0.5, -57.5, 20.0), 2.5, 1.0, 4.5)
			takeScreenshot("look_styled")
			look(Vector3d(13.6, -58.0, 40.5), 0.0, 0.3, 3.4)
			takeScreenshot("look_items")
		}
	}
}
