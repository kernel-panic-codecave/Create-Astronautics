package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlocks
import net.kernelpanicsoft.astronautics.map.Satellites.Access
import net.kernelpanicsoft.astronautics.map.Satellites.Kind
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component

/** A survey scanner's: what it's over and how much of that it's mapped; and, its owner's, who has the map. Or a GPS transmitter's: how much it's in sight of, and who for. */
class SatelliteScreen(private val shown: SatelliteBlocks.Show) : MapPanel(null, Component.translatable(if (shown.kind == Kind.GPS) "block.astronautics.gps_transmitter" else "block.astronautics.survey_scanner"), 200, 178) {
	private val gps = shown.kind == Kind.GPS
	private var access = shown.access
	private val chosen = shown.chosen.mapTo(LinkedHashSet()) { it.id }
	private var first = 0
	val list = OreList()

	/** (Beside the ores it's found, the two of them in the middle.) */
	override val aside get() = if (shown.ores.isEmpty()) 0 else -(OreList.WIDE + 6) / 2

	override fun init() {
		super.init()
		val pick = addRenderableWidget(CycleButton.builder<Access> { Component.translatable("screen.astronautics.satellite.access.${it.name.lowercase()}") }
			.withValues(Access.entries).withInitialValue(access).create(left + 8, top + 58, 184, 20, Component.translatable(if (gps) "screen.astronautics.satellite.access_gps" else "screen.astronautics.satellite.access")) { _, to -> access = to; send(); rebuildWidgets() })
		pick.active = shown.mine
		if (access == Access.CHOSEN) for ((n, who) in shown.known.drop(first).take(ROWS).withIndex())
			addRenderableWidget(CycleButton.onOffBuilder(who.id in chosen).create(left + 8, top + 80 + n * 21, 184, 20, Component.literal(who.name)) { _, on ->
				if (on) chosen += who.id else chosen -= who.id
				send()
			}).active = shown.mine
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE) { onClose() }.bounds(left + 8, top + 150, 184, 20).build())
	}

	private fun send() = AstronauticsNetwork.toServer(SatelliteBlocks.Set(shown.pos, access, chosen.toList()))

	override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean = list.clicked(mouseX, mouseY) || super.mouseClicked(mouseX, mouseY, button)

	override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
		if (list.scrolled(mouseX, mouseY, scrollY)) return true
		val to = (first - scrollY.toInt()).coerceIn(0, maxOf(0, shown.known.size - ROWS))
		if (to != first) { first = to; rebuildWidgets() }
		return true
	}

	override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
		super.render(graphics, mouseX, mouseY, partialTick)
		fun line(n: Int, text: Component, colour: Int) = graphics.drawCenteredString(font, text, middle, top + 21 + n * 11, colour)
		if (shown.ores.isNotEmpty()) list.draw(graphics, left + 206, height / 2, 178, shown.ores, mouseX, mouseY)
		val high = WaypointMarks.distance(shown.high)
		if (shown.owner.isNotEmpty()) line(0, Component.translatable(if (shown.planned) "screen.astronautics.satellite.planned" else "screen.astronautics.satellite.owner", shown.owner), 0xFFA0A0A0.toInt())
		line(1, if (!shown.ship) Component.translatable("screen.astronautics.satellite.ground")
			else if (shown.over.isEmpty()) Component.translatable(if (gps) "screen.astronautics.satellite.ship_gps" else "screen.astronautics.satellite.ship")
			else Component.translatable(if (!gps && Survey.finest(shown.high) == null) "screen.astronautics.satellite.high" else "screen.astronautics.satellite.over", shown.over, high), 0xFFFFFFFF.toInt())
		if (shown.over.isNotEmpty()) line(2, if (gps) Component.translatable("screen.astronautics.satellite.reach", "%.0f".format(100 * shown.share), shown.others) else Component.translatable("screen.astronautics.satellite.share", "%.1f".format(100 * shown.share)), 0xFFFFB84D.toInt())
		if (access == Access.CHOSEN && shown.known.isEmpty()) graphics.drawCenteredString(font, Component.translatable("screen.astronautics.satellite.nobody"), middle, top + 98, 0xFF808080.toInt())
	}

	companion object {
		private const val ROWS = 3
		fun open(shown: SatelliteBlocks.Show) = Minecraft.getInstance().setScreen(SatelliteScreen(shown))
	}
}
