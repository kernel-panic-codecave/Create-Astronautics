package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.pack.PackPatches
import net.kernelpanicsoft.astronautics.client.space.Globes
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.PlaySystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Star
import net.kernelpanicsoft.astronautics.physics.galaxy.StarId
import net.kernelpanicsoft.astronautics.physics.galaxy.StarSystem
import net.kernelpanicsoft.astronautics.physics.galaxy.Stellar
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.kernelpanicsoft.astronautics.space.SystemDimensions
import net.minecraft.commands.arguments.EntityAnchorArgument
import net.minecraft.world.phys.Vec3
import net.neoforged.fml.ModList
import kotlin.math.cos
import kotlin.math.sin

/** Stars of every age from space (StarView): a picture of each, near and farther. */
@Suppress("unused")
class StarsClientTest {
	/** Each: what `space orbit` calls it (a supergiant or a stripped star, too few to be looked for, is made up and shown in the Sun's place), how far from its middle (its radii; its disk's, for a newborn's), how high over its system's plane (radians), its picture's name. */
	private class Shot(val kind: String, val radii: Double, val above: Double, val name: String)

	private val shots = listOf(
		Shot("newborn", -1.5, 0.35, "a_newborn_disk"), Shot("newborn", 3.0, 0.15, "b_newborn"),
		Shot("sun", 3.0, 0.15, "c_sun"), Shot("sun", 30.0, 0.15, "d_sun_far"),
		Shot("giant", 3.0, 0.15, "e_giant"), Shot("supergiant", 3.0, 0.15, "f_supergiant"), Shot("supergiant", 1.3, 0.15, "g_supergiant_by"),
		Shot("wolf_rayet", 3.0, 0.15, "h_wolf_rayet"), Shot("white_dwarf", 4.0, 0.15, "i_white_dwarf"),
	)

	/** Those made up: their mass at birth (suns), and how much of their lives is behind them. */
	private val made = mapOf("supergiant" to (15.0 to 0.99), "wolf_rayet" to (40.0 to 0.99))

	private fun madeUp(galaxy: Galaxy, mass: Double, life: Double): PlaySystem {
		val age = life * Stellar.lifetime(mass)
		val now = Stellar.evolve(mass, age)
		val star = Star(StarId.of(3, 0, 5, mass.toInt()), 100.0, 0.0, 0.0, 0.0, 0.0, mass, age, now.kind, now.mass, now.luminosity, now.radius, now.temperature)
		return SystemDimensions.play(StarSystem.generate(galaxy, star))
	}

	private fun ClientGameTestContext.pictures(prefix: String, problems: MutableList<String>, pack: Boolean) = withTestWorld(seed = "astronautics", ponderflat = false, sceneView = true) {
		command("gamemode spectator @a")
		if (pack) { PackSeen.reload(); waitTicks(60) }
		var last = ""
		for (shot in shots) {
			if (shot.kind != last) {
				if (shot.kind == "sun" || shot.kind in made) onServer { server ->
					val (_, level) = LocalFrames.make(server, SystemDimensions.key(StarId.HOME), doubleArrayOf(1.0e5, 0.0, 0.0), DoubleArray(3))
					server.playerList.players.first().teleportTo(level, 0.0, 0.0, 0.0, setOf(), 90f, 0f)
				} else command("execute as @p at @p run astronautics space orbit ${shot.kind}")
				waitTicks(40)
				last = shot.kind
			}
			onServer { server ->
				val frame = LocalFrames.frames(server).last()
				val galaxy = GalaxyWorld.of(server)
				val found = SystemDimensions.play(galaxy.system(galaxy.star(SystemDimensions.starOf(frame.parent)!!)!!))
				val play = made[shot.kind]?.let { (mass, life) -> madeUp(galaxy, mass, life) } ?: found
				val star = play.system.star
				Globes.posing = if (shot.kind in made) play else null
				val wanted = if (shot.kind == "sun") "main_sequence" else shot.kind
				if (star.kind.id != wanted) problems += "${shot.name}: round a ${star.kind.id}"
				// (Not out of its system: the frame'd be its cell's then.)
				val far = (if (shot.radii < 0.0) -shot.radii * play.disk else shot.radii * play.stars[0].radius).coerceAtMost(0.9 * minOf(play.boundary, found.boundary))
				val r = doubleArrayOf(far * cos(shot.above), far * sin(shot.above), 0.0)
				LocalFrames.hold(server, frame, r, DoubleArray(3))
				server.playerList.players.first().lookAt(EntityAnchorArgument.Anchor.EYES, Vec3(-r[0], -r[1], -r[2]).normalize().scale(1000.0))
				CreateAstronautics.LOGGER.info("Stars: {}: {} of {} suns, {} years, {} K, {} solar radii, its play radius {}; round it {}", shot.name, galaxy.fullName(star), star.initialMass, star.age,
					star.temperature, star.radius, play.stars[0].radius * SphereFrames.SYSTEM_GRID, play.system.planets)
			}
			waitTicks(if (pack) 100 else 60)
			if (pack && !computeOnClient { PackSeen.inUse() && PackPatches.patched != null }) problems += "${shot.name}: no pack in use, or it's not patched"
			takeScreenshot("${prefix}_${shot.name}")
		}
	}

	@ClientGameTest
	fun ClientGameTestContext.starStages() {
		if (!ClientTestInput.selected("starStages")) return
		val problems = ArrayList<String>()
		pictures("stars", problems, false)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}

	/** The same under a shader pack (-PwithIris). */
	@ClientGameTest
	fun ClientGameTestContext.starStagesPack() {
		if (!ClientTestInput.selected("starStagesPack") || !ModList.get().isLoaded("iris")) return
		val problems = ArrayList<String>()
		pictures("pack_stars", problems, true)
		check(problems.isEmpty()) { problems.joinToString("; ") }
	}
}
