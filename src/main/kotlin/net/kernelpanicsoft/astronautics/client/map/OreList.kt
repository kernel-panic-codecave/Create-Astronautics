package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.world.Ores
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * How common each ore is on a world and at what height there's most of it, as a survey satellite's found: a panel of them, the commonest first, each with
 * a bar; one clicked, how much of it there is at every height ([picked]), till it's clicked again.
 */
class OreList {
	/** The ore whose heights are shown, if any. */
	var picked: String? = null
	private var first = 0
	private var x = 0
	private var top = 0
	private var high = 0
	private var rows = 0
	private var ores = emptyList<Ores.Amount>()

	/** How high it is for [ores], at most [most]. */
	fun high(most: Int, ores: List<Ores.Amount>): Int {
		rows = minOf(ores.size, (most - HEAD - 6) / ROW)
		return if (ores.none { it.id == picked }) HEAD + rows * ROW + 6 else PLOT_TOP + PLOT + 18
	}

	/** Drawn with its left side at [x] and its middle at [y], at most [most] high; what the mouse is over told. */
	fun draw(graphics: GuiGraphics, x: Int, y: Int, most: Int, ores: List<Ores.Amount>, mouseX: Int, mouseY: Int) {
		val one = ores.firstOrNull { it.id == picked }
		this.x = x; this.ores = ores
		high = high(most, ores)
		first = first.coerceIn(0, ores.size - rows)
		top = y - high / 2
		MapLook.panel(graphics, x, top, WIDE, high)
		val told = if (one == null) list(graphics, mouseX, mouseY) else plot(graphics, one, mouseX, mouseY)
		if (told != null) graphics.renderTooltip(Minecraft.getInstance().font, told, mouseX, mouseY)
	}

	private fun list(graphics: GuiGraphics, mouseX: Int, mouseY: Int): Component? {
		val font = Minecraft.getInstance().font
		graphics.drawCenteredString(font, Component.translatable("map.astronautics.ores"), x + WIDE / 2, top + 8, 0xFFFFFFA0.toInt())
		val over = rowAt(mouseX.toDouble(), mouseY.toDouble())
		for (n in 0 until rows) {
			val each = ores[first + n]
			val at = top + HEAD + n * ROW
			if (each === over) graphics.fill(x + 5, at - 2, x + WIDE - 5, at + 9, 0x40FFFFFF)
			graphics.drawString(font, font.plainSubstrByWidth(name(each), 60), x + 8, at, 0xFFFFFFFF.toInt())
			val full = (1 + ln(each.blocks / LEAST) / ln(STEP)).roundToInt().coerceIn(1, STEPS)
			for (k in 0 until STEPS) graphics.fill(x + 71 + k * 4, at + 1, x + 74 + k * 4, at + 7, if (k < full) word(each).colour else 0xFF24324A.toInt())
			val level = "Y ${each.best}"
			graphics.drawString(font, level, x + WIDE - 8 - font.width(level), at, 0xFFA0A0A0.toInt())
		}
		return over?.let { Component.translatable("map.astronautics.ores.each", Ores.called(it.id), word(it).told(), much(it.blocks), it.best) }
	}

	/** How much of [one] there is at every height, the lowest on the left. */
	private fun plot(graphics: GuiGraphics, one: Ores.Amount, mouseX: Int, mouseY: Int): Component? {
		val font = Minecraft.getInstance().font
		val middle = x + WIDE / 2
		graphics.drawCenteredString(font, name(one), middle, top + 8, 0xFFFFFFA0.toInt())
		graphics.drawCenteredString(font, Component.translatable("map.astronautics.ores.much", much(one.blocks)), middle, top + 20, word(one).colour)
		graphics.drawCenteredString(font, Component.translatable("map.astronautics.ores.best", word(one).told(), one.best), middle, top + 31, 0xFFFFFFFF.toInt())
		// (All of the world's ores at the same heights, so one can be told against another.)
		val low = ores.minOf { it.bottom }
		val bands = ores.maxOf { it.bottom + it.levels.size * Ores.BAND }.let { (it - low) / Ores.BAND }
		val left = x + 9; val wide = WIDE - 18
		val foot = top + PLOT_TOP + PLOT
		graphics.fill(left, foot - PLOT, left + wide, foot, 0xFF101828.toInt())
		fun across(height: Int) = left + wide * (height - low) / (bands * Ores.BAND)
		for (height in ceil(low / 64.0).toInt() * 64..low + bands * Ores.BAND step 64) {
			val at = across(height)
			graphics.fill(at, foot - PLOT, at + 1, foot, 0xFF2A3A55.toInt())
			val label = height.toString()
			graphics.drawString(font, label, (at - font.width(label) / 2).coerceIn(x + 5, x + WIDE - 5 - font.width(label)), foot + 4, 0xFFA0A0A0.toInt())
		}
		fun band(px: Int) = low + (px - left) * bands * Ores.BAND / wide
		for (px in left until left + wide) {
			val much = one.at((band(px) - one.bottom).floorDiv(Ores.BAND))
			val tall = (PLOT - 4) * much / one.most
			if (tall > 0.0) graphics.fill(px, foot - ceil(tall).toInt(), px + 1, foot, word(one).colour)
		}
		if (mouseX !in left until left + wide || mouseY !in foot - PLOT until foot) return null
		graphics.fill(mouseX, foot - PLOT, mouseX + 1, foot, 0x80FFFFFF.toInt())
		val n = (band(mouseX) - one.bottom).floorDiv(Ores.BAND)
		val from = one.bottom + n * Ores.BAND
		return Component.translatable("map.astronautics.ores.level", from, from + Ores.BAND - 1, "%.2f".format(100.0 * one.at(n) / 256.0))
	}

	private fun rowAt(mouseX: Double, mouseY: Double): Ores.Amount? =
		if (mouseX < x || mouseX >= x + WIDE || mouseY < top + HEAD - 2 || mouseY >= top + HEAD - 2 + rows * ROW) null else ores[first + ((mouseY - top - HEAD + 2) / ROW).toInt()]

	private fun over(mouseX: Double, mouseY: Double) = ores.isNotEmpty() && mouseX >= x && mouseX < x + WIDE && mouseY >= top && mouseY < top + high

	/** The mouse clicked: on it, an ore's heights are shown, or all of them again. */
	fun clicked(mouseX: Double, mouseY: Double): Boolean {
		if (!over(mouseX, mouseY)) return false
		picked = if (picked != null && ores.any { it.id == picked }) null else rowAt(mouseX, mouseY)?.id
		return true
	}

	fun scrolled(mouseX: Double, mouseY: Double, by: Double): Boolean {
		if (!over(mouseX, mouseY)) return false
		first -= by.toInt()
		return true
	}

	/** Forgets where it was (it isn't shown now). */
	fun gone() { ores = emptyList() }

	/** How common an ore is, from how many blocks a chunk. */
	private enum class Word(val from: Double, colour: Long) {
		ABUNDANT(40.0, 0xFF7BD65A), COMMON(15.0, 0xFFFFD24A), UNCOMMON(4.0, 0xFFFF9A3C), RARE(0.0, 0xFFE8574A);

		val colour = colour.toInt()
		fun told(): Component = Component.translatable("map.astronautics.ores.${name.lowercase()}")
	}

	private fun word(of: Ores.Amount) = Word.entries.first { of.blocks >= it.from }
	private fun name(of: Ores.Amount) = Ores.called(of.id).string.removeSuffix(" Ores").removeSuffix(" Ore")
	private fun much(blocks: Double) = if (blocks >= 10) blocks.roundToInt().toString() else "%.1f".format(blocks)

	companion object {
		const val WIDE = 160
		private const val ROW = 11
		private const val HEAD = 22

		/** Its heights' plot: where it starts and how high it is. */
		private const val PLOT_TOP = 45
		private const val PLOT = 80

		/** A bar's steps, the least it shows (blocks a chunk), and how many times more each step is. */
		private const val STEPS = 10
		private const val LEAST = 0.4
		private const val STEP = 1.85
	}
}
