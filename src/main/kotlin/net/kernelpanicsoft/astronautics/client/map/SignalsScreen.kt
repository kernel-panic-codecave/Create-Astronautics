package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.trip.Craft
import net.kernelpanicsoft.astronautics.content.flight.trip.Signal
import net.kernelpanicsoft.astronautics.content.flight.trip.Signals
import net.kernelpanicsoft.astronautics.content.flight.trip.Trips
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW
import kotlin.math.roundToInt

/**
 * How a computer's craft goes over short trips ([Signals]): by orbit, on wheels or by air, how fast and high; and which redstone link frequency each of its signals goes
 * out on: a slot clicked, then an item in the player's own inventory below, which isn't used up; right clicked, it's emptied.
 */
class SignalsScreen(private val computer: FlightComputerBlockEntity) : MapPanel(null, Component.translatable("map.astronautics.signals"), 200, 226) {
	private var craft = computer.signals.craft
	private var speed = computer.signals.speed
	private var high = computer.signals.height
	private val items = computer.signals.links.flatMap { listOf(it.first, it.second) }.toTypedArray()
	private var picked = 0

	override fun init() {
		fun name(key: String) = Component.translatable("map.astronautics.signals.$key")
		addRenderableWidget(CycleButton.builder<Craft> { name("craft.${it.name.lowercase()}") }.withValues(Craft.entries).withInitialValue(craft).create(left + 8, top + 21, 184, 20, name("craft")) { _, it -> craft = it; rebuildWidgets() })
		if (craft != Craft.ROCKET) {
			val both = craft == Craft.PLANE
			slider(left + 8, if (both) 91 else 184, speed / MOST.toDouble(), { speed = (it * MOST).roundToInt() }) { Component.translatable("options.generic_value", name("speed"), if (speed == 0) name("speed.own") else Component.translatable("map.astronautics.signals.speed.set", speed)) }
			val heights = Signals.HEIGHTS
			if (both) slider(left + 101, 91, (high - heights.first) / (heights.last - heights.first).toDouble(), { high = heights.first + (it * (heights.last - heights.first) / 5).roundToInt() * 5 }) { Component.translatable("options.generic_value", name("height"), high) }
		}
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE) { onClose() }.bounds(left + 8, top + 200, 184, 20).build())
	}

	private fun slider(x: Int, wide: Int, at: Double, set: (Double) -> Unit, words: () -> Component) = addRenderableWidget(object : AbstractSliderButton(x, top + 44, wide, 20, Component.empty(), at) {
		init { updateMessage() }
		override fun updateMessage() { message = words() }
		override fun applyValue() = set(value)
	})

	private val shows get() = craft != Craft.ROCKET

	/** Where the [n]th slot for an item is (two a signal, three signals a column), and the player's own [n]th. */
	fun slot(n: Int): Pair<Int, Int> = (left + 53 + n / 6 * 95 + n % 2 * 20) to (top + 70 + n / 2 % 3 * 20)
	fun own(n: Int): Pair<Int, Int> = (left + 19 + n % 9 * 18) to (top + 136 + (if (n < 9) 3 else n / 9 - 1) * 15 + if (n < 9) 1 else 0)
	private fun on(at: Pair<Int, Int>, x: Double, y: Double, size: Int) = x >= at.first && x < at.first + size && y >= at.second && y < at.second + size

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		super.render(graphics, mouseX, mouseY, partialTick)
		if (!shows) return
		for (signal in Signal.entries) {
			val n = signal.ordinal * 2
			val (x, y) = slot(n)
			// (A car has no use for up and down.)
			val used = craft == Craft.PLANE || signal != Signal.UP && signal != Signal.DOWN
			val words = Component.translatable("map.astronautics.signals.${signal.name.lowercase()}")
			graphics.drawString(font, words, x - 4 - font.width(words), y + 5, if (used) 0xFFE0E0E0.toInt() else 0xFF707880.toInt())
			for (k in n..n + 1) {
				val at = slot(k)
				graphics.fill(at.first, at.second, at.first + 18, at.second + 18, if (k == picked) MapLook.AMBER else MapLook.STEEL)
				graphics.fill(at.first + 1, at.second + 1, at.first + 17, at.second + 17, MapLook.BLACK)
				graphics.renderItem(items[k], at.first + 1, at.second + 1)
			}
		}
		for (n in 0 until 36) {
			val (x, y) = own(n)
			graphics.fill(x, y, x + 16, y + 14, 0x50000000)
			graphics.pose().pushPose()
			graphics.pose().translate(x + 1.0, y.toDouble(), 0.0); graphics.pose().scale(0.875f, 0.875f, 0.875f)
			graphics.renderItem(mine(n), 0, 0)
			graphics.pose().popPose()
		}
		val over = items.indices.firstOrNull { on(slot(it), mouseX.toDouble(), mouseY.toDouble(), 18) }?.let { items[it] } ?: (0 until 36).firstOrNull { on(own(it), mouseX.toDouble(), mouseY.toDouble(), 15) }?.let(::mine)
		if (over?.isEmpty == false) graphics.renderTooltip(font, over, mouseX, mouseY)
	}

	private fun mine(n: Int): ItemStack = minecraft?.player?.inventory?.getItem(n) ?: ItemStack.EMPTY

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
		if (shows) {
			items.indices.firstOrNull { on(slot(it), mouseX, mouseY, 18) }?.let { picked = it; if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) items[it] = ItemStack.EMPTY; return true }
			(0 until 36).firstOrNull { on(own(it), mouseX, mouseY, 15) }?.let { n -> if (!mine(n).isEmpty) { items[picked] = mine(n).copyWithCount(1); picked = (picked + 1) % items.size }; return true }
		}
		return super.mouseClicked(mouseX, mouseY, button)
	}

	/** Set as it's closed, whichever way. */
	override fun removed() {
		super.removed()
		AstronauticsNetwork.toServer(Trips.Set(computer.blockPos.asLong(), craft.name, speed, high, items.map { if (it.isEmpty) "" else BuiltInRegistries.ITEM.getKey(it.item).toString() }))
	}

	private companion object { const val MOST = 60 }
}
