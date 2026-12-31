package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import com.mojang.math.Axis
import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig
import net.kernelpanicsoft.astronautics.config.AstronauticsConfig.MapScale
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.network.chat.Component
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What the maps' screens are drawn of, a spacecraft's instruments: round buttons in rings, lit amber when on, the dial of how high it's seen from, plates with cut corners; and the marks on the map. */
object MapLook {
	const val EMPTY = 0xFF101114.toInt()
	const val BLACK = 0xFF000000.toInt()
	const val HULL = 0xF00C1522.toInt()
	const val STEEL = 0xFF8FA6BC.toInt()
	const val DIM = 0xFF46525F.toInt()
	const val AMBER = 0xFFFFB84D.toInt()
	private const val STRIP = 0xC80C1522.toInt()

	/** How many of the screen's pixels one of the minimap's and the marks' is (AstronauticsConfig.MapScale). */
	fun pixels(): Double {
		val window = Minecraft.getInstance().window
		return when (val scale = AstronauticsConfig.Client.Map.scale) {
			MapScale.AUTO -> maxOf(1.0, (minOf(window.width, window.height) * AUTO / 1080.0).roundToInt().toDouble())
			MapScale.INTERFACE -> window.guiScale
			else -> scale.pixels.toDouble()
		}
	}

	/** One of those in the interface's pixels. */
	fun scale(): Double = pixels() / Minecraft.getInstance().window.guiScale

	/** [draw]s at [scale], its (0, 0) at ([x], [y]) of the interface's, on one of the screen's pixels. */
	inline fun scaled(graphics: GuiGraphics, x: Double, y: Double, scale: Double, draw: () -> Unit) {
		val gui = Minecraft.getInstance().window.guiScale
		val pose = graphics.pose()
		pose.pushPose()
		pose.translate(floor(x * gui) / gui, floor(y * gui) / gui, 0.0)
		pose.scale(scale.toFloat(), scale.toFloat(), 1f)
		draw()
		pose.popPose()
	}

	/** Pixels in one at 1080p, so that the minimap's some 30% as high as the window. */
	private const val AUTO = 3.0

	private val font get() = Minecraft.getInstance().font

	/** [text] on a dark strip, its middle at [x]. */
	fun strip(graphics: GuiGraphics, x: Int, y: Int, text: Component, colour: Int = 0xFFFFFF) {
		val w = font.width(text)
		plate(graphics, x - w / 2 - 4, y - 2, w + 8, 12, STRIP)
		graphics.drawString(font, text, x - w / 2, y, colour)
	}

	/** A plate with its corners cut. */
	fun plate(graphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int, colour: Int, cut: Int = 1) {
		for (k in 0 until cut) {
			graphics.fill(x + cut - k, y + k, x + w - cut + k, y + k + 1, colour)
			graphics.fill(x + cut - k, y + h - k - 1, x + w - cut + k, y + h - k, colour)
		}
		graphics.fill(x, y + cut, x + w, y + h - cut, colour)
	}

	fun panel(graphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
		plate(graphics, x, y, w, h, BLACK, 5)
		plate(graphics, x + 1, y + 1, w - 2, h - 2, STEEL, 5)
		plate(graphics, x + 2, y + 2, w - 4, h - 4, 0xFF0C1522.toInt(), 5)
	}

	/** A disk [size] across, its box's corner at ([x], [y]). */
	fun disk(graphics: GuiGraphics, x: Int, y: Int, size: Int, colour: Int) {
		val r = size / 2.0
		for (row in 0 until size) {
			val dy = row + 0.5 - r
			val half = sqrt(r * r - dy * dy).roundToInt()
			graphics.fill(x + size / 2 - half, y + row, x + size / 2 + half, y + row + 1, colour)
		}
	}

	/** A waypoint's mark, its middle at ([x], [y]). */
	fun diamond(graphics: GuiGraphics, x: Int, y: Int, colour: Int, r: Int = 4) {
		for (dy in -r - 1..r + 1) { val w = r + 1 - abs(dy); graphics.fill(x - w, y + dy, x + w + 1, y + dy + 1, BLACK) }
		for (dy in -r + 1..r - 1) {
			val w = r - 1 - abs(dy)
			graphics.fill(x - w, y + dy, x + w + 1, y + dy + 1, BLACK or if (dy < 0) lighter(colour) else colour)
		}
	}

	private fun lighter(c: Int): Int {
		fun part(at: Int) = minOf(255, ((c shr at) and 0xFF) + 60) shl at
		return part(16) or part(8) or part(0)
	}

	/** The player's arrow, pointing [turn] (radians clockwise from up). */
	fun arrow(graphics: GuiGraphics, x: Double, y: Double, turn: Double, r: Double, colour: Int = 0xFFE21E1E.toInt()) {
		graphics.flush()
		RenderSystem.setShader(GameRenderer::getPositionColorShader)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		RenderSystem.defaultBlendFunc()
		val pose = graphics.pose().last().pose()
		val c = cos(turn); val s = sin(turn)
		val buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR)
		for ((size, shade) in listOf(r * 1.4 to 0xFF2A0000.toInt(), r to colour)) for (corner in ARROW) {
			val (p, q) = corner
			buffer.addVertex(pose, (x + size * (p * c - q * s)).toFloat(), (y + size * (p * s + q * c)).toFloat(), 0f).setColor(shade)
		}
		BufferUploader.drawWithShader(buffer.buildOrThrow())
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
	}

	/** Half a compass's needle: from the middle ([x], [y]), [half] each side of it, to a point [long] along ([dx], [dy]). */
	fun needle(graphics: GuiGraphics, x: Double, y: Double, dx: Double, dy: Double, long: Double, half: Double, colour: Int) {
		graphics.flush()
		RenderSystem.setShader(GameRenderer::getPositionColorShader)
		RenderSystem.disableDepthTest()
		RenderSystem.disableCull()
		RenderSystem.enableBlend()
		val pose = graphics.pose().last().pose()
		val buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR)
		for ((px, py) in listOf(x - dy * half to y + dx * half, x + dy * half to y - dx * half, x + dx * long to y + dy * long)) buffer.addVertex(pose, px.toFloat(), py.toFloat(), 0f).setColor(colour)
		BufferUploader.drawWithShader(buffer.buildOrThrow())
		RenderSystem.enableCull()
		RenderSystem.enableDepthTest()
	}

	private val ARROW = listOf(0.0 to -1.1, 0.75 to 0.85, 0.0 to 0.4, 0.0 to -1.1, 0.0 to 0.4, -0.75 to 0.85)

	/** A line [width] GUI pixels wide. */
	fun line(graphics: GuiGraphics, x0: Double, y0: Double, x1: Double, y1: Double, width: Float, colour: Int) {
		val pose = graphics.pose()
		pose.pushPose()
		pose.translate(x0, y0, 0.0)
		pose.mulPose(Axis.ZP.rotation(atan2(y1 - y0, x1 - x0).toFloat()))
		pose.translate(0f, -width / 2, 0f)
		pose.scale(hypot(x1 - x0, y1 - y0).toFloat(), width, 1f)
		graphics.fill(0, 0, 1, 1, colour)
		pose.popPose()
	}
}

/** One of the map's buttons: a round instrument in a notched ring, lit amber while it's [on]. */
open class MapButton(x: Int, y: Int, private val icon: String, title: Component, private val on: () -> Boolean = { false },
                private val press: () -> Unit) : AbstractWidget(x, y, SIZE, SIZE, title) {
	private val texture = CreateAstronautics.id("textures/gui/map/$icon.png")

	init { tooltip = Tooltip.create(title) }

	override fun onClick(mouseX: Double, mouseY: Double) = press()

	override fun renderWidget(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		val lit = on()
		val ring = if (isHoveredOrFocused) 0xFFFFFFFF.toInt() else if (lit) MapLook.AMBER else MapLook.STEEL
		MapLook.disk(graphics, x, y, SIZE, MapLook.BLACK)
		MapLook.disk(graphics, x + 1, y + 1, SIZE - 2, ring)
		MapLook.disk(graphics, x + 2, y + 2, SIZE - 4, if (lit) 0xFF3A2C14.toInt() else MapLook.HULL)
		// (The ring's four notches.)
		val mid = SIZE / 2 - 1
		graphics.fill(x + mid, y + 1, x + mid + 2, y + 2, MapLook.BLACK)
		graphics.fill(x + mid, y + SIZE - 2, x + mid + 2, y + SIZE - 1, MapLook.BLACK)
		graphics.fill(x + 1, y + mid, x + 2, y + mid + 2, MapLook.BLACK)
		graphics.fill(x + SIZE - 2, y + mid, x + SIZE - 1, y + mid + 2, MapLook.BLACK)
		if (lit) graphics.setColor(1f, 0.82f, 0.5f, 1f) else graphics.setColor(0.7f, 0.79f, 0.88f, 1f)
		face(graphics)
		graphics.setColor(1f, 1f, 1f, 1f)
	}

	/** What's on it. */
	protected open fun face(graphics: GuiGraphics) = graphics.blit(texture, x + 5, y + 5, ICON, ICON, 0f, 0f, 12, 12, 12, 12)

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

	companion object {
		const val SIZE = 22
		private const val ICON = 12
	}
}

/** A compass: its needle to true north, [turn] round from up the screen; pressed, north's up again. */
class MapCompass(x: Int, y: Int, private val turn: () -> Double, press: () -> Unit) : MapButton(x, y, "north", Component.translatable("map.astronautics.north"), { false }, press) {
	override fun face(graphics: GuiGraphics) {
		val mx = x + SIZE / 2.0; val my = y + SIZE / 2.0
		val c = cos(turn()); val s = sin(turn())
		graphics.setColor(1f, 1f, 1f, 1f)
		for ((way, colour) in listOf(1.0 to 0xFFE2483E.toInt(), -1.0 to 0xFFC9D6E2.toInt())) MapLook.needle(graphics, mx, my, s * way, -c * way, 7.5, 2.6, colour)
	}
}

/**
 * How high the map's looked at from, down the screen's left side: a bowed scale, a tick for each doubling, from the ground close up at its foot through its star's system to the
 * whole galaxy at its head, a gap between each two; its needle dragged. Places on it are from 0 (its foot) to 1.
 */
object MapDial {
	/** Where the ground's part ends, the system's is, and the galaxy's begins. */
	const val GROUND = 0.42
	const val SYSTEM = 0.46
	const val SYSTEM_END = 0.75
	const val GALAXY = 0.79
	/** How far in from its edge of the screen a side's bow comes, halfway down it. */
	private const val BOW = 13.0
	/** A button's room in a column; the most room the left's takes, and what's kept free over and under it. */
	private const val ROOM = MapButton.SIZE + 3
	private const val LONGEST = 210
	private const val FREE = 30
	private const val TICKS = 7
	private const val PIECES = 14

	/** Whether there's ground to go down to, its button at the column's foot (in space there's none: the dial goes on down). */
	var ground = true

	/** The left's column, halfway down the screen: the galaxy's button, the system's under it, the dial, and the ground's: its top, and how long it is. */
	private fun column(height: Int) = minOf(LONGEST, height - 2 * FREE)
	private fun head(height: Int) = (height - column(height)) / 2.0
	private fun top(height: Int) = head(height) + 2 * ROOM + 1
	private fun bottom(height: Int) = head(height) + column(height) - if (ground) ROOM + 1 else 0

	/** The top of the left's [n]th button (the last, 2, at its foot). */
	fun rung(n: Int, height: Int): Int = (if (n < 2) head(height) + n * ROOM else head(height) + column(height) - MapButton.SIZE).roundToInt()

	/** How far in from its edge a button is whose top's at [y], in a column [long] about the middle of the screen's [height]: either side's. */
	fun inward(y: Int, long: Double, height: Int): Int = 5 + bow((y + MapButton.SIZE / 2.0 - height / 2.0) / (long - MapButton.SIZE)).roundToInt()
	fun inward(y: Int, height: Int): Int = inward(y, column(height).toDouble(), height)

	/** The bow [off] its middle, by its length. */
	private fun bow(off: Double) = BOW * (1 - 4 * off * off)
	private fun y(u: Double, height: Int) = bottom(height) + (top(height) - bottom(height)) * u
	/** (Its ticks and it, together, under the buttons' middles.) */
	private fun x(u: Double, height: Int) = 5 + (MapButton.SIZE + TICKS) / 2.0 + bow((y(u, height) - height / 2.0) / (column(height) - MapButton.SIZE))

	/** The place at the height of [py]; null if ([px], [py]) isn't on the dial. */
	fun at(px: Double, py: Double, height: Int): Double? =
		if (py < top(height) - 3 || py > bottom(height) + 3 || px - x(along(py, height), height) !in -11.0..9.0) null else along(py, height)

	fun along(py: Double, height: Int): Double = ((bottom(height) - py) / (bottom(height) - top(height))).coerceIn(0.0, 1.0)

	/** Its needle at [at], [told] beside it; [doublings] ticks in the ground's part (dim if there's no [ground]). */
	fun draw(graphics: GuiGraphics, height: Int, at: Double, told: String, doublings: Int, ground: Boolean, held: Boolean) {
		fun arc(from: Double, to: Double, ticks: Int, colour: Int) {
			for ((wide, shade) in listOf(3f to 0xC0000000.toInt(), 1f to colour)) for (k in 0 until PIECES) {
				val u = from + (to - from) * k / PIECES; val v = from + (to - from) * (k + 1) / PIECES
				MapLook.line(graphics, x(u, height), y(u, height), x(v, height), y(v, height), wide, shade)
			}
			for (k in 0..ticks) {
				val u = from + (to - from) * k / ticks
				val long = if (k % 4 == 0) 6 else 3
				MapLook.line(graphics, x(u, height) - long - 1, y(u, height), x(u, height) - 1, y(u, height), 1f, colour)
			}
		}
		arc(0.0, GROUND, doublings, if (ground) MapLook.STEEL else MapLook.DIM)
		arc(SYSTEM, SYSTEM_END, 8, MapLook.STEEL)
		arc(GALAXY, 1.0, 4, MapLook.STEEL)
		val px = x(at, height); val py = y(at, height)
		val colour = if (held) 0xFFFFFFFF.toInt() else MapLook.AMBER
		for (k in 0..4) graphics.fill((px + 2 + k).toInt(), (py - k).toInt(), (px + 3 + k).toInt(), (py + k + 1).toInt(), colour)
		val font = Minecraft.getInstance().font
		MapLook.plate(graphics, (px + 8).toInt(), (py - 6).toInt(), font.width(told) + 7, 13, MapLook.HULL)
		graphics.drawString(font, told, (px + 12).toInt(), (py - 4).toInt(), colour)
	}
}
