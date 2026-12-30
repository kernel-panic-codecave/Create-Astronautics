package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyGas
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.astronautics.client.space.SpaceSky
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.toDegrees
import net.kernelpanicsoft.astronautics.space.SpaceDimensions
import net.minecraft.client.tutorial.TutorialSteps
import kotlin.math.atan2

/**
 * The galaxy's gas and dust (GalaxyGas): the sky from home's space the four ways round its plane and straight up, and from the
 * ground at night; the map's galaxy, whole and from close by home, and other kinds of galaxies. Each a picture.
 */
@Suppress("unused")
class GasClientTest {
	@ClientGameTest
	fun ClientGameTestContext.galaxyGas() {
		if (!ClientTestInput.selected("galaxyGas")) return
		withTestWorld {
			command("gamemode spectator @a")
			fun sky() {
				for (i in 0 until 1200) {
					if (computeOnClient { SpaceSky.ready }) break
					waitTick()
				}
				check(computeOnClient { SpaceSky.ready }) { "the sky never came" }
			}
			command("time set midnight")
			command("weather clear")
			runOnClient { it.options.tutorialStep = TutorialSteps.NONE; it.tutorial.setStep(TutorialSteps.NONE) }
			waitTicks(20)
			runOnClient { it.toasts.clear(); it.gui.chat.clearMessages(false) }
			sky()
			for (yaw in listOf(0, 90, 180, 270)) {
				runOnClient { it.player!!.yRot = yaw.toFloat(); it.player!!.xRot = -35f }
				waitTicks(10)
				takeScreenshot("gas_ground_$yaw")
			}
			command("execute as @p at @p run astronautics space enter")
			for (i in 0 until 200) {
				if (computeOnClient { it.level?.dimension()?.let(SpaceDimensions::cellOf) != null }) break
				waitTick()
			}
			waitTicks(5)
			sky()
			val galaxy = computeOnClient { GalaxyWorld.client!! }
			val home = galaxy.position(galaxy.home, 0.0)
			val centre = toDegrees(atan2(home[0], -home[2])).toFloat()
			val bright = HashMap<String, Double>()
			for ((name, yaw, pitch) in listOf(Triple("centre", 0f, 0f), Triple("right", 90f, 0f), Triple("out", 180f, 0f), Triple("left", 270f, 0f), Triple("up", 0f, -90f))) {
				runOnClient { it.player!!.yRot = centre + yaw; it.player!!.xRot = pitch }
				waitTicks(10)
				bright[name] = fraction(takeScreenshot("gas_sky_$name")) { r, g, b -> r + g + b > 240 }
			}
			CreateAstronautics.LOGGER.info("Gas and dust: how much of the sky is bright: {}", bright)
			check(bright.getValue("centre") > 0.015) { "no band toward the galaxy's middle: $bright" }
			check(bright.getValue("up") < 0.5 * bright.getValue("centre")) { "as bright out of the galaxy's plane as in it: $bright" }

			fun map(of: Galaxy, name: String, x: Double, y: Double, z: Double, far: Double, pitch: Double) {
				runOnClient { (it.screen as GalaxyMapScreen).look(x, y, z, far, pitch) }
				for (i in 0 until 400) {
					if (computeOnClient { GalaxyGas.shows(of) }) break
					waitTick()
				}
				waitTicks(40)
				takeScreenshot("gas_map_$name")
			}
			runOnClient { it.setScreen(GalaxyMapScreen(galaxy)) }
			map(galaxy, "above", 0.0, 0.0, 0.0, 2.2 * galaxy.radius, 1.5)
			map(galaxy, "tilted", 0.0, 0.0, 0.0, 1.8 * galaxy.radius, 0.5)
			map(galaxy, "edge", 0.0, 0.0, 0.0, 1.8 * galaxy.radius, 0.03)
			map(galaxy, "arm", home[0], home[1], home[2], 0.5 * galaxy.radius, 0.6)
			map(galaxy, "home", home[0], home[1], home[2], 40.0, 0.5)
			for (preset in listOf(GalaxyPresets.GRAND_DESIGN, GalaxyPresets.FLOCCULENT, GalaxyPresets.RING, GalaxyPresets.IRREGULAR, GalaxyPresets.ELLIPTICAL)) {
				val other = Galaxy(GalaxyParameters(galaxy.seed, preset))
				runOnClient { it.setScreen(GalaxyMapScreen(other)) }
				map(other, preset.id, 0.0, 0.0, 0.0, 2.0 * other.radius, 0.9)
			}
			runOnClient { it.setScreen(null) }
		}
	}
}
