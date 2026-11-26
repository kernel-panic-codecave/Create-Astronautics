package net.kernelpanicsoft.relativity.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.kernelpanicsoft.relativity.CreateRelativity
import net.kernelpanicsoft.relativity.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.relativity.client.galaxy.GalaxySettingsScreen
import net.kernelpanicsoft.relativity.galaxy.GalaxyCreation
import net.kernelpanicsoft.relativity.galaxy.GalaxyWorld
import net.kernelpanicsoft.relativity.physics.galaxy.GalaxyPresets
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.tabs.TabNavigationBar
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen
import net.minecraft.network.chat.contents.TranslatableContents

/**
 * A new world's galaxy settings: Create World's More tab has the Galaxy Settings button, its screen and the map's
 * preview show (screenshots), and a world made with a galaxy chosen gets that galaxy (sent to the client on joining).
 */
@Suppress("unused")
class GalaxySettingsClientTest {
	@ClientGameTest
	fun ClientGameTestContext.galaxySettings() {
		if (!ClientTestInput.selected("galaxySettings")) return
		runOnClient { ClientTestInput.lock(it) }
		val before = computeOnClient { it.screen }
		try {
			waitTicks(20)
			runOnClient { CreateWorldScreen.openFresh(it, it.screen) }
			waitTicks(40)
			// (The More tab: its bar's third.)
			runOnClient {
				val screen = it.screen as CreateWorldScreen
				val bar = CreateWorldScreen::class.java.declaredFields.first { field -> field.type == TabNavigationBar::class.java }
					.apply { isAccessible = true }.get(screen) as TabNavigationBar
				bar.selectTab(2, false)
			}
			waitTicks(10)
			takeScreenshot("create_world_more")
			val button = computeOnClient {
				(it.screen as CreateWorldScreen).children().filterIsInstance<Button>()
					.firstOrNull { b -> (b.message.contents as? TranslatableContents)?.key == "createWorld.create_relativity.galaxy" }
			} ?: error("no Galaxy Settings button on the More tab")
			runOnClient { button.onPress() }
			waitTicks(10)
			check(computeOnClient { it.screen is GalaxySettingsScreen }) { "the button didn't open the galaxy settings" }
			takeScreenshot("galaxy_settings")
			val preview = computeOnClient {
				it.screen!!.children().filterIsInstance<Button>()
					.first { b -> (b.message.contents as? TranslatableContents)?.key == "createWorld.create_relativity.galaxy.preview" }
			}
			runOnClient { preview.onPress() }
			waitTicks(120)
			check(computeOnClient { it.screen is GalaxyMapScreen }) { "the preview didn't open the map" }
			takeScreenshot("galaxy_settings_preview")
			runOnClient { it.screen!!.onClose() }
			waitTicks(5)
			check(computeOnClient { it.screen is GalaxySettingsScreen }) { "closing the preview didn't go back to the settings" }
		} finally {
			// (Back to the screen it was on, whatever failed.)
			runOnClient { it.setScreen(before) }
			runOnClient { ClientTestInput.unlock(it) }
		}

		// (A world made with a ring galaxy of 50,000 stars.)
		val world = worldBuilder().adjustSettings {
			it.name = ClientTestCleanup.WORLD_NAME
			GalaxyCreation.preset = GalaxyPresets.RING
			GalaxyCreation.stars = 5e4
		}.create()
		val save = world.saveDirectory
		try {
			while (atLength { it.level == null || it.player == null }) Thread.sleep(500)
			for (i in 0 until 200) {
				if (computeOnClient { GalaxyWorld.client != null }) break
				waitTick()
			}
			val parameters = computeOnClient { GalaxyWorld.client?.parameters } ?: error("the client wasn't sent the galaxy")
			CreateRelativity.LOGGER.info("Galaxy settings: the new world's galaxy is {}, {} stars", parameters.preset.id, parameters.stars)
			check(parameters.preset == GalaxyPresets.RING) { "the world's galaxy is ${parameters.preset.id}, not ring" }
			check(parameters.stars == 5e4) { "the world's galaxy has ${parameters.stars} stars, not 50000" }
		} finally {
			world.close()
			if (save.parent?.fileName?.toString() == "saves") save.toFile().deleteRecursively()
		}
	}
}
