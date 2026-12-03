package net.kernelpanicsoft.astronautics.client.galaxy

import net.kernelpanicsoft.astronautics.galaxy.GalaxyCreation
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPreset
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.level.levelgen.WorldOptions
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * A new world's galaxy (Create World, More, Galaxy Settings): its type, how many stars it has (its size follows, the
 * stars' spacing kept), and a preview of it on the galaxy map (with the seed typed in, or seed 0 while it's random).
 * Done keeps the choice for the world being made (GalaxyCreation).
 */
class GalaxySettingsScreen(private val parent: CreateWorldScreen) : Screen(Component.translatable("createWorld.create_astronautics.galaxy.title")) {
	private var preset: GalaxyPreset = GalaxyCreation.preset
	private var stars: Double = GalaxyCreation.stars
	/** The player's own design, once they've made one (Customize): one more choice of type. */
	private var custom: GalaxyPreset? = GalaxyCreation.preset.takeIf { it.custom }

	override fun init() {
		val left = width / 2 - 155
		var y = height / 4
		addRenderableWidget(CycleButton.builder<GalaxyPreset> { name(it) }
			.withValues(GalaxyPresets.ALL + listOfNotNull(custom))
			.withInitialValue(preset)
			.withTooltip { Tooltip.create(description(it)) }
			.create(left, y, 310, 20, Component.translatable("createWorld.create_astronautics.galaxy.preset")) { _, value -> preset = value })
		y += 24
		addRenderableWidget(StarsSlider(left, y, 310))
		// (Under it the radius line, then the preview.)
		y += 48
		addRenderableWidget(Button.builder(Component.translatable("createWorld.create_astronautics.galaxy.customize")) {
			// (The design to start from: the type chosen's, a preset's or the player's own.)
			minecraft?.setScreen(GalaxyDesignScreen(this, preset.design, seed(), stars) { design ->
				custom = GalaxyPresets.custom(design)
				preset = custom!!
				minecraft?.setScreen(this)
			})
		}.bounds(left, y, 150, 20).build())
		addRenderableWidget(Button.builder(Component.translatable("createWorld.create_astronautics.galaxy.preview")) {
			minecraft?.setScreen(GalaxyMapScreen(Galaxy(GalaxyParameters(seed(), preset, stars)), this))
		}.bounds(width / 2 + 5, y, 150, 20).build())
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE) {
			GalaxyCreation.preset = preset
			GalaxyCreation.stars = stars
			onClose()
		}.bounds(left, height - 28, 150, 20).build())
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL) { onClose() }.bounds(width / 2 + 5, height - 28, 150, 20).build())
	}

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		super.render(graphics, mouseX, mouseY, partialTick)
		graphics.drawCenteredString(font, title, width / 2, 20, 0xFFFFFF)
		val radius = GalaxyParameters(0L, preset, stars).radius
		graphics.drawCenteredString(font, Component.translatable("createWorld.create_astronautics.galaxy.size", "%,d".format(radius.roundToLong())),
			width / 2, height / 4 + 52, 0xA0A0A0)
	}

	override fun onClose() {
		minecraft?.setScreen(parent)
	}

	/** The seed the world will have, if typed in (else 0: a random seed isn't drawn until the world's made). */
	private fun seed(): Long = WorldOptions.parseSeed(parent.uiState.seed).orElse(0L)

	/** The star count, on a log scale from [GalaxyCreation.MIN_STARS] to the Milky Way's. */
	private inner class StarsSlider(x: Int, y: Int, width: Int) :
		AbstractSliderButton(x, y, width, 20, Component.empty(), (log10(stars) - LOW) / (HIGH - LOW)) {
		init {
			updateMessage()
		}

		override fun updateMessage() {
			message = Component.translatable("createWorld.create_astronautics.galaxy.stars", count(stars))
		}

		override fun applyValue() {
			// (Rounded to two significant figures: round numbers.)
			val raw = 10.0.pow(LOW + value * (HIGH - LOW))
			val step = 10.0.pow(floor(log10(raw)) - 1)
			stars = ((raw / step).roundToLong() * step).coerceIn(GalaxyCreation.MIN_STARS, GalaxyPresets.MILKY_WAY_STARS)
		}
	}

	companion object {
		private val LOW = log10(GalaxyCreation.MIN_STARS)
		private val HIGH = log10(GalaxyPresets.MILKY_WAY_STARS)

		fun name(preset: GalaxyPreset): Component = Component.translatable("galaxy.create_astronautics.preset.${preset.id}")

		fun description(preset: GalaxyPreset): Component = Component.translatable("galaxy.create_astronautics.preset.${preset.id}.description")

		/** [stars] as words: thousand, million, billion. */
		private fun count(stars: Double): Component = when {
			stars >= 1e9 -> Component.translatable("createWorld.create_astronautics.galaxy.billion", "%.3g".format(stars / 1e9))
			stars >= 1e6 -> Component.translatable("createWorld.create_astronautics.galaxy.million", "%.3g".format(stars / 1e6))
			else -> Component.literal("%,d".format(stars.roundToLong()))
		}
	}
}
