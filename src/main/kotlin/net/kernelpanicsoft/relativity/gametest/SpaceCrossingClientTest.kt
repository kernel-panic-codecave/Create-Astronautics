package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.relativity.client.space.SpaceSky
import net.kernelpanicsoft.relativity.galaxy.GalaxyWorld
import net.kernelpanicsoft.relativity.space.SpaceDimensions
import kotlin.math.atan2

/**
 * Crossing between space cells: entered (home's cell), put just inside its nearest face, flown out through it (its
 * portal, made on approach): the player is then in the neighbour's dimension, as far past the face as it flew.
 */
@Suppress("unused")
class SpaceCrossingClientTest {
	@ClientGameTest
	fun ClientGameTestContext.spaceCrossing() {
		if (!ClientTestInput.selected("spaceCrossing")) return
		withTestWorld {
			command("gamemode spectator @a")
			command("execute as @p at @p run relativity space enter")
			for (i in 0 until 100) {
				if (computeOnClient { it.level?.dimension()?.let(SpaceDimensions::cellOf) != null }) break
				waitTick()
			}
			// (The sky from home's cell: toward the galaxy's middle (its band and bulge), then straight up out of its plane.)
			for (i in 0 until 600) {
				if (computeOnClient { SpaceSky.ready }) break
				waitTick()
			}
			waitTicks(5)
			val home = computeOnClient { GalaxyWorld.client!!.let { g -> g.position(g.home, 0.0) } }
			val yaw = Math.toDegrees(atan2(home[0], -home[2])).toFloat()
			runOnClient { it.player!!.yRot = yaw; it.player!!.xRot = 0f }
			waitTicks(20)
			CreateRelativity.LOGGER.info("Space crossing: screen {}, at {} in {}", computeOnClient { it.screen?.javaClass?.name },
				computeOnClient { it.player!!.position() }, computeOnClient { it.level!!.dimension().location() })
			takeScreenshot("space_sky_centre")
			runOnClient { it.player!!.xRot = -90f }
			waitTicks(10)
			takeScreenshot("space_sky_up")
			command("execute as @p at @p run relativity space face")
			waitTicks(40)
			val before = computeOnClient { it.level!!.dimension() }
			val look = computeOnClient { it.player!!.lookAngle }
			takeScreenshot("space_face")
			// (Out through the face at 4 blocks a tick: 100 blocks in 25 ticks.)
			for (i in 0 until 60) {
				runOnClient { it.player!!.deltaMovement = look.scale(4.0) }
				waitTick()
				if (computeOnClient { it.level!!.dimension() } != before) break
			}
			waitTicks(20)
			val after = computeOnClient { it.level!!.dimension() }
			takeScreenshot("space_crossed")
			CreateRelativity.LOGGER.info("Space crossing: from {} to {}", before.location(), after.location())
			check(after != before && SpaceDimensions.cellOf(after) != null) { "still in ${after.location()} after flying through the face" }

			// (The map: you where you've flown to, in the cell you've crossed into; a star near you selected, ringed.)
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			runOnClient { it.setScreen(GalaxyMapScreen(galaxy)) }
			waitTicks(5)
			val you = computeOnClient { (it.screen as GalaxyMapScreen).you() } ?: error("the map doesn't know where you are")
			val cell = galaxy.spaceCells.cellAt(you[0], you[1], you[2])
			check(SpaceDimensions.key(galaxy, cell) == after) { "the map puts you in another cell than ${after.location()}" }
			runOnClient { (it.screen as GalaxyMapScreen).look(you[0], you[1], you[2], 3.0 * galaxy.sectors.size, 0.6) }
			for (i in 0 until 400) {
				if (computeOnClient { (it.screen as GalaxyMapScreen).shownIds.isNotEmpty() }) break
				waitTick()
			}
			val near = computeOnClient { (it.screen as GalaxyMapScreen).shownIds.first() }
			check(computeOnClient { (it.screen as GalaxyMapScreen).select(near) }) { "couldn't select a shown star" }
			waitTicks(10)
			takeScreenshot("space_map_you")
			runOnClient { it.setScreen(null) }
		}
	}
}
