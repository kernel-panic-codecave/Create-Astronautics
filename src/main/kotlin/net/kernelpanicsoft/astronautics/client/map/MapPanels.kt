package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.systems.RenderSystem
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.MapScale
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.MinimapCorner
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.MinimapShape
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component
import org.lwjgl.opengl.GL11
import kotlin.math.roundToInt

/** A small panel over the map (or the world, [parent] null), closed back to it. */
abstract class MapPanel(private val parent: MapScreen?, title: Component, private val wide: Int, private val high: Int) : Screen(title) {
	/** How far to the right of the middle it is. */
	protected open val aside get() = 0
	protected val left get() = (width - wide) / 2 + aside
	protected val middle get() = left + wide / 2
	protected val top get() = (height - high) / 2

	override fun isPauseScreen() = parent?.isPauseScreen() == true
	override fun onClose() { minecraft?.setScreen(parent) }

	override fun init() { parent?.init(minecraft!!, width, height) }

	override fun renderBackground(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		if (parent != null) {
			// (The map behind it, its buttons not lit by the mouse.)
			parent.render(graphics, -1, -1, partialTick)
			graphics.flush()
			// (Words on the map stand a little nearer than what they're on: none through the panel.)
			RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
			graphics.fill(0, 0, width, height, 0x60000000)
		}
		MapLook.panel(graphics, left, top, wide, high)
		graphics.drawCenteredString(font, title, middle, top + 8, 0xFFFFFFA0.toInt())
	}
}

/** A waypoint made ([was] null) or changed: its name, place and colour. */
class WaypointScreen(parent: MapScreen?, private val waypoints: Waypoints, private val was: Waypoint?, from: Waypoint) :
	MapPanel(parent, Component.translatable(if (was == null) "map.astronautics.waypoint.new" else "map.astronautics.waypoint.edit"), 200, 136) {
	private val texts = arrayOf(from.name, from.x.toString(), from.y.toString(), from.z.toString())
	private var colour = from.colour
	private var shown = from.shown
	private lateinit var save: Button

	override fun init() {
		super.init()
		fun box(n: Int, x: Int, y: Int, w: Int, hint: String): EditBox {
			val box = EditBox(font, x, y, w, 18, Component.translatable("map.astronautics.waypoint.$hint"))
			box.setMaxLength(48)
			box.setHint(Component.translatable("map.astronautics.waypoint.$hint"))
			if (n > 0) box.setFilter { text -> text.isEmpty() || text == "-" || text.toIntOrNull() != null }
			box.value = texts[n]
			box.setResponder { texts[n] = it; check() }
			return addRenderableWidget(box)
		}
		val name = box(0, left + 8, top + 22, 184, "name")
		box(1, left + 8, top + 44, 60, "x")
		box(2, left + 70, top + 44, 60, "y")
		box(3, left + 132, top + 44, 60, "z")
		addRenderableWidget(CycleButton.onOffBuilder(shown).create(left + 8, top + 86, 184, 20, Component.translatable("map.astronautics.waypoint.shown")) { _, on -> shown = on })
		save = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE) { done() }.bounds(left + 8, top + 110, if (was == null) 91 else 60, 20).build())
		if (was != null) addRenderableWidget(Button.builder(Component.translatable("map.astronautics.waypoint.delete")) { waypoints.remove(was); onClose() }.bounds(left + 70, top + 110, 60, 20).build())
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL) { onClose() }.bounds(if (was == null) left + 101 else left + 132, top + 110, if (was == null) 91 else 60, 20).build())
		setInitialFocus(name)
		check()
	}

	private fun check() { if (::save.isInitialized) save.active = texts[0].isNotBlank() && texts.drop(1).all { it.toIntOrNull() != null } }

	private fun done() {
		val to = was ?: Waypoint()
		to.name = texts[0].trim(); to.x = texts[1].toInt(); to.y = texts[2].toInt(); to.z = texts[3].toInt()
		to.colour = colour; to.shown = shown
		if (was == null) waypoints.add(to) else waypoints.save()
		onClose()
	}

	private fun swatch(n: Int) = left + 8 + n * 23

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		super.render(graphics, mouseX, mouseY, partialTick)
		for ((n, c) in Waypoints.COLOURS.withIndex()) {
			graphics.fill(swatch(n), top + 66, swatch(n) + 21, top + 82, if (c == colour) 0xFFFFFFFF.toInt() else MapLook.BLACK)
			graphics.fill(swatch(n) + 2, top + 68, swatch(n) + 19, top + 80, MapLook.BLACK or c)
		}
	}

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		if (mouseY >= top + 66 && mouseY < top + 82) Waypoints.COLOURS.forEachIndexed { n, c -> if (mouseX >= swatch(n) && mouseX < swatch(n) + 21) { colour = c; return true } }
		return super.mouseClicked(mouseX, mouseY, button)
	}

	override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
		if ((keyCode == 257 || keyCode == 335) && focused is EditBox && save.active) { done(); return true }
		return super.keyPressed(keyCode, scanCode, modifiers)
	}
}

/** The minimap's settings, off the map's own bar (they're in the mod's config too). */
class MapOptionsScreen(parent: MapScreen) : MapPanel(parent, Component.translatable("map.astronautics.options"), 200, 197) {
	override fun init() {
		super.init()
		val config = AstronauticsConfig.Client.Map
		var row = 0
		fun next() = top + 22 + 21 * row++
		fun name(key: String) = Component.translatable("config.astronautics.map.$key")
		fun toggle(key: String, now: Boolean, set: (Boolean) -> Unit) =
			addRenderableWidget(CycleButton.onOffBuilder(now).create(left + 8, next(), 184, 20, name(key)) { _, on -> set(on) })
		toggle("minimap", config.minimap) { config.minimap = it }
		addRenderableWidget(CycleButton.builder<MinimapShape> { Component.translatable("map.astronautics.shape.${it.name.lowercase()}") }
			.withValues(MinimapShape.entries).withInitialValue(config.minimapShape).create(left + 8, next(), 184, 20, name("minimap_shape")) { _, it -> config.minimapShape = it })
		toggle("minimap_turns", config.minimapTurns) { config.minimapTurns = it }
		addRenderableWidget(CycleButton.builder<MinimapCorner> { Component.translatable("map.astronautics.corner.${it.name.lowercase()}") }
			.withValues(MinimapCorner.entries).withInitialValue(config.minimapCorner).create(left + 8, next(), 184, 20, name("minimap_corner")) { _, it -> config.minimapCorner = it })
		toggle("minimap_text", config.minimapText) { config.minimapText = it }
		val least = AstronauticsConfig.MINIMAP_LEAST; val most = AstronauticsConfig.MINIMAP_MOST
		addRenderableWidget(object : AbstractSliderButton(left + 8, next(), 184, 20, Component.empty(), (config.minimapSize - least) / (most - least).toDouble()) {
			init { updateMessage() }
			private fun size() = least + ((most - least) * value / 2).roundToInt() * 2
			override fun updateMessage() { message = Component.translatable("options.generic_value", name("minimap_size"), size()) }
			override fun applyValue() { config.minimapSize = size() }
		})
		addRenderableWidget(CycleButton.builder<MapScale> { if (it.pixels > 0) Component.literal("${it.pixels}") else Component.translatable("map.astronautics.scale.${it.name.lowercase()}") }
			.withValues(MapScale.entries).withInitialValue(config.scale).create(left + 8, next(), 184, 20, name("scale")) { _, it -> config.scale = it })
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE) { onClose() }.bounds(left + 8, top + 171, 184, 20).build())
	}

	override fun removed() { AstronauticsConfig.Client.save() }
}
