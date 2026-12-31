package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.platform.InputConstants
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.space.LocalFrames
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

	private const val WIDE = 160
	private const val HIGH = 40
	private const val STEP = 16
	private const val ROW = 17
	private val LIT = 0xFFFFB84D.toInt()

	private var left = 0
	private var top = 0

	/** Whether there's any warping to be done here: in space, falling. */
	private fun here(): Boolean = Minecraft.getInstance().level?.let { LocalFrames.clientFrame(it.dimension()) } != null

	/** What's told of the frame you're in; nothing, of one you've left. */
	private fun told(): TimeWarp.Told = TimeWarp.told.let { if (it.frame == 0L || it.frame == Minecraft.getInstance().level?.let { l -> LocalFrames.clientFrame(l.dimension()) }?.id) it else it.copy(asked = 1.0, why = 0) }

	/** The steps there are, as far as the server lets it. */
	private fun steps(): List<Double> = TimeWarp.STEPS.filter { it <= TimeWarp.told.most + 0.5 }

	/** Which of them is asked for. */
	private fun step(): Int = steps().indexOfLast { it <= told().asked + 0.5 }.coerceAtLeast(0)

	fun set(step: Int) {
		val steps = steps()
		if (here()) AstronauticsNetwork.toServer(TimeWarp.Ask(steps[step.coerceIn(steps.indices)]))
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

	/** How many times as fast as everything else the player's ship goes now. */
	fun pace(): Double = Minecraft.getInstance().level?.let { LocalFrames.clientFrame(it.dimension()) }?.pace ?: 1.0

	private fun words(): Component {
		val pace = pace()
		return Component.translatable("map.astronautics.warp.pace", if (pace < 9.95 && pace > 1.0) "%.1f".format(pace) else "%,.0f".format(pace))
	}

	/** Why it's slower than asked for, or has stopped; null once that's been told. */
	private fun why(): Component? {
		val told = told()
		if (told.held == TimeWarp.Held.NONE || told.asked <= 1.0 && System.currentTimeMillis() - TimeWarp.toldAt > TELLS) return null
		return Component.translatable("map.astronautics.warp." + told.held.name.lowercase())
	}

	/** On the system's map, down in its right corner. */
	fun draw(graphics: GuiGraphics, width: Int, height: Int, mouseX: Int, mouseY: Int) {
		val steps = steps()
		if (!here() || steps.size < 2) { left = width; return }
		val font = Minecraft.getInstance().font
		left = width - WIDE - 6
		top = height - HIGH - 6
		MapLook.panel(graphics, left, top, WIDE, HIGH)
		val asked = step()
		val over = at(mouseX.toDouble(), mouseY.toDouble())
		for (n in steps.indices) {
			val x = left + 9 + n * STEP
			val colour = if (n == over) 0xFFFFFFFF.toInt() else if (n <= asked) LIT else MapLook.STEEL
			for (k in 0 until 6) graphics.fill(x + 3 + k, top + 7 + k, x + 4 + k, top + ROW + 1 - k, colour)
		}
		val y = top + ROW + 7
		val told = over?.let { Component.translatable("map.astronautics.warp.pace", "%,.0f".format(steps[it])) } ?: words()
		graphics.drawString(font, Component.translatable("map.astronautics.warp"), left + 9, y, 0xFFA8B4C0.toInt())
		graphics.drawString(font, told, left + WIDE - 9 - font.width(told), y, if (over == null && asked > 0) LIT else 0xFFE8EEF4.toInt())
		why()?.let { MapLook.strip(graphics, minOf(left + WIDE / 2, width - 6 - font.width(it) / 2), top - 14, it, 0xFFB84D) }
	}

	/** What it covers of the map: its left and top, its right and bottom; null if it's not there. */
	fun covers(width: Int, height: Int): DoubleArray? = if (!here() || steps().size < 2) null else doubleArrayOf(width - WIDE - 6.0, height - HIGH - 6.0, width - 6.0, height - 6.0)

	private fun at(px: Double, py: Double): Int? = ((px - left - 6) / STEP).toInt().takeIf { px >= left + 6 && it in steps().indices && py >= top + 4 && py < top + ROW + 4 }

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
		val running = told().asked > 1.0
		if (!running && why == null) return
		val x = graphics.guiWidth() / 2
		if (running) MapLook.strip(graphics, x, 7, Component.translatable("map.astronautics.warp.running", words()), 0xFFB84D)
		why?.let { MapLook.strip(graphics, x, if (running) 21 else 7, it) }
	}
}
