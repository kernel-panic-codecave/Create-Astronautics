package net.kernelpanicsoft.astronautics.gametest

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.companion.math.BoundingBox3i
import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.Giants
import net.kernelpanicsoft.astronautics.content.AstronauticsBlocks
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.kernelpanicsoft.astronautics.space.GiantAir
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.core.BlockPos
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.Blocks
import org.joml.Matrix3d
import org.joml.Quaterniond
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Gas and ice giants (Giants) in screenshots, for the eye: from far off, from low over their clouds, and going down into them. */
@Suppress("unused")
class GiantClientTest {
	@ClientGameTest
	fun ClientGameTestContext.giants() {
		if (!ClientTestInput.selected("giants")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			onServer { server -> SystemDimensions.level(server, galaxy.home.id) }
			val key = SystemDimensions.key(galaxy.home.id).location()
			val play = SystemDimensions.play(galaxy.system(galaxy.home))

			var frame: LocalFrames.Frame? = null

			/**
			 * [height] scale heights over [name]'s one atmosphere (or [radii] from its middle), [round] degrees from its
			 * midday and [north] of its equator, looking [down] degrees under the level (90: at its middle), along its bands or [aside] of them; [craft]: with a ship 14 blocks ahead, to see it by.
			 */
			fun shot(name: String, file: String, round: Double, north: Double, down: Double, radii: Double? = null, height: Double = 0.0, aside: Double = 0.0, craft: Boolean = false) {
				val target = play.bodies.first { it.name == name }
				var ways: List<DoubleArray> = emptyList()
				/** Its way up from the giant's middle, east and north at [seconds]. */
				fun ways(seconds: Double): List<DoubleArray> {
					val at = DoubleArray(3).also { play.position(target, seconds, it) }
					val sun = DoubleArray(3).also { play.position(play.stars[0], seconds, it) }
					val a = atan2(sun[2] - at[2], sun[0] - at[0]) + toRadians(round)
					val n = toRadians(north)
					return listOf(doubleArrayOf(cos(n) * cos(a), sin(n), cos(n) * sin(a)), doubleArrayOf(sin(a), 0.0, -cos(a)), doubleArrayOf(-sin(n) * cos(a), cos(n), -sin(n) * sin(a)))
				}
				val g = toRadians(down); val h = toRadians(aside)
				if (radii == null) onServer { server ->
					// (Low: in a frame in the giant's own map, true to size, standing up from it.)
					val map = SphereFrames.mapKey(galaxy.home.id, target.path)
					val r = (SphereFrames.trueRadius(target) + height * GiantAir.scale(target)) / Grid.scale(GalaxyWorld.of(server), map)
					ways = ways(LocalFrames.now(server))
					val (up, east, northward) = ways
					val place = DoubleArray(3) { up[it] * r }
					for (f in LocalFrames.frames(server).toList()) LocalFrames.remove(server, f.id)
					val (made, level) = LocalFrames.make(server, map, place, DoubleArray(3))
					frame = made
					LocalFrames.hold(server, made, place, DoubleArray(3))
					val player = server.playerList.players.first()
					if (craft) {
						val ahead = DoubleArray(3) { cos(g) * (cos(h) * east[it] + sin(h) * northward[it]) - sin(g) * up[it] }
						val middle = BlockPos.containing(ahead[0] * 14.0, ahead[1] * 14.0, ahead[2] * 14.0)
						val blocks = BlockPos.betweenClosedStream(middle.offset(-2, -1, -2), middle.offset(2, 1, 2)).map { it.immutable() }.toList()
						for (x in -2..2) for (z in -2..2) level.setChunkForced(x, z, true)
						for (at in blocks) level.setBlock(at, (if ((at.x + at.y + at.z) % 2 == 0) Blocks.IRON_BLOCK else Blocks.WHITE_CONCRETE).defaultBlockState(), 3)
						SubLevelAssemblyHelper.assembleBlocks(level, middle, blocks, BoundingBox3i(middle.offset(-2, -1, -2), middle.offset(2, 1, 2)))
					}
					player.teleportTo(level, 0.5, 0.0, 0.5, setOf(), 0f, 0f)
					PlayerOrientation.reset(player, level.dimension())
					PlayerOrientation.turn(player, Quaterniond().setFromNormalized(Matrix3d(
						east[0], east[1], east[2], up[0], up[1], up[2], -northward[0], -northward[1], -northward[2])), level.dimension())
				}
				for (pass in 0..1) {
					if (radii == null) {
						onServer { server -> LocalFrames.hold(server, frame!!, ways[0].map { it * (SphereFrames.trueRadius(target) + height * GiantAir.scale(target)) / Grid.scale(GalaxyWorld.of(server), frame!!.parent) }.toDoubleArray(), DoubleArray(3)) }
						runOnClient { it.player!!.yRot = toDegrees(atan2(-cos(h), -sin(h))).toFloat(); it.player!!.xRot = down.toFloat() }
					} else {
						var seconds = 0.0
						onServer { server -> seconds = LocalFrames.now(server) + if (pass == 0) 1.0 else 0.3 }
						val at = DoubleArray(3).also { play.position(target, seconds, it) }
						val (up, east, northward) = ways(seconds)
						val look = DoubleArray(3) { cos(g) * (cos(h) * east[it] + sin(h) * northward[it]) - sin(g) * up[it] }
						val eye = DoubleArray(3) { at[it] + up[it] * radii * target.radius }
						val yaw = toDegrees(atan2(-look[0], look[2]))
						val pitch = toDegrees(-asin(look[1].coerceIn(-1.0, 1.0)))
						command("execute in $key run tp @p ${eye[0]} ${eye[1]} ${eye[2]} ${"%.3f".format(yaw)} ${"%.3f".format(pitch)}")
					}
					if (pass == 0) {
						var waited = 0
						while (waited < 1200 && computeOnClient { !Giants.ready(play, target) }) { waitTicks(5); waited += 5 }
						check(waited < 1200) { "$name's clouds never came" }
					}
					waitTicks(if (pass == 0) (if (craft) 60 else 20) else 6)
				}
				takeScreenshot("giant_$file")
				CreateAstronautics.LOGGER.info("Giants: {} at {} fps, in {}", file, computeOnClient { it.fps }, computeOnClient { Giants.within?.let { w -> "${w.height} ${w.colour.toList()} ${w.sight}" } })
			}
			shot("Jupiter", "a_jupiter", 25.0, 0.0, 90.0, radii = 3.0)
			shot("Jupiter", "b_jupiter_side", 90.0, 15.0, 90.0, radii = 2.6)
			shot("Jupiter", "c_jupiter_near", 10.0, -20.0, 90.0, radii = 1.4)
			shot("Saturn", "d_saturn", 30.0, 10.0, 90.0, radii = 3.0)
			shot("Uranus", "e_uranus", 30.0, 10.0, 90.0, radii = 3.0)
			shot("Neptune", "f_neptune", 30.0, 10.0, 90.0, radii = 3.0)
			shot("Jupiter", "g_orbit", 20.0, 10.0, 25.0, height = 19.0, aside = 30.0)
			shot("Jupiter", "h_over_clouds", 30.0, 10.0, 8.0, height = 2.0, craft = true)
			shot("Jupiter", "i_dusk", 84.0, 10.0, 6.0, height = 2.0, aside = 180.0)
			shot("Jupiter", "j_among", 30.0, 10.0, 5.0, height = 0.2, craft = true)
			shot("Jupiter", "k_between", 30.0, 10.0, 0.0, height = -0.6, craft = true)
			shot("Jupiter", "l_deep", 30.0, 10.0, 0.0, height = -2.0, craft = true)
			shot("Jupiter", "m_crushing", 30.0, 10.0, 0.0, height = -4.6, craft = true)
			shot("Neptune", "n_neptune_over", 30.0, 10.0, 12.0, height = 2.0)
		}
	}

	/** A ship by Jupiter, a plate with a mast on it, from its sunlit side and its dark one, out in space and in among the clouds: its light, and the mast's shadow. */
	@ClientGameTest
	fun ClientGameTestContext.shipsLit() {
		if (!ClientTestInput.selected("shipsLit")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			onServer { server -> SystemDimensions.level(server, galaxy.home.id) }
			val play = SystemDimensions.play(galaxy.system(galaxy.home))
			val target = play.bodies.first { it.name == "Jupiter" }
			val map = SphereFrames.mapKey(galaxy.home.id, target.path)
			for ((file, height, lit) in listOf(Triple("a_space", 60.0, true), Triple("b_space_dark", 60.0, false), Triple("c_clouds", 0.2, true), Triple("d_behind", 60.0, true))) {
				var place = DoubleArray(3)
				var from = DoubleArray(3)
				onServer { server ->
					val now = LocalFrames.now(server)
					val at = DoubleArray(3).also { play.position(target, now, it) }
					val sun = DoubleArray(3).also { play.position(play.stars[0], now, it) }
					val a = atan2(sun[2] - at[2], sun[0] - at[0])
					val r = (SphereFrames.trueRadius(target) + height * GiantAir.scale(target)) / Grid.scale(GalaxyWorld.of(server), map)
					val round = a + if (file == "d_behind") PI else 0.5
					place = doubleArrayOf(r * cos(round), 0.0, r * sin(round))
					for (f in LocalFrames.frames(server).toList()) LocalFrames.remove(server, f.id)
					val (made, level) = LocalFrames.make(server, map, place, DoubleArray(3))
					LocalFrames.hold(server, made, place, DoubleArray(3))
					// (The plate's face toward the star, as near as blocks go.)
					val x = abs(cos(a)) > abs(sin(a))
					val toward = if (x) (if (cos(a) > 0) 1 else -1) else (if (sin(a) > 0) 1 else -1)
					val side = if (lit) toward else -toward
					from = if (x) doubleArrayOf(0.8 * side, 0.45, 0.4) else doubleArrayOf(0.4, 0.45, 0.8 * side)
					val middle = BlockPos.containing(from[0] * -15.0, from[1] * -15.0, from[2] * -15.0)
					fun on(u: Int, v: Int, out: Int) = if (x) middle.offset(out * toward, u, v) else middle.offset(u, v, out * toward)
					val blocks = ArrayList<BlockPos>()
					for (cx in -2..2) for (cz in -2..2) level.setChunkForced(cx, cz, true)
					for (u in -4..4) for (v in -4..4) on(u, v, 0).let { blocks += it; level.setBlock(it, (if ((u + v) % 2 == 0) Blocks.WHITE_CONCRETE else Blocks.IRON_BLOCK).defaultBlockState(), 3) }
					for (out in 1..4) on(0, 0, out).let { blocks += it; level.setBlock(it, Blocks.ORANGE_CONCRETE.defaultBlockState(), 3) }
					// (What's not drawn as blocks are: a chest and a thruster on its face, and a lamp on its back.)
					for ((at, block) in listOf(on(-3, 3, 1) to Blocks.CHEST, on(3, 3, 1) to AstronauticsBlocks.HYDROGEN_THRUSTER.get(), on(3, -3, -1) to Blocks.GLOWSTONE, on(-3, -3, -1) to Blocks.CHEST)) {
						blocks += at
						level.setBlock(at, block.defaultBlockState(), 3)
					}
					SubLevelAssemblyHelper.assembleBlocks(level, middle, blocks, BoundingBox3i(middle.offset(-4, -4, -4), middle.offset(4, 4, 4)))
					val player = server.playerList.players.first()
					player.teleportTo(level, 0.5, 0.0, 0.5, setOf(), 0f, 0f)
					PlayerOrientation.reset(player, level.dimension())
				}
				waitTicks(40)
				onServer { server -> LocalFrames.frames(server).forEach { LocalFrames.hold(server, it, place, DoubleArray(3)) } }
				runOnClient { it.player!!.yRot = toDegrees(atan2(from[0], -from[2])).toFloat(); it.player!!.xRot = toDegrees(asin(from[1])).toFloat() }
				waitTicks(20)
				takeScreenshot("lit_$file")
				val light = computeOnClient { mc ->
					val level = mc.level!!
					val eye = BlockPos.containing(mc.gameRenderer.mainCamera.position)
					val box = SubLevelContainer.getContainer(level)!!.allSubLevels.first { !it.isRemoved }.plot.boundingBox
					fun most(of: LightLayer) = BlockPos.betweenClosedStream(box.minX() - 1, box.minY() - 1, box.minZ() - 1, box.maxX() + 1, box.maxY() + 1, box.maxZ() + 1).mapToInt { level.getBrightness(of, it) }.max().asInt
					"block ${level.getBrightness(LightLayer.BLOCK, eye)} and sky ${level.getBrightness(LightLayer.SKY, eye)} at the camera, block ${most(LightLayer.BLOCK)} and sky ${most(LightLayer.SKY)} about the ship"
				}
				CreateAstronautics.LOGGER.info("Lit: {}: light {}", file, light)
			}
		}
	}
}
