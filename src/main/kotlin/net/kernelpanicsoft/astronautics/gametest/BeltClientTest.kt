package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.space.BeltView
import net.kernelpanicsoft.astronautics.client.space.DebrisView
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.DebrisField
import net.kernelpanicsoft.astronautics.space.Belts
import net.kernelpanicsoft.astronautics.space.Debris
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.client.Minecraft
import net.neoforged.fml.ModList
import org.joml.Vector3d
import kotlin.math.sqrt

/** Belts of asteroids (space.Belts): their fields' rocks, from outside one, in it, and by its biggest; and a belt from far off, its fields glints and all of it a faint band. */
@Suppress("unused")
class BeltClientTest {
	@ClientGameTest
	fun ClientGameTestContext.belts() {
		if (!ClientTestInput.selected("belts")) return
		withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
			command("gamemode spectator @a")
			val name = if (ModList.get().isLoaded("iris")) { PackSeen.reload(); waitTicks(60); "pack_belt" } else "belt"
			val problems = ArrayList<String>()
			fun shot(what: String) {
				takeScreenshot("${name}_$what")
				val fps = computeOnClient { Minecraft.getInstance().fps }
				var tick = 0.0
				onServer { tick = it.averageTickTimeNanos / 1e6 }
				CreateAstronautics.LOGGER.info("Belt, {}: {} rocks drawn, {} glints, {} frames a second, {} ms a tick", what,
					computeOnClient { mc -> DebrisView.drawn(mc.level!!) }, computeOnClient { BeltView.glints }, fps, "%.1f".format(tick))
			}
			fun look(eye: Vector3d, to: Vector3d) = onServer { server ->
				val player = server.playerList.players.first()
				server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "execute in ${player.level().dimension().location()} run tp ${player.scoreboardName} " +
					"${eye.x} ${eye.y - player.eyeHeight} ${eye.z} facing ${to.x} ${to.y} ${to.z}")
			}
			for ((which, kind) in listOf(1 to "rock", 2 to "ice")) {
				command("execute as @p at @p run astronautics space orbit belt $which 2500")
				waitTicks(200)
				var field: DebrisField? = null
				lateinit var by: LocalFrames.Beside
				onServer { server ->
					by = LocalFrames.frame(server, server.playerList.players.first().level().dimension())!!.beside!!
					field = Debris.of(GalaxyWorld.of(server), by)
				}
				val rocks = field!!
				look(Vector3d(1.1 * rocks.outer, 0.35 * rocks.outer, 0.0), Vector3d())
				waitTicks(100)
				shot("${kind}_outside")
				if (computeOnClient { mc -> DebrisView.drawn(mc.level!!) } != rocks.rocks.size) problems += "not all of a field's rocks drawn"
				/** Where rock [index] is now. */
				fun place(rock: DebrisField.Rock): Vector3d {
					var ticks = 0.0
					onServer { server -> ticks = server.playerList.players.first().level().gameTime.toDouble() }
					return Debris.turned(rocks, ticks).transform(Vector3d(rock.at))
				}
				val big = rocks.rocks.maxBy { it.radius }
				val at = place(big)
				look(Vector3d(at).add(Vector3d(at).normalize().mul(260.0)).add(0.0, 60.0, 0.0), at)
				waitTicks(100)
				shot("${kind}_middle")
				look(Vector3d(at).add(Vector3d(at).normalize().mul(big.radius + 45.0)).add(0.0, 25.0, 0.0), at)
				waitTicks(300)
				shot("${kind}_big")
				var live = 0
				onServer { server -> live = Debris.kept(server, by)?.live?.size ?: 0; if (Debris.kept(server, by)?.live?.containsKey(big.index) != true) problems += "a big one's no ship from beside it" }
				CreateAstronautics.LOGGER.info("Belt, {}: a field {} out, {} rocks, the biggest {} in radius, {} of them ships from beside it", kind, rocks.outer.toInt(), rocks.rocks.size, big.radius.toInt(), live)
			}
			// (From far off, in no field: from Earth's distance, in the belt, and from over it. The frame held where it is.)
			fun from(what: String, x: Double, y: Double, to: Vector3d) {
				onServer { server ->
					val galaxy = GalaxyWorld.of(server)
					val belt = Belts.of(galaxy, galaxy.home.id, 0)!!
					val k = 0.5 * (belt.inner + belt.outer)
					val r = doubleArrayOf(x * k, y * k, 0.0)
					val speed = sqrt(belt.play.stars[0].gm / sqrt(r.sumOf { it * it }))
					val (_, level) = LocalFrames.make(server, SystemDimensions.key(galaxy.home.id), r, doubleArrayOf(0.0, 0.0, -speed))
					server.commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
						"execute in ${level.dimension().location()} run tp @a 0 0 0 facing ${to.x} ${to.y} ${to.z}")
				}
				waitTicks(100)
				shot(what)
			}
			from("from_earth", 0.37, 0.0, Vector3d(100.0, 0.0, 30.0))
			from("in_it", 1.0, 0.0, Vector3d(10.0, 0.0, 100.0))
			if (computeOnClient { BeltView.glints } == 0) problems += "no fields seen from in the belt"
			from("from_over", 0.6, 1.2, Vector3d(-60.0, -120.0, 0.0))
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}
}
