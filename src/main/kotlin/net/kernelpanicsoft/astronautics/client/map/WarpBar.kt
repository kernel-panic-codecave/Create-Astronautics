package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.InputConstants
import net.kernelpanicsoft.astronautics.client.flight.FlightWords
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.space.LocalFrames
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.TimeWarp
import net.minecraft.client.DeltaTracker
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW

/**
 * Time warp's controls ([TimeWarp]): on the system's map, an arrow for each step it may run at, lit as far as it's asked for, and how fast
 * it's really going under them; over the world, that alone while it runs. Its keys are KSP's: , and . a step down and up, / none.
 */
object WarpBar {
	private const val CATEGORY = "key.categories.astronautics.map"
	val FASTER = KeyMapping("key.astronautics.warp_faster", GLFW.GLFW_KEY_PERIOD, CATEGORY)
	val SLOWER = KeyMapping("key.astronautics.warp_slower", GLFW.GLFW_KEY_COMMA, CATEGORY)
	val NONE = KeyMapping("key.astronautics.warp_none", InputConstants.UNKNOWN.value, CATEGORY)

	/** How long why it's stopped is told (ms). */
	private const val TELLS = 6000L

	private const val WIDE = 132
	private const val HIGH = 40
	private const val STEP = 19
	private const val ROW = 17
	private val LIT = 0xFFFFB84D.toInt()

	private var left = 0
	private var top = 0

	/** Whether there's any warping to be done here: in space, falling. */
	private fun here(): Boolean = Minecraft.getInstance().level?.let { LocalFrames.clientFrame(it.dimension()) } != null

	/** Which of the steps is asked for. */
	private fun step(): Int = TimeWarp.STEPS.indexOfLast { it <= TimeWarp.told.asked + 0.5 }.coerceAtLeast(0)

	fun set(step: Int) {
		if (here()) AstronauticsNetwork.toServer(TimeWarp.Ask(TimeWarp.STEPS[step.coerceIn(TimeWarp.STEPS.indices)]))
	}

	/** Its keys, pressed over the world. */
	fun tick() {
		while (FASTER.consumeClick()) set(step() + 1)
		while (SLOWER.consumeClick()) set(step() - 1)
		while (NONE.consumeClick()) set(0)
	}

	/** The same, pressed on the map; whether it was one. */
	fun key(keyCode: Int, scanCode: Int): Boolean {
		if (!here()) return false
		when {
			FASTER.matches(keyCode, scanCode) -> set(step() + 1)
			SLOWER.matches(keyCode, scanCode) -> set(step() - 1)
			NONE.matches(keyCode, scanCode) -> set(0)
			else -> return false
		}
		return true
	}

	private fun pace(): Component {
		val pace = Minecraft.getInstance().level?.let { SpaceClock.pace(it) } ?: 1.0
		return Component.translatable("map.astronautics.warp.pace", if (pace < 9.95 && pace > 1.0) "%.1f".format(pace) else "%,.0f".format(pace))
	}

	/** Why it's slower than asked for, or has stopped; null once that's been told. */
	private fun why(): Component? {
		val told = TimeWarp.told
		if (told.held == TimeWarp.Held.NONE || told.asked <= 1.0 && System.currentTimeMillis() - TimeWarp.toldAt > TELLS) return null
		return Component.translatable("map.astronautics.warp." + told.held.name.lowercase())
	}

	/** On the system's map, down in its right corner. */
	fun draw(graphics: GuiGraphics, width: Int, height: Int, mouseX: Int, mouseY: Int) {
		if (!here()) { left = width; return }
		val font = Minecraft.getInstance().font
		left = width - WIDE - 6
		top = height - HIGH - 6
		MapLook.panel(graphics, left, top, WIDE, HIGH)
		val asked = step()
		val over = at(mouseX.toDouble(), mouseY.toDouble())
		for (n in TimeWarp.STEPS.indices) {
			val x = left + 9 + n * STEP
			val colour = if (n == over) 0xFFFFFFFF.toInt() else if (n in (if (asked == 0) 0..0 else 1..asked)) LIT else MapLook.STEEL
			// (None: the bar the arrows start from.)
			if (n == 0) { graphics.fill(x + 3, top + 7, x + 5, top + ROW + 1, colour); graphics.fill(x + 7, top + 7, x + 9, top + ROW + 1, colour) }
			else for (k in 0 until 6) graphics.fill(x + 3 + k, top + 7 + k, x + 4 + k, top + ROW + 1 - k, colour)
		}
		val y = top + ROW + 7
		val told = over?.let { Component.translatable("map.astronautics.warp.pace", "%,.0f".format(TimeWarp.STEPS[it])) } ?: pace()
		graphics.drawString(font, Component.translatable("map.astronautics.warp"), left + 9, y, 0xFFA8B4C0.toInt())
		graphics.drawString(font, told, left + WIDE - 9 - font.width(told), y, if (over == null && asked > 0) LIT else 0xFFE8EEF4.toInt())
		why()?.let { MapLook.strip(graphics, minOf(left + WIDE / 2, width - 6 - font.width(it) / 2), top - 14, it, 0xFFB84D) }
	}

	private fun at(px: Double, py: Double): Int? = ((px - left - 6) / STEP).toInt().takeIf { px >= left + 6 && it in TimeWarp.STEPS.indices && py >= top + 4 && py < top + ROW + 4 }

	/** Clicked on the map; whether it was on this. */
	fun pressed(px: Double, py: Double): Boolean {
		if (!here() || px < left || px >= left + WIDE || py < top || py >= top + HIGH) return false
		at(px, py)?.let(::set)
		return true
	}

	/** Where step [n]'s arrow is (tests). */
	fun shown(n: Int): Pair<Double, Double> = left + 9.0 + n * STEP + 6 to top + 12.0

	/** Over the world, as it runs, and as it's stopped. */
	@Suppress("UNUSED_PARAMETER")
	fun render(graphics: GuiGraphics, delta: DeltaTracker) {
		val game = Minecraft.getInstance()
		if (game.options.hideGui || game.screen is MapScreen || !here()) return
		val why = why()
		val running = TimeWarp.told.asked > 1.0
		if (!running && why == null) return
		val x = graphics.guiWidth() / 2
		if (running) MapLook.strip(graphics, x, 7, Component.translatable("map.astronautics.warp.running", pace(), FlightWords.date(SpaceClock.seconds(game.level!!))), 0xFFB84D)
		why?.let { MapLook.strip(graphics, x, if (running) 21 else 7, it) }
	}
}
