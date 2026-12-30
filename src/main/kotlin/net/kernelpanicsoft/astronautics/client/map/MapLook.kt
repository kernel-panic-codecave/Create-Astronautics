package net.kernelpanicsoft.astronautics.client.map

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import com.mojang.math.Axis
import net.kernelpanicsoft.astronautics.CreateAstronautics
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
import kotlin.math.hypot
import kotlin.math.sin

/** What the maps' screens are drawn of, in JourneyMap's and Xaero's manner: grey bevelled buttons, dark strips and panels, and the marks on the map. */
object MapLook {
	const val EMPTY = 0xFF101114.toInt()
	const val BLACK = 0xFF000000.toInt()
	private const val STRIP = 0xBE141414.toInt()
	private const val PANEL = 0xF018181A.toInt()
	private const val LIGHT = 0xFF969696.toInt()
	private const val SHADE = 0xFF464646.toInt()

	private val font get() = Minecraft.getInstance().font

	/** [text] on a dark strip, its middle at [x]. */
	fun strip(graphics: GuiGraphics, x: Int, y: Int, text: Component, colour: Int = 0xFFFFFF) {
		val w = font.width(text)
		graphics.fill(x - w / 2 - 3, y - 2, x - w / 2 + w + 3, y + 10, STRIP)
		graphics.drawString(font, text, x - w / 2, y, colour)
	}

	fun panel(graphics: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
		graphics.fill(x, y, x + w, y + h, BLACK)
		graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, LIGHT)
		graphics.fill(x + 2, y + 2, x + w - 1, y + h - 1, SHADE)
		graphics.fill(x + 2, y + 2, x + w - 2, y + h - 2, PANEL)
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

	private val ARROW = listOf(0.0 to -1.1, 0.75 to 0.85, 0.0 to 0.4, 0.0 to -1.1, 0.0 to 0.4, -0.75 to 0.85)

	/** A line [width] GUI pixels wide. */
	fun line(graphics: GuiGraphics, x0: Double, y0: Double, x1: Double, y1: Double, width: Float, colour: Int) {
		val pose = graphics.pose()
		pose.pushPose()
		pose.translate(x0, y0, 0.0)
		pose.mulPose(Axis.ZP.rotation(atan2(y1 - y0, x1 - x0).toFloat()))
		pose.scale(hypot(x1 - x0, y1 - y0).toFloat(), width, 1f)
		graphics.fill(0, 0, 1, 1, colour)
		pose.popPose()
	}
}

/** One of the map's buttons: a grey square with a white mark, blue while it's [on]. */
class MapButton(x: Int, y: Int, private val icon: String, title: Component, private val on: () -> Boolean = { false },
                private val press: () -> Unit) : AbstractWidget(x, y, SIZE, SIZE, title) {
	private val texture = CreateAstronautics.id("textures/gui/map/$icon.png")

	init { tooltip = Tooltip.create(title) }

	override fun onClick(mouseX: Double, mouseY: Double) = press()

	override fun renderWidget(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		graphics.fill(x, y, x + SIZE, y + SIZE, if (isHoveredOrFocused) 0xFFFFFFFF.toInt() else MapLook.BLACK)
		graphics.fill(x + 1, y + 1, x + SIZE - 1, y + SIZE - 1, 0xFFA0A0A0.toInt())
		graphics.fill(x + 2, y + 2, x + SIZE - 1, y + SIZE - 1, 0xFF3E3E3E.toInt())
		graphics.fill(x + 2, y + 2, x + SIZE - 2, y + SIZE - 2, if (on()) 0xFF4A688A.toInt() else 0xFF646464.toInt())
		graphics.setColor(0.16f, 0.16f, 0.16f, 1f)
		graphics.blit(texture, x + 5, y + 5, 0f, 0f, ICON, ICON, ICON, ICON)
		graphics.setColor(1f, 1f, 1f, 1f)
		graphics.blit(texture, x + 4, y + 4, 0f, 0f, ICON, ICON, ICON, ICON)
	}

	override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

	companion object {
		const val SIZE = 20
		private const val ICON = 12
	}
}
