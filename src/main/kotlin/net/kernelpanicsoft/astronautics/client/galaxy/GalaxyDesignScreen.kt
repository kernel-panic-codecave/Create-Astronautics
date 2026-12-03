package net.kernelpanicsoft.astronautics.client.galaxy

import net.kernelpanicsoft.astronautics.physics.galaxy.ComponentKind
import net.kernelpanicsoft.astronautics.physics.galaxy.ComponentKinds
import net.kernelpanicsoft.astronautics.physics.galaxy.DesignComponent
import net.kernelpanicsoft.astronautics.physics.galaxy.Galaxy
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyDesign
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyParameters
import net.kernelpanicsoft.astronautics.physics.galaxy.GalaxyPresets
import net.kernelpanicsoft.astronautics.physics.galaxy.Param
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.ContainerObjectSelectionList
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.ObjectSelectionList
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.narration.NarratableEntry
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * A galaxy's design, edited (Galaxy Settings, Customize): its components on the left (each a kind and its share of
 * the stars; added by kind, removed, moved), the chosen one's numbers on the right as sliders, and a preview on the
 * galaxy map ([seed], [stars]). Done hands the design to [done].
 */
class GalaxyDesignScreen(
	private val parent: Screen,
	design: GalaxyDesign,
	private val seed: Long,
	private val stars: Double,
	private val done: (GalaxyDesign) -> Unit,
) : Screen(Component.translatable("createWorld.create_astronautics.galaxy.design.title")) {
	private val components = design.components.toMutableList()
	private var chosen = 0
	private var adding: ComponentKind = ComponentKinds.DISK
	private lateinit var list: ComponentList
	private lateinit var params: ParamList

	private val design: GalaxyDesign get() = GalaxyDesign(components.toList())

	override fun init() {
		val side = 150
		list = addRenderableWidget(ComponentList(side, height - 32 - 88))
		list.x = 10
		params = addRenderableWidget(ParamList(width - side - 30, height - 32 - 40))
		params.x = side + 20
		val y = height - 84
		addRenderableWidget(CycleButton.builder<ComponentKind> { kindName(it) }
			.withValues(ComponentKinds.all.toList())
			.withInitialValue(adding)
			.create(10, y, side, 20, Component.translatable("createWorld.create_astronautics.galaxy.design.kind")) { _, kind -> adding = kind })
		addRenderableWidget(Button.builder(Component.translatable("createWorld.create_astronautics.galaxy.design.add")) {
			components += DesignComponent(adding, 0.2, adding.values())
			select(components.size - 1)
		}.bounds(10, y + 24, 72, 20).build())
		addRenderableWidget(Button.builder(Component.translatable("createWorld.create_astronautics.galaxy.design.remove")) {
			if (components.size > 1) {
				components.removeAt(chosen)
				select(chosen.coerceAtMost(components.size - 1))
			}
		}.bounds(88, y + 24, 72, 20).build())
		addRenderableWidget(Button.builder(Component.translatable("createWorld.create_astronautics.galaxy.design.up")) { move(-1) }.bounds(10, y + 48, 72, 20).build())
		addRenderableWidget(Button.builder(Component.translatable("createWorld.create_astronautics.galaxy.design.down")) { move(1) }.bounds(88, y + 48, 72, 20).build())
		val bottom = height - 28
		val third = (width - side - 30 - 8) / 3
		addRenderableWidget(Button.builder(Component.translatable("createWorld.create_astronautics.galaxy.preview")) {
			minecraft?.setScreen(GalaxyMapScreen(Galaxy(GalaxyParameters(seed, GalaxyPresets.custom(design), stars)), this))
		}.bounds(side + 20, bottom, third, 20).build())
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE) {
			done(design)
		}.bounds(side + 24 + third, bottom, third, 20).build())
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL) { onClose() }.bounds(side + 28 + 2 * third, bottom, third, 20).build())
		select(chosen.coerceIn(0, components.size - 1))
	}

	private fun move(by: Int) {
		val to = chosen + by
		if (to !in components.indices) return
		val c = components.removeAt(chosen)
		components.add(to, c)
		select(to)
	}

	private fun select(index: Int) {
		chosen = index
		list.refresh()
		params.refresh()
	}

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		super.render(graphics, mouseX, mouseY, partialTick)
		graphics.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF)
	}

	override fun onClose() {
		minecraft?.setScreen(parent)
	}

	/** The components: each its kind and share of the stars (of all the components' together). */
	private inner class ComponentList(width: Int, height: Int) : ObjectSelectionList<ComponentList.Entry>(minecraft!!, width, height, 32, 20) {
		fun refresh() {
			clearEntries()
			for (i in components.indices) addEntry(Entry(i))
			setSelected(children().getOrNull(chosen))
		}

		override fun getRowWidth(): Int = width - 12

		override fun getScrollbarPosition(): Int = x + width - 6

		inner class Entry(private val index: Int) : ObjectSelectionList.Entry<Entry>() {
			override fun render(graphics: GuiGraphics, index: Int, top: Int, left: Int, width: Int, height: Int, mouseX: Int, mouseY: Int, hovering: Boolean, partialTick: Float) {
				val c = components[this.index]
				val total = components.sumOf { it.weight }.coerceAtLeast(1e-9)
				graphics.drawString(font, kindName(c.kind), left + 3, top + 2, 0xFFFFFF)
				graphics.drawString(font, "${(100.0 * c.weight / total).roundToInt()}%", left + width - 30, top + 2, 0xA0A0A0)
			}

			override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
				select(index)
				return true
			}

			override fun getNarration(): Component = kindName(components[index].kind)
		}
	}

	/** The chosen component's share and numbers, a slider each. */
	private inner class ParamList(width: Int, height: Int) : ContainerObjectSelectionList<ParamList.Row>(minecraft!!, width, height, 32, 24) {
		fun refresh() {
			clearEntries()
			val c = components.getOrNull(chosen) ?: return
			addEntry(Row(Slider(SHARE, c.weight) { v -> components[chosen] = components[chosen].withWeight(v); list.refresh() }))
			for (p in c.kind.params) {
				addEntry(Row(Slider(p, c.values[p.id] ?: p.default) { v -> components[chosen] = components[chosen].with(p.id, v) }))
			}
			scrollAmount = 0.0
		}

		override fun getRowWidth(): Int = width - 20

		override fun getScrollbarPosition(): Int = x + width - 6

		inner class Row(private val slider: Slider) : ContainerObjectSelectionList.Entry<Row>() {
			override fun render(graphics: GuiGraphics, index: Int, top: Int, left: Int, width: Int, height: Int, mouseX: Int, mouseY: Int, hovering: Boolean, partialTick: Float) {
				slider.x = left
				slider.y = top
				slider.width = width
				slider.render(graphics, mouseX, mouseY, partialTick)
			}

			override fun children(): List<GuiEventListener> = listOf(slider)

			override fun narratables(): List<NarratableEntry> = listOf(slider)
		}
	}

	/** A slider over [param]'s range (log or linear; whole numbers rounded), calling [set] as it moves. */
	private inner class Slider(private val param: Param, value: Double, private val set: (Double) -> Unit) :
		AbstractSliderButton(0, 0, 200, 20, Component.empty(), 0.0) {
		init {
			this.value = toSlider(value)
			updateMessage()
		}

		private fun toSlider(v: Double): Double =
			if (param.log) (ln(v / param.min) / ln(param.max / param.min)).coerceIn(0.0, 1.0) else ((v - param.min) / (param.max - param.min)).coerceIn(0.0, 1.0)

		private fun fromSlider(): Double = param.clamp(if (param.log) param.min * exp(value * ln(param.max / param.min)) else param.min + value * (param.max - param.min))

		override fun updateMessage() {
			val v = fromSlider()
			val shown = if (param.whole) "%d".format(v.roundToInt()) else if (v >= 10.0) "%.0f".format(v) else "%.3g".format(v)
			message = Component.translatable("galaxy.create_astronautics.param.${param.id}").append(": $shown")
		}

		override fun applyValue() = set(fromSlider())
	}

	companion object {
		/** A component's share of the stars, as a slider's (its weight against the others'). */
		private val SHARE = Param("share", 0.5, 0.0, 1.0)

		fun kindName(kind: ComponentKind): Component = Component.translatable("galaxy.create_astronautics.component.${kind.id}")
	}
}
