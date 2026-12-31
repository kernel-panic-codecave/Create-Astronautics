package net.kernelpanicsoft.astronautics.client.flight

import net.kernelpanicsoft.astronautics.content.flight.ThrusterKind
import net.kernelpanicsoft.astronautics.client.map.MapLook
import net.kernelpanicsoft.astronautics.client.map.Navball
import net.kernelpanicsoft.astronautics.content.flight.AntigravityDriveBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.GyroscopeBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.ThrusterBlock
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannel
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlChannels
import net.kernelpanicsoft.astronautics.content.flight.panel.ControlPanelBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.panel.Helm
import net.kernelpanicsoft.astronautics.content.flight.panel.ShipSettings
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.content.warp.WarpDrive
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers
import net.neoforged.neoforge.common.NeoForge
import org.lwjgl.glfw.GLFW
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

/**
 * The hotbar while a yoke's in your hands: the ship's actions, as a spectator's is their menu. A number key or the wheel picks one, the
 * same key again or a click does it; one may open a page of more. Lit when it's on, dim when the ship has nothing for it. Let go of
 * the yoke, and it's your own again.
 */
object HelmBar {
	/** What the ship has, of what the actions are for. */
	private class Has(val turns: Boolean, val jets: Boolean, val engines: Boolean, val marks: Set<FlightMark>, val flies: Boolean, val impulse: Boolean, val warp: Boolean, val lifts: Boolean)

	/** One of them: its [name], whether it's on ([lit]), whether the ship has anything for it ([able]), its sign ([icon], about its middle), and what it does. */
	private class Action(val name: () -> Component, val lit: (ShipSettings) -> Boolean = { false }, val able: (Has) -> Boolean = { true }, val icon: Sign.() -> Unit, val act: () -> Unit)

	/** What an action's sign is drawn with: lines in its colour, about its slot's middle. */
	private class Sign(val graphics: GuiGraphics, val x: Double, val y: Double, val colour: Int) {
		fun line(x0: Double, y0: Double, x1: Double, y1: Double, wide: Float = 1.3f) = MapLook.line(graphics, x + x0, y + y0, x + x1, y + y1, wide, colour)
		fun ring(r: Double) { for (n in 0 until 12) line(r * cos(n * PI / 6), r * sin(n * PI / 6), r * cos((n + 1) * PI / 6), r * sin((n + 1) * PI / 6)) }
		fun arrow(dx: Double, dy: Double, from: Double, to: Double, head: Double = 2.2) {
			line(dx * from, dy * from, dx * to, dy * to)
			for (side in listOf(-1.0, 1.0)) line(dx * to, dy * to, dx * (to - head) - dy * head * side, dy * (to - head) + dx * head * side)
		}
	}

	private fun send(channel: ControlChannel, value: Float?) = AstronauticsNetwork.toServer(Helm.Set(channel.id, value))
	private fun words(key: String) = { Component.translatable("helm.astronautics.$key") as Component }
	private fun switch(channel: ControlChannel, able: (Has) -> Boolean, icon: Sign.() -> Unit) = Action({ ControlChannel.name(channel.id) }, { it.on(channel) }, able, icon) { send(channel, null) }

	/** Holds the ship to [mark] (null: its heading), SAS on. */
	private fun hold(mark: FlightMark?): Action {
		val channel = ControlChannels.SAS_MODE.get()
		val mode = mark?.mode ?: 0
		return Action({ channel.option(mode) }, { it.on(ControlChannels.SAS.get()) && it[channel].toInt() == mode }, { it.turns && (mark == null || mark in it.marks) },
			{ if (mark != null) Navball.mark(graphics, mark, x, y, 0.8, colour) else { ring(1.2); line(-7.0, 0.0, -2.5, 0.0); line(2.5, 0.0, 7.0, 0.0); line(0.0, -6.0, 0.0, -2.5) } }) {
			// (On first: what's told last is what it holds.)
			if (settings()?.on(ControlChannels.SAS.get()) == false) send(ControlChannels.SAS.get(), 1f)
			send(channel, mode.toFloat())
		}
	}

	private val main: List<Action?> by lazy {
		listOf(
			switch(ControlChannels.SAS.get(), Has::turns) { ring(6.0); arrow(0.0, -1.0, -3.0, 3.5) },
			Action(words("hold"), { it.on(ControlChannels.SAS.get()) && it[ControlChannels.SAS_MODE.get()] > 0f }, Has::turns, { ring(4.0); for ((dx, dy) in listOf(0.0 to -1.0, -1.0 to 0.0, 1.0 to 0.0)) line(dx * 4, dy * 4, dx * 7, dy * 7) }) { open(marks) },
			switch(ControlChannels.RCS.get(), Has::jets) { for ((dx, dy) in listOf(0.0 to -1.0, 1.0 to 0.0, 0.0 to 1.0, -1.0 to 0.0)) arrow(dx, dy, 1.5, 7.0) },
			switch(ControlChannels.DAMPENERS.get(), Has::jets) { for ((dx, dy) in listOf(0.0 to -1.0, 1.0 to 0.0, 0.0 to 1.0, -1.0 to 0.0)) arrow(-dx, -dy, -7.0, -1.8) },
			switch(ControlChannels.ENGINES.get(), Has::engines) { line(-2.0, -6.0, 2.0, -6.0); line(-2.0, -6.0, -4.5, 1.0); line(2.0, -6.0, 4.5, 1.0); line(-4.5, 1.0, 4.5, 1.0); line(-2.0, 3.0, 0.0, 7.0); line(2.0, 3.0, 0.0, 7.0) },
			switch(ControlChannels.IMPULSE.get(), Has::impulse) { line(-6.0, -4.0, 6.0, -4.0); line(-6.0, 0.0, 6.0, 0.0); line(-6.0, -4.0, -6.0, 0.0); line(6.0, -4.0, 6.0, 0.0); for (x in listOf(-4.0, 0.0, 4.0)) line(x, 2.5, x, 6.5) },
			switch(ControlChannels.WARP.get(), Has::warp) { for ((x, wide) in listOf(-6.5 to 5.0, -3.5 to 3.0, 3.5 to 3.0, 6.5 to 5.0)) line(x, -wide, x, wide); line(-1.5, 0.0, 0.0, -1.5); line(0.0, -1.5, 1.5, 0.0); line(1.5, 0.0, 0.0, 1.5); line(0.0, 1.5, -1.5, 0.0) },
			switch(ControlChannels.ANTIGRAVITY.get(), Has::lifts) { line(-6.0, 2.0, 6.0, 2.0); line(-6.0, 5.0, 6.0, 5.0); line(-6.0, 2.0, -6.0, 5.0); line(6.0, 2.0, 6.0, 5.0); arrow(0.0, -1.0, 0.0, 7.0) },
			Action(words("full"), { it[ControlChannels.THROTTLE.get()] >= 1f }, Has::engines, { for (y in listOf(-5.0, 0.0, 5.0)) { line(-5.0, y + 2, 0.0, y - 2); line(0.0, y - 2, 5.0, y + 2) } }) { send(ControlChannels.THROTTLE.get(), 1f) },
			Action(words("cut"), { it[ControlChannels.THROTTLE.get()] <= 0f }, Has::engines, { line(-5.0, -5.0, 5.0, 5.0); line(-5.0, 5.0, 5.0, -5.0) }) { send(ControlChannels.THROTTLE.get(), 0f) },
			switch(ControlChannels.AUTOPILOT.get(), Has::flies) { ring(2.0); for (n in 0 until 20) { val a = n * PI / 10; line(7 * cos(a), 4 * sin(a), 7 * cos(a + PI / 10), 4 * sin(a + PI / 10)) }; line(3.5, -6.0, 6.5, -6.0); line(5.0, -7.5, 5.0, -4.5) },
			Action(words("let_go"), icon = { line(-1.0, -6.0, -6.0, -6.0); line(-6.0, -6.0, -6.0, 6.0); line(-6.0, 6.0, -1.0, 6.0); arrow(1.0, 0.0, -2.0, 7.0) }) { FlightClient.letGo() },
		)
	}
	private val marks: List<Action?> by lazy {
		listOf(hold(null)) + FlightMark.entries.map(::hold) + Action(words("back"), icon = { arrow(-1.0, 0.0, -6.0, 6.0, 3.0) }) { open(main) }
	}

	private var page: List<Action?>? = null
	private val shown get() = page ?: main

	/** Which is picked, or −1; and when it last was (ms): left alone, it's picked no more. */
	private var picked = -1
	private var since = 0L
	private const val STAYS = 4000L

	/** When the yoke was taken (ms), and how long the keys are told from then; they fade over the last of it. */
	private var taken = 0L
	private const val TOLD = 6000L
	private const val FADES = 800L

	private fun settings(): ShipSettings? = FlightClient.helm?.let { Minecraft.getInstance().level?.getBlockEntity(it) as? ControlPanelBlockEntity }?.settings

	private fun open(which: List<Action?>) {
		page = which
		picked = -1
	}

	/** As it is for whoever's just taken a yoke. */
	fun reset() {
		page = null
		picked = -1
		has = null
		taken = Util.getMillis()
		// (Sat down just before, the game's still telling how to get up: by the key that opens the throttle now.)
		if (FlightClient.helm != null) Minecraft.getInstance().gui.setOverlayMessage(Component.empty(), false)
	}

	fun init() {
		NeoForge.EVENT_BUS.addListener<RenderGuiLayerEvent.Pre> { event ->
			if (FlightClient.helm == null) return@addListener
			if (event.name == VanillaGuiLayers.HOTBAR) { event.isCanceled = true; draw(event.guiGraphics) }
			if (event.name == VanillaGuiLayers.SELECTED_ITEM_NAME) event.isCanceled = true
		}
		NeoForge.EVENT_BUS.addListener<InputEvent.MouseScrollingEvent> { event ->
			if (FlightClient.helm == null || Minecraft.getInstance().screen != null) return@addListener
			event.isCanceled = true
			val way = -sign(event.scrollDeltaY).toInt()
			if (way == 0) return@addListener
			var to = if (current() < 0 && way < 0) shown.size else picked
			do to = (to + way).mod(shown.size) while (shown[to] == null)
			pick(to)
		}
		NeoForge.EVENT_BUS.addListener<InputEvent.MouseButton.Pre> { event ->
			if (!FlightClient.steering() || Minecraft.getInstance().screen != null || event.action != GLFW.GLFW_PRESS) return@addListener
			// (The left button breaks nothing with a yoke in hand; the right, nothing picked, is on whatever's looked at.)
			if (current() >= 0) { event.isCanceled = true; act() } else if (event.button == GLFW.GLFW_MOUSE_BUTTON_LEFT) event.isCanceled = true
		}
	}

	private fun current(): Int {
		if (picked >= 0 && Util.getMillis() - since > STAYS) picked = -1
		return picked
	}

	private fun pick(n: Int) {
		picked = n
		since = Util.getMillis()
	}

	private fun act() {
		since = Util.getMillis()
		shown.getOrNull(picked)?.act?.invoke()
	}

	/** Its [n]th key pressed. */
	fun key(n: Int) {
		if (shown.getOrNull(n) == null) return
		if (current() == n) act() else pick(n)
	}

	private var has: Has? = null
	private var looked = 0L

	/** What the ship of the yoke at [helm] has (looked for once a second). */
	private fun ship(): Has {
		val now = Util.getMillis()
		has?.takeIf { now - looked < 1000 }?.let { return it }
		looked = now
		val level = Minecraft.getInstance().level!!
		val at = FlightClient.helm!!
		val ship = PilotInput.shipAt(level, at)
		val parts = if (ship == null) emptyList() else Flight.loaded(level).filter { PilotInput.shipAt(level, it) == ship }
		val kinds = parts.mapNotNull { (level.getBlockState(it).block as? ThrusterBlock)?.kind }
		val jets = kinds.any { it.rcs }
		val marks = (level.getBlockEntity(at) as? ControlPanelBlockEntity)?.let { (FlightEffects.of(it, PanelLook) as PanelEffect).attitude.marks }.orEmpty()
		return Has(jets || parts.any { level.getBlockEntity(it) is GyroscopeBlockEntity }, jets, kinds.any { !it.rcs }, marks.mapTo(HashSet()) { it.first }, FlightComputers.aboard(level, at).any { it.flies }, kinds.any { it === ThrusterKind.IMPULSE }, ship != null && WarpDrive.loaded(level).any { PilotInput.shipAt(level, it) == ship }, parts.any { level.getBlockEntity(it) is AntigravityDriveBlockEntity }).also { has = it }
	}

	private const val SLOT = 20
	private const val LIT = 0xFFFFB84D.toInt()
	private const val PLAIN = 0xFFDCE6EE.toInt()

	private fun draw(graphics: GuiGraphics) {
		val minecraft = Minecraft.getInstance()
		val settings = settings() ?: return
		val has = ship()
		// (More than a hotbar's nine if it takes them: the last by the wheel alone.)
		val slots = maxOf(9, shown.size)
		val left = graphics.guiWidth() / 2 - SLOT * slots / 2
		val top = graphics.guiHeight() - SLOT - 1
		graphics.fill(left - 2, top - 2, left + SLOT * slots + 2, top + SLOT + 1, MapLook.BLACK)
		graphics.fill(left - 1, top - 1, left + SLOT * slots + 1, top + SLOT, MapLook.STEEL)
		val now = current()
		for (n in 0 until slots) {
			val x = left + n * SLOT
			graphics.fill(x, top, x + SLOT - (if (n < slots - 1) 1 else 0), top + SLOT - 1, MapLook.HULL or (0xFF shl 24))
			val action = shown.getOrNull(n) ?: continue
			val lit = action.lit(settings)
			val able = action.able(has)
			graphics.flush()
			Sign(graphics, x + 9.5, top + 8.5, if (!able) MapLook.DIM else if (lit) LIT else PLAIN).let { action.icon(it) }
			if (lit) graphics.fill(x + 3, top + SLOT - 3, x + SLOT - 4, top + SLOT - 2, if (able) LIT else MapLook.DIM)
		}
		// (Where an item's name would be.)
		val y = graphics.guiHeight() - if (minecraft.gameMode?.canHurtPlayer() == true) 59 else 45
		if (now < 0) {
			// (Where the action bar's words are, over the chat's.)
			val rest = taken + TOLD - Util.getMillis()
			if (page == null && rest > 0) keys(graphics, graphics.guiHeight() - 72, (rest.toFloat() / FADES).coerceAtMost(1f))
			return
		}
		val x = left + now * SLOT
		graphics.renderOutline(x - 2, top - 2, SLOT + 3, SLOT + 3, MapLook.AMBER)
		graphics.renderOutline(x - 1, top - 1, SLOT + 1, SLOT + 1, MapLook.AMBER)
		val action = shown[now] ?: return
		MapLook.strip(graphics, graphics.guiWidth() / 2, y, action.name(), if (!action.able(has)) MapLook.STEEL else if (action.lit(settings)) LIT else PLAIN)
	}

	/** What's told whoever's just taken the yoke: the key that lets go of it, and those of the bar, as key caps on a plate at [y], [seen] of 1. */
	private fun keys(graphics: GuiGraphics, y: Int, seen: Float) {
		val font = Minecraft.getInstance().font
		fun faded(colour: Int) = (((colour ushr 24) * seen).toInt() shl 24) or (colour and 0xFFFFFF)
		val slots = Minecraft.getInstance().options.keyHotbarSlots
		val told = listOf(
			listOf(words("keys.escape")()) to words("keys.let_go")(),
			listOf(slots.first().translatedKeyMessage, slots.last().translatedKeyMessage) to words("keys.bar")(),
		)
		fun cap(key: Component) = font.width(key) + 7
		fun wide(keys: List<Component>, does: Component) = keys.sumOf(::cap) + (keys.size - 1) * DASH + 4 + font.width(does)
		val w = told.sumOf { wide(it.first, it.second) } + (told.size - 1) * GAP + 10
		// (Text any fainter than this the game draws whole.)
		if (seen * 255 < 8) return
		var x = (graphics.guiWidth() - w) / 2
		MapLook.plate(graphics, x, y - 5, w, 18, faded(MapLook.HULL))
		x += 5
		for ((keys, does) in told) {
			for ((n, key) in keys.withIndex()) {
				if (n > 0) { graphics.fill(x + 2, y + 3, x + DASH - 2, y + 4, faded(MapLook.STEEL)); x += DASH }
				MapLook.plate(graphics, x, y - 2, cap(key), 12, faded(MapLook.STEEL))
				MapLook.plate(graphics, x + 1, y - 1, cap(key) - 2, 9, faded(CAP))
				graphics.drawString(font, key, x + 4, y, faded(LIT), false)
				x += cap(key)
			}
			graphics.drawString(font, does, x + 4, y, faded(PLAIN), false)
			x += 4 + font.width(does) + GAP
		}
	}

	private const val DASH = 8
	private const val GAP = 12
	private const val CAP = 0xFF1B2838.toInt()
}
