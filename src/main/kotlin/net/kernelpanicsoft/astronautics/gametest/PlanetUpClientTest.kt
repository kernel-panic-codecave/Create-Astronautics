package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.entity.PlayerOrientation
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.world.phys.Vec3

/**
 * In a planet's sphere of influence (SphereFrames), up is away from the planet wherever round it you are
 * (PlayerOrientationClient.standOnPlanet): put above it, beside it, under it, and back over it the other way (a half
 * turn), the player's up comes round to point away from its centre each time. And what falls there falls toward the
 * centre, not down the level's −y (no vanilla gravity there, only the planet's pull), unhurt.
 */
@Suppress("unused")
class PlanetUpClientTest {
	@ClientGameTest
	fun ClientGameTestContext.upIsAwayFromThePlanet() {
		if (!ClientTestInput.selected("upIsAwayFromThePlanet")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run astronautics planet orbit 3")
			for (i in 0 until 200) {
				if (computeOnClient { it.level?.dimension()?.let(SphereFrames::anchorOf) != null }) break
				waitTick()
			}
			check(computeOnClient { it.level?.dimension()?.let(SphereFrames::anchorOf) != null }) { "never reached the sphere of influence" }
			val problems = ArrayList<String>()
			val d = 2500.0
			for (at in listOf(Vec3(0.0, d, 0.0), Vec3(d, 0.0, 0.0), Vec3(0.0, 0.0, -d), Vec3(0.0, -d, 0.0), Vec3(0.0, d, 0.0), Vec3(-1200.0, 1400.0, 1700.0))) {
				command("execute as @p at @p run tp @s ${at.x} ${at.y} ${at.z}")
				waitTicks(40)
				val (up, centre, why) = computeOnClient { mc ->
					val player = mc.player!!
					Triple(PlayerOrientation.toLevel(player, Vec3(0.0, 1.0, 0.0)), player.position().add(0.0, player.bbHeight / 2.0, 0.0),
						"frame ${PlayerOrientation.frame(player)}, in ${player.level().dimension().location()}")
				}
				val out = centre.normalize()
				if (up.dot(out) < 0.999) problems += "at $centre up is $up, not away from the centre ($out; $why)"
			}
			takeScreenshot("planet_up_aside")
			// (Beside the planet, in survival: it falls toward the centre, along −z here.)
			command("execute as @p at @p run tp @s 0 0 $d")
			waitTicks(5)
			command("gamemode survival @a")
			waitTicks(2)
			val start = computeOnClient { it.player!!.position() }
			val health = computeOnClient { it.player!!.health }
			waitTicks(20)
			val end = computeOnClient { it.player!!.position() }
			val hurt = computeOnClient { health - it.player!!.health }
			if (hurt > 0f) problems += "hurt by $hurt falling in the sphere"
			val fell = end.subtract(start)
			if (fell.length() < 1.0) problems += "didn't fall: moved $fell in a second"
			else if (fell.normalize().dot(Vec3(0.0, 0.0, -1.0)) < 0.95) problems += "fell $fell, not toward the centre (−z)"
			command("gamemode spectator @a")
			check(problems.isEmpty()) { problems.joinToString("; ") }
		}
	}
}
