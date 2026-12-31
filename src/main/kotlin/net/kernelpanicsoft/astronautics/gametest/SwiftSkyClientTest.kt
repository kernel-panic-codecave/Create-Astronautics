package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.client.space.SwiftSky
import net.kernelpanicsoft.astronautics.content.flight.ImpulseDrive
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.toRadians
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The sky from a ship near light's speed (SwiftSky): by Saturn, and by Earth, at rest and faster and faster, ahead, aside and behind; a picture each. */
@Suppress("unused")
class SwiftSkyClientTest {
	@ClientGameTest
	fun ClientGameTestContext.swiftSky() {
		if (!ClientTestInput.selected("swiftSky")) return
		withTestWorld(seed = "astronautics", ponderflat = false) {
			command("gamemode spectator @a")
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			val id = galaxy.home.id
			onServer { server -> SystemDimensions.level(server, id) }
			val key = SystemDimensions.key(id).location()
			val play = SystemDimensions.play(galaxy.system(galaxy.home))
			var yaw = 0.0
			var pitch = 0.0
			fun way(yaw: Double, pitch: Double) = (toRadians(yaw) to toRadians(pitch)).let { (y, p) -> doubleArrayOf(-sin(y) * cos(p), -sin(p), cos(y) * cos(p)) }
			/** To [radii] of [name]'s off it, on its sunward side and somewhat round from that, facing it. */
			fun visit(name: String, radii: Double) {
				val target = play.bodies.first { it.name == name }
				var seconds = 0.0
				onServer { server -> seconds = LocalFrames.now(server) + 1.0 }
				val at = DoubleArray(3).also { play.position(target, seconds, it) }
				val out = DoubleArray(3).also { play.position(play.stars[0], seconds, it) }.let { sun -> DoubleArray(3) { sun[it] - at[it] } }
				val turn = atan2(out[2], out[0]) + 0.7
				val off = doubleArrayOf(cos(turn) * 0.95, 0.31, sin(turn) * 0.95)
				yaw = atan2(off[0], -off[2]) * 180.0 / PI
				pitch = asin(off[1]) * 180.0 / PI
				val eye = DoubleArray(3) { at[it] + off[it] * radii * target.radius }
				command("execute in $key run tp @p ${eye[0]} ${eye[1]} ${eye[2]} $yaw $pitch")
				for (i in 0 until 600) if (computeOnClient { it.level?.dimension()?.location() == key && SpaceSky.ready }) break else waitTick()
				waitTicks(20)
			}
			/** Going [beta] of light [aside] degrees round from the world visited, looking [turned] degrees round from it. */
			fun shot(name: String, beta: Double, aside: Double = 0.0, turned: Double = 0.0) {
				runOnClient {
					SwiftSky.posing = if (beta == 0.0) null else way(yaw + aside, pitch).let { w -> DoubleArray(3) { w[it] * beta } }
					it.player!!.yRot = (yaw + turned).toFloat()
					it.player!!.yRotO = it.player!!.yRot
				}
				waitTicks(5)
				takeScreenshot("swift_$name")
			}
			visit("Saturn", 5.0)
			shot("saturn_still", 0.0)
			for (beta in listOf(0.01, 0.3, 0.6, 0.9)) shot("saturn_ahead_${(beta * 100).toInt()}", beta)
			for (beta in listOf(0.0, 0.6, 0.9)) shot("saturn_side_${(beta * 100).toInt()}", beta, aside = 90.0)
			shot("saturn_behind_60", 0.6, aside = 180.0)
			for (beta in listOf(0.0, 0.3, 0.6, 0.9)) shot("stars_ahead_${(beta * 100).toInt()}", beta, 120.0, 120.0)
			for (beta in listOf(0.6, 0.9)) shot("stars_behind_${(beta * 100).toInt()}", beta, -60.0, 120.0)
			visit("Earth", 3.0)
			shot("earth_still", 0.0)
			waitTicks(400)
			for (beta in listOf(0.01, 0.5)) shot("earth_${(beta * 100).toInt()}", beta, 30.0)
			shot("earth_behind", 0.5, 180.0)
			runOnClient { SwiftSky.posing = null }
			// (And told to those aboard, by how fast their frame does go.)
			onServer { server ->
				val map = SystemDimensions.key(id)
				val grid = Grid.scale(GalaxyWorld.of(server), map)
				val at = doubleArrayOf(0.0, 1e10 / grid, 0.0)
				val going = doubleArrayOf(0.6 * SystemDimensions.LIGHT / grid, 0.0, 0.0)
				val (frame, level) = LocalFrames.make(server, map, at, going)
				LocalFrames.hold(server, frame, at, going)
				server.playerList.players.first().teleportTo(level, 0.5, 0.0, 0.5, setOf(), -90f, 0f)
			}
			waitTicks(60)
			val beta = computeOnClient { ImpulseDrive.beta(it.level!!) }
			CreateAstronautics.LOGGER.info("Swift: going {} of light", beta.toList())
			check(abs(sqrt(beta.sumOf { it * it }) - 0.6) < 1e-3) { "seen going ${beta.toList()} of light, not 0.6" }
			takeScreenshot("swift_frame_60")
		}
	}
}
