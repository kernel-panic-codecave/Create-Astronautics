package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.ClientGameTest
import net.kernelpanicsoft.archie.gametest.ClientGameTestContext
import net.minecraft.network.chat.CommonComponents
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.Minecraft
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyDesign
import net.kernelpanicsoft.astronautics.physics.galaxy.ComponentKinds
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyDesignScreen
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.world.PlanetLand
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxyMapScreen
import net.kernelpanicsoft.astronautics.client.galaxy.GalaxySettingsScreen
import net.kernelpanicsoft.astronautics.galaxy.GalaxyCreation
import net.kernelpanicsoft.astronautics.galaxy.GalaxyWorld
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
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
	private fun button(minecraft: Minecraft, key: String): Button = minecraft.screen!!.children().filterIsInstance<Button>()
		.first { b -> (b.message.contents as? TranslatableContents)?.key == key }

	@ClientGameTest
	fun ClientGameTestContext.galaxySettings() {
		if (!ClientTestInput.selected("galaxySettings")) return
		runOnClient { ClientTestInput.lock(it) }
		val before = computeOnClient { it.screen }
		try {
			waitTicks(20)
			runOnClient { CreateWorldScreen.openFresh(it, it.screen) }
			waitTicks(40)
			// (The Realistic world type's already chosen, and what the world would be made of.)
			val (chosen, ground) = computeOnClient { mc ->
				val state = (mc.screen as CreateWorldScreen).uiState
				state.worldType.preset()?.unwrapKey()?.orElse(null) to (state.settings.selectedDimensions().overworld() as? NoiseBasedChunkGenerator)?.generatorSettings()?.unwrapKey()?.orElse(null)
			}
			check(chosen == PlanetLand.PRESET && ground == PlanetLand.SETTINGS) { "a new world's type is $chosen, its ground $ground, not Realistic" }
			// (The World tab, that shows it; then the More tab: its bar's third.)
			runOnClient {
				val screen = it.screen as CreateWorldScreen
				val bar = CreateWorldScreen::class.java.declaredFields.first { field -> field.type == TabNavigationBar::class.java }
					.apply { isAccessible = true }.get(screen) as TabNavigationBar
				bar.selectTab(1, false)
			}
			waitTicks(10)
			takeScreenshot("create_world_type")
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
					.firstOrNull { b -> (b.message.contents as? TranslatableContents)?.key == "createWorld.astronautics.galaxy" }
			} ?: error("no Galaxy Settings button on the More tab")
			runOnClient { button.onPress() }
			waitTicks(10)
			check(computeOnClient { it.screen is GalaxySettingsScreen }) { "the button didn't open the galaxy settings" }
			takeScreenshot("galaxy_settings")
			val preview = computeOnClient {
				it.screen!!.children().filterIsInstance<Button>()
					.first { b -> (b.message.contents as? TranslatableContents)?.key == "createWorld.astronautics.galaxy.preview" }
			}
			runOnClient { preview.onPress() }
			waitTicks(120)
			check(computeOnClient { it.screen is GalaxyMapScreen }) { "the preview didn't open the map" }
			takeScreenshot("galaxy_settings_preview")
			runOnClient { it.screen!!.onClose() }
			waitTicks(5)
			check(computeOnClient { it.screen is GalaxySettingsScreen }) { "closing the preview didn't go back to the settings" }
			// (Customize: the design editor on the type's design; a component added; Done back, the type now Custom.)
			runOnClient { button(it, "createWorld.astronautics.galaxy.customize").onPress() }
			waitTicks(10)
			check(computeOnClient { it.screen is GalaxyDesignScreen }) { "Customize didn't open the design editor" }
			takeScreenshot("galaxy_design")
			runOnClient { button(it, "createWorld.astronautics.galaxy.design.add").onPress() }
			waitTicks(5)
			takeScreenshot("galaxy_design_added")
			runOnClient { it.screen!!.children().filterIsInstance<Button>().first { b -> b.message == CommonComponents.GUI_DONE }.onPress() }
			waitTicks(5)
			check(computeOnClient { it.screen is GalaxySettingsScreen }) { "Done didn't go back to the settings" }
			val type = computeOnClient { it.screen!!.children().filterIsInstance<CycleButton<*>>().first().message.string }
			check(type.contains("Custom")) { "the type isn't Custom after customizing: $type" }
		} finally {
			// (Back to the screen it was on, whatever failed.)
			runOnClient { it.setScreen(before) }
			runOnClient { ClientTestInput.unlock(it) }
		}

		// (A world made with a ring galaxy of 50,000 stars; then one of a design of its own: a ring of another radius.)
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
			CreateAstronautics.LOGGER.info("Galaxy settings: the new world's galaxy is {}, {} stars", parameters.preset.id, parameters.stars)
			check(parameters.preset == GalaxyPresets.RING) { "the world's galaxy is ${parameters.preset.id}, not ring" }
			check(parameters.stars == 5e4) { "the world's galaxy has ${parameters.stars} stars, not 50000" }
		} finally {
			world.close()
			if (save.parent?.fileName?.toString() == "saves") save.toFile().deleteRecursively()
		}
		val design = GalaxyDesign(GalaxyPresets.RING.design.components.map { c -> if (c.kind == ComponentKinds.RING) c.with("radius", 0.35) else c })
		val second = worldBuilder().adjustSettings {
			it.name = ClientTestCleanup.WORLD_NAME
			GalaxyCreation.preset = GalaxyPresets.custom(design)
			GalaxyCreation.stars = 5e4
		}.create()
		val secondSave = second.saveDirectory
		try {
			while (atLength { it.level == null || it.player == null }) Thread.sleep(500)
			for (i in 0 until 200) {
				if (computeOnClient { GalaxyWorld.client?.parameters?.preset?.custom == true }) break
				waitTick()
			}
			val parameters = computeOnClient { GalaxyWorld.client?.parameters } ?: error("the client wasn't sent the galaxy")
			CreateAstronautics.LOGGER.info("Galaxy settings: the custom world's galaxy is {}: {}", parameters.preset.id, parameters.preset.design.encode())
			check(parameters.preset.custom && parameters.preset.design.encode() == design.encode()) { "the custom world's galaxy isn't its design" }
		} finally {
			second.close()
			if (secondSave.parent?.fileName?.toString() == "saves") secondSave.toFile().deleteRecursively()
		}

	}
}
