package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.DebrisView
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.space.Grid
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.PlanetRings
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.client.Minecraft
import net.neoforged.fml.ModList
import org.joml.Vector3d
import kotlin.math.sqrt

/** Giants' rings (space.PlanetRings): Saturn's from afar, lit and from behind, from close over them and in among their rocks; and a faint one. */
@Suppress("unused")
class RingClientTest {
	@ClientGameTest
	fun ClientGameTestContext.rings() {
		if (!ClientTestInput.selected("rings")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val name = if (ModList.get().isLoaded("iris")) { PackSeen.reload(); waitTicks(60); "pack_ring" } else "ring"
			val problems = ArrayList<String>()
			fun shot(what: String) {
				takeScreenshot("${name}_$what")
				var tick = 0.0
				onServer { tick = it.averageTickTimeNanos / 1e6 }
				CreateAstronautics.LOGGER.info("Rings, {}: {} rocks drawn, {} frames a second, {} ms a tick", what,
					computeOnClient { mc -> DebrisView.drawn(mc.level!!) }, computeOnClient { Minecraft.getInstance().fps }, "%.1f".format(tick))
			}
			/** From [at] of planet [path]'s radii from it: so far toward its star, up its rings' pole and aside, held there, looking at [to]. */
			fun from(what: String, path: String, sunward: Double, up: Double, aside: Double, to: Vector3d = Vector3d()) {
				onServer { server ->
					val galaxy = GalaxyWorld.of(server)
					val rocks = PlanetRings.rocks(galaxy, galaxy.home.id, path)!!
					val key = SphereFrames.mapKey(galaxy.home.id, path)
					val (play, body) = SphereFrames.body(galaxy, key)!!
					val p = DoubleArray(3).also { play.position(body, LocalFrames.now(server), it) }
					val pole = Vector3d(rocks.rings.pole)
					// (Along the rings, toward the star.)
					val sun = Vector3d(p[0], p[1], p[2]).negate().normalize().let { it.fma(-it.dot(pole), pole) }.normalize()
					val side = Vector3d(pole).cross(sun)
					fun place(v: Vector3d) = Vector3d(sun).mul(v.x).fma(v.y, pole).fma(v.z, side).mul(rocks.radius)
					val at = place(Vector3d(sunward, up, aside))
					val look = place(to).sub(at).normalize().mul(100.0)
					val k = 1.0 / Grid.scale(galaxy, key)
					val (frame, level) = LocalFrames.make(server, key, doubleArrayOf(at.x * k, at.y * k, at.z * k), DoubleArray(3))
					LocalFrames.hold(server, frame, doubleArrayOf(at.x * k, at.y * k, at.z * k), DoubleArray(3))
					server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
						"execute in ${level.dimension().location()} run tp @a 0 0 0 facing ${look.x} ${look.y} ${look.z}")
				}
				waitTicks(if (path == "6" && what == "lit") 400 else 100)
				shot(what)
			}
			from("lit", "6", 4.5, 2.0, 2.5)
			from("behind", "6", -4.5, 1.2, 1.0)
			from("under", "6", 3.0, -1.2, -2.0)
			from("over", "6", 1.9, 0.15, 0.6, Vector3d(1.2, 0.0, -0.8))
			from("uranus", "7", 3.0, 1.5, 2.0)
			from("jupiter", "5", -3.5, 0.6, 1.0)
			from("neptune", "8", 3.0, 1.5, 2.0)

			// (In among them, going round with them.)
			command("execute as @p at @p run astronautics space orbit rings 6")
			waitTicks(200)
			var pole = Vector3d()
			onServer { server -> val galaxy = GalaxyWorld.of(server); pole = Vector3d(PlanetRings.rocks(galaxy, galaxy.home.id, "6")!!.rings.pole) }
			fun look(up: Double, to: Vector3d) = onServer { server ->
				val player = server.playerList.players.first()
				val eye = Vector3d(pole).mul(up)
				server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "execute in ${player.level().dimension().location()} run tp ${player.scoreboardName} " +
					"${eye.x} ${eye.y - player.eyeHeight} ${eye.z} facing ${eye.x + to.x} ${eye.y + to.y} ${eye.z + to.z}")
			}
			// (Toward the giant, and on along them.)
			var inward = Vector3d()
			onServer { server ->
				val frame = LocalFrames.frame(server, server.playerList.players.first().level().dimension())!!
				val r = DoubleArray(3).also { frame.at(LocalFrames.now(server), it, null) }
				inward = Vector3d(r[0], r[1], r[2]).normalize().negate()
			}
			val on = Vector3d(pole).cross(inward).normalize()
			for ((what, up, way) in listOf(
				Triple("high", 500.0, Vector3d(on).fma(-0.5, pole)), Triple("near", 60.0, Vector3d(on).fma(0.5, inward).fma(-0.25, pole)),
				Triple("in", 8.0, Vector3d(on).fma(-0.6, inward)), Triple("in_giant", 8.0, Vector3d(inward).fma(0.4, on).fma(0.1, pole)))) {
				look(up, way.mul(100.0))
				waitTicks(200)
				shot(what)
				if (computeOnClient { mc -> DebrisView.drawn(mc.level!!) } < 50) problems += "few rocks $what"
			}
			// (Every frame of a while: smooth, each on its rail.)
			var live = 0
			var worst = 0.0
			onServer { server ->
				val by = LocalFrames.Rings(GalaxyWorld.of(server).home.id, "6")
				val kept = Debris.kept(server, by)
				live = kept?.live?.size ?: 0
				worst = kept?.live?.keys?.maxOfOrNull { Debris.strayed(server, by, it) ?: 0.0 } ?: 0.0
				if (kept?.live?.values?.any { it.loose } == true || kept?.away?.isNotEmpty() == true) problems += "some off their rails by themselves"
			}
			CreateAstronautics.LOGGER.info("Rings: {} rocks are ships, at most {} off their rails", live, worst)
			if (live == 0) problems += "none of them ships"
			if (worst > 0.2) problems += "$worst off its rail"
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}
}
