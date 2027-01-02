package net.kernelpanicsoft.astronautics.client.map

import com.simibubi.create.content.trains.station.StationScreen
import net.kernelpanicsoft.astronautics.map.TrainLines
import net.kernelpanicsoft.astronautics.mixin.client.StationScreenAccessor
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.common.NeoForge

/** Under a station's own screen: the trains that call there by a schedule that goes round for ever, and the line's name and colour each of those is given ([TrainLines]). */
object StationLine {
	private const val WIDE = 200
	private const val HIGH = 44

	/** How high Create's own screen is. */
	private const val STATION = 127

	private var panel: Panel? = null

	fun init() {
		NeoForge.EVENT_BUS.addListener<ScreenEvent.Init.Post> { event ->
			val screen = event.screen as? StationScreen ?: return@addListener
			val pos = (screen as StationScreenAccessor).blockEntity.blockPos
			val was = panel?.takeIf { it.pos == pos }
			was?.keep()
			val x = (screen.width - WIDE) / 2
			val y = ((screen.height + STATION) / 2 + 4).coerceAtMost(screen.height - HIGH - 2)
			val name = EditBox(Minecraft.getInstance().font, x + 40, y + 6, 108, 16, Component.translatable("map.astronautics.lines.name"))
			name.setMaxLength(TrainLines.LONGEST)
			name.setHint(Component.translatable("map.astronautics.lines.name"))
			panel = Panel(pos, x, y, name).also { it.services = was?.services; it.at = was?.at ?: 0; it.show() }
			event.addListener(panel!!)
			event.addListener(name)
			AstronauticsNetwork.toServer(TrainLines.Ask(pos.asLong()))
		}
		NeoForge.EVENT_BUS.addListener<ScreenEvent.Closing> { if (it.screen is StationScreen) { panel?.keep(); panel = null } }
	}

	fun told(calls: TrainLines.Calls) {
		val it = panel?.takeIf { it.pos.asLong() == calls.pos && it.services == null } ?: return
		it.services = calls.services.toMutableList()
		it.show()
	}

	/** The panel: what calls there, one at a time; its colour; its name's in the box. */
	class Panel(val pos: BlockPos, x: Int, y: Int, private val name: EditBox) : AbstractWidget(x, y, WIDE, HIGH, Component.translatable("map.astronautics.lines.name")) {
		/** What calls there, as it's set here; null till it's told. */
		var services: MutableList<TrainLines.Service>? = null
		var at = 0
		private var was: TrainLines.Service? = null

		fun show() {
			val it = services?.getOrNull(at)
			was = it
			name.visible = it != null
			name.value = it?.name ?: ""
			name.moveCursorToStart(false)
		}

		private fun colour(it: TrainLines.Service) = if (it.name.isEmpty() && it.colour == 0) Waypoints.COLOURS[(Lines.all.size + at) % Waypoints.COLOURS.size] else it.colour

		/** Told to the server, if it's been changed. */
		fun keep() {
			val it = services?.getOrNull(at) ?: return
			val now = it.copy(name = name.value.trim(), colour = colour(it))
			if (now.name == was?.name && (now.name.isEmpty() || now.colour == was?.colour)) return
			services!![at] = now
			was = now
			AstronauticsNetwork.toServer(TrainLines.Name(pos.asLong(), now.stops, now.name, now.colour))
		}

		/** (The name's box is over it: that's for the box.) */
		override fun clicked(mouseX: Double, mouseY: Double): Boolean = super.clicked(mouseX, mouseY) && !(name.visible && name.isMouseOver(mouseX, mouseY))

		override fun onClick(mouseX: Double, mouseY: Double) {
			val all = services ?: return
			val it = all.getOrNull(at) ?: return
			if (mouseY >= y + 24) return
			if (mouseX >= x + 152 && mouseX < x + 168) {
				val next = Waypoints.COLOURS[(Waypoints.COLOURS.indexOf(colour(it)) + 1) % Waypoints.COLOURS.size]
				all[at] = it.copy(name = name.value.trim(), colour = next)
			} else if (all.size > 1 && mouseX >= x + 170) { keep(); at = (at + 1) % all.size; show() }
		}

		override fun renderWidget(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
			val font = Minecraft.getInstance().font
			MapLook.panel(graphics, x, y, width, height)
			val all = services
			val it = all?.getOrNull(at)
			if (it == null) {
				val words = font.split(Component.translatable(if (all == null) "map.astronautics.lines.asking" else "map.astronautics.lines.none"), WIDE - 16)
				for ((n, line) in words.take(3).withIndex()) graphics.drawString(font, line, x + 8, y + 8 + 10 * n, 0xFFA0A0A0.toInt())
				return
			}
			graphics.drawString(font, Component.translatable("map.astronautics.lines.line"), x + 9, y + 10, 0xFFE0E0E0.toInt())
			graphics.fill(x + 152, y + 6, x + 168, y + 22, if (mouseX >= x + 152 && mouseX < x + 168 && mouseY >= y + 6 && mouseY < y + 22) -1 else MapLook.STEEL)
			graphics.fill(x + 153, y + 7, x + 167, y + 21, MapLook.BLACK or colour(it))
			if (all.size > 1) graphics.drawString(font, "${at + 1}/${all.size} >", x + 172, y + 10, MapLook.AMBER)
			val stops = it.stops.joinToString(" > ")
			graphics.drawString(font, if (font.width(stops) > WIDE - 18) font.plainSubstrByWidth(stops, WIDE - 26) + "..." else stops, x + 9, y + 29, 0xFF9FB0C0.toInt())
		}

		override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
	}
}
