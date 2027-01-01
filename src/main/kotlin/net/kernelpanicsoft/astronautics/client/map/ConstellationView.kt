package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.content.survey.SatelliteBlocks.Someone
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.plan.Voyages
import net.kernelpanicsoft.astronautics.map.Constellations
import net.kernelpanicsoft.astronautics.map.Constellations.Plan
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.map.Satellites.Access
import net.kernelpanicsoft.astronautics.map.Satellites.Kind
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Constellation
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Survey
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The satellite planner, on its system's map ([view]; docs/space.md: the satellite planner): satellites that go up together round the world that's looked at. What
 * they're for, how high and over what are picked in its panel, which has how many that takes; each one's place and way round is drawn, and the ground
 * marked by how many of them see it. Kept, it's there for whoever its maker shares satellites with ([Constellations]), the places that are filled green.
 */
class ConstellationView(private val view: SystemView) {
	/** What they're to be over: all of it, or the side the middle of the map was on. */
	private enum class Over { WHOLE, SIDE }

	/** Its panel's shown, and what's planned drawn. */
	var open = false
		private set

	/** Those there are, as last told; and the one that's looked at rather than the one being made. */
	private var told: List<Constellations.Shown> = emptyList()
	private var asked = 0L
	private var picked: UUID? = null

	private var kind = Kind.GPS
	private var over = Over.WHOLE
	private var high = 0.0
	/** How many, if that's been picked (null: as many as it takes). */
	private var count: Int? = null
	private var turned = 0.0
	/** Who they're all for. */
	private var access = Access.CHOSEN
	private var chosen: List<Someone> = emptyList()
	private var body: PlayBody? = null
	private var begun = 0.0

	/** The one being made; found apart from the game's own thread, [finding] while it is. */
	private var made: Constellation? = null
	private var share = 0.0
	private var finding: CompletableFuture<Pair<Constellation?, Double>>? = null
	private var stale = false

	/** Its panel's place, and its rows' (what each does pressed, and scrolled). */
	private class Row(val text: String, val y: Int, val press: (() -> Unit)?, val scroll: ((Int) -> Unit)?)
	private var rows: List<Row> = emptyList()
	private var corner = 0 to 0
	private var tall = 0

	fun told(told: Constellations.Told) { if (told.star == view.play.system.star.id) this.told = told.plans }

	fun toggle() { open = !open && planet(view.focus); if (open) begin(view.focus) }

	private fun planet(it: PlayBody) = it.star < 0

	private fun begin(it: PlayBody) {
		body = it
		picked = null
		over = Over.WHOLE
		count = null
		high = min(still(it) ?: Double.MAX_VALUE, most(it)).let { r -> (r - it.radius) * SphereFrames.SYSTEM_GRID }
		change()
	}

	/** How far from [it]'s middle one keeps over one place, if that's inside its pull. */
	private fun still(it: PlayBody): Double? = SphereFrames.day(it).takeIf { day -> day > 0.0 }?.let { day -> Constellation.still(it.gm, day) }?.takeIf { r -> r > it.radius * 1.05 && r < it.reach * 0.6 }
	private fun most(it: PlayBody) = it.radius + (it.reach * 0.6 - it.radius).coerceIn(0.05 * it.radius, 8.0 * it.radius)
	private fun least(it: PlayBody) = 0.04 * it.radius * SphereFrames.SYSTEM_GRID
	private fun need() = if (kind == Kind.GPS) Gps.EXACT else 1

	private fun change() { stale = true }

	private fun find() {
		finding?.takeIf { it.isDone }?.let { job ->
			finding = null
			if (!stale) job.join().let { (it, share) -> made = it; this.share = share; begun = view.now }
		}
		if (!stale || finding != null) return
		stale = false
		val body = body!!
		val radius = body.radius + high / SphereFrames.SYSTEM_GRID
		val need = need(); val count = count; val turned = turned; val over = over; val kind = kind
		finding = CompletableFuture.supplyAsync({
			val it = if (over == Over.SIDE) Constellation.over(body.radius, radius, count ?: need, turned)
				// (Over its poles, each sees it all as it turns under them: more only see it sooner.)
				else if (kind == Kind.SURVEY) (count ?: 1).let { n -> Constellation(n, n, 0, PI / 2, radius).let { p -> if (n > 1) p.copy(turned = 0.0) else p } }
				else if (count == null) Constellation.everywhere(body.radius, radius, need)
				else Constellation.best(count, body.radius, radius, need)
			it to (it?.share(body.radius, need) ?: 0.0)
		}, Util.backgroundExecutor())
	}

	/** What's drawn: the one that's picked, or being made; with when it was begun, and which of its places are filled. */
	private class Drawn(val shape: Constellation, val body: PlayBody, val begun: Double, val filled: List<Int>, val kind: Kind, val kept: Constellations.Shown? = null)

	private fun drawn(): Drawn? {
		if (!open) return null
		picked?.let { id -> told.firstOrNull { it.plan.id == id }?.let { shown -> view.play.body(shown.plan.path)?.let { return Drawn(shown.plan.shape, it, shown.plan.begun, shown.filled, shown.plan.kind, shown) } } }
		return made?.let { Drawn(it, body!!, begun, emptyList(), kind) }
	}

	/** The place picked for the next ship, and those there's nothing in, nor on its way to; the first of those, with none picked. */
	private var chosenPlace: Int? = null
	private fun free(it: Constellations.Shown) = (0 until it.plan.count).filter { n -> n !in it.filled && n !in it.coming }
	private fun next(it: Constellations.Shown): Int? = free(it).let { all -> chosenPlace?.takeIf { n -> n in all } ?: all.firstOrNull() }

	/** Whether there's a ship by the player to send to one. */
	private fun sends() = (Sending.computer()?.programs ?: 0) >= Voyages.TRANSFERS && !Sending.sent

	/** Which place of those there are [id] is ([Constellations.placeOf]); null if it's none. */
	fun place(id: UUID) = Constellations.placeOf(told.map { it.plan }, id)

	/** The empty place at ([px], [py]) picked for the next ship; whether there's one. */
	fun pick(px: Double, py: Double): Boolean {
		val it = drawn()?.takeIf { d -> d.kept != null && sends() } ?: return false
		val gone = it.shape.gone(it.body.gm, view.now - it.begun)
		val way = DoubleArray(3); val at = DoubleArray(3)
		for (n in free(it.kept!!)) {
			it.shape.way(n, gone, way)
			val p = DoubleArray(3) { c -> view.place(it.body)[c] + way[c] * it.shape.radius }
			if (view.screen(p, at) && !view.hidden(p) && hypot(at[0] - px, at[1] - py) <= 7 * MapLook.scale()) { chosenPlace = n; return true }
		}
		return false
	}

	fun update() {
		if (!open && !view.plan.toShip) return
		if (Util.getMillis() - asked > ASK) { asked = Util.getMillis(); AstronauticsNetwork.toServer(Constellations.Ask(view.play.system.star.id)) }
		if (!open) return
		if (!planet(view.focus)) { open = false; return }
		if (view.focus !== body) begin(view.focus)
		if (picked != null && told.none { it.plan.id == picked }) picked = null
		find()
	}

	/** Each plane's way round. */
	fun lines(quad: (DoubleArray, DoubleArray, Int, Int) -> Unit) {
		val it = drawn() ?: return
		val centre = view.place(it.body)
		val gone = it.shape.gone(it.body.gm, view.now - it.begun)
		val way = DoubleArray(3); val p = DoubleArray(3)
		for (plane in 0 until it.shape.planes) {
			var last: DoubleArray? = null
			for (k in 0..STEPS) {
				it.shape.way(plane * it.shape.each, gone + 2 * PI * k / STEPS, way)
				for (c in 0..2) p[c] = centre[c] + way[c] * it.shape.radius
				val at = DoubleArray(3)
				if (!view.screen(p, at) || view.hidden(p)) { last = null; continue }
				last?.let { from -> quad(from, at, LINE, LINE) }
				last = at
			}
		}
	}

	/** The ground marked by how many see it, each one's place, and the panel. */
	fun marks(graphics: GuiGraphics, width: Int, mouseX: Int, mouseY: Int) {
		if (!open) return
		val scale = MapLook.scale()
		drawn()?.let { it ->
			val centre = view.place(it.body)
			val gone = it.shape.gone(it.body.gm, view.now - it.begun)
			val p = DoubleArray(3); val at = DoubleArray(3)
			if (it.kind == Kind.GPS) {
				val seen = it.shape.inSight(DOTS, it.body.radius, gone)
				for ((n, dot) in DOTS.withIndex()) {
					// (Facing away: behind it.)
					for (c in 0..2) p[c] = centre[c] + dot[c] * it.body.radius * 1.002
					if (!view.screen(p, at) || view.hidden(p)) continue
					val r = view.pixels(it.body.radius * DOT, at[2]).coerceIn(0.5, 6.0)
					graphics.fill((at[0] - r).toInt(), (at[1] - r).toInt(), max((at[0] + r).toInt(), (at[0] - r).toInt() + 1), max((at[1] + r).toInt(), (at[1] - r).toInt() + 1), SEEN[min(seen[n], 3)])
				}
			}
			val way = DoubleArray(3)
			val next = it.kept?.takeIf { sends() }?.let(::next)
			for (n in 0 until it.shape.count) {
				it.shape.way(n, gone, way)
				for (c in 0..2) p[c] = centre[c] + way[c] * it.shape.radius
				if (!view.screen(p, at) || view.hidden(p)) continue
				MapLook.scaled(graphics, at[0], at[1], scale) { MapLook.diamond(graphics, 0, 0, if (n in it.filled) FILLED else if (n == next) 0xFFFFFF else if (n in it.kept?.coming.orEmpty()) COMING else EMPTY, if (n == next) 4 else 3) }
			}
		}
		graphics.flush()
		panel(graphics, width, mouseX, mouseY)
	}

	private fun panel(graphics: GuiGraphics, width: Int, mouseX: Int, mouseY: Int) {
		val font = Minecraft.getInstance().font
		val body = body ?: return
		val here = told.filter { it.plan.path == body.path }
		val shown = here.firstOrNull { it.plan.id == picked }
		val lines = ArrayList<Triple<Component, Int, Row>>()
		fun line(text: Component, colour: Int = 0xFFD0D0D0.toInt(), press: (() -> Unit)? = null, scroll: ((Int) -> Unit)? = null) { lines += Triple(text, colour, Row(text.string, lines.size * ROW, press, scroll)) }
		fun word(key: String, vararg of: Any) = Component.translatable("map.astronautics.satellites.$key", *of)
		/** Who they're for, and those there are to choose from: pressed, [set]. */
		fun settings(access: Access, chosen: List<Someone>, mine: Boolean, set: (Access, List<Someone>) -> Unit) {
			line(word("access", Component.translatable("screen.astronautics.satellite.access.${access.name.lowercase()}")), if (mine) WHITE else 0xFFD0D0D0.toInt(), if (mine) ({ set(Access.entries[(access.ordinal + 1) % Access.entries.size], chosen) }) else null)
			if (access != Access.CHOSEN) return
			val game = Minecraft.getInstance()
			val others = game.connection?.onlinePlayers.orEmpty().filter { it.profile.id != game.player?.uuid }.map { Someone(it.profile.id, it.profile.name) }
			for (who in (chosen + others).distinctBy { it.id }.take(WHO)) {
				val on = chosen.any { it.id == who.id }
				line(word(if (on) "with" else "without", who.name), if (on) FILLED or MapLook.BLACK else 0xFF909090.toInt(), if (mine) ({ set(access, if (on) chosen.filter { it.id != who.id } else chosen + who) }) else null)
			}
		}
		if (shown != null) {
			val it = shown.plan
			line(word(if (it.kind == Kind.GPS) "gps" else "survey"))
			line(word("high", WaypointMarks.distance((it.radius - body.radius) * SphereFrames.SYSTEM_GRID)))
			settings(it.access, it.chosen, shown.mine) { access, chosen -> it.copy(access = access, chosen = chosen).let { plan ->
				AstronauticsNetwork.toServer(Constellations.Keep(plan)); told = told.map { each -> if (each.plan.id == plan.id) Constellations.Shown(plan, each.mine, each.owner, each.filled) else each }
			} }
			line(word("filled", shown.filled.size, it.count), if (shown.filled.size == it.count) FILLED or MapLook.BLACK else MapLook.AMBER)
			// (The ship the player's by sent to one of its places: scrolled, another.)
			val computer = Sending.computer()
			val to = computer?.plan?.goal?.ship
			val name = Minecraft.getInstance().level?.let { level -> computer?.let { c -> PilotInput.shipAt(level, c.blockPos) } }?.let { id -> view.ships.firstOrNull { ship -> ship.ship.id == id } }?.ship?.name?.takeIf { n -> n.isNotBlank() }
			if (to != null && Constellations.placeOf(listOf(it), to) != null) line(if (name == null) word("sending_this") else word("sending", name), 0xFFFFD8A0.toInt(), { Sending.stop() })
			else if (sends()) next(shown)?.let { n ->
				line(word("send", name ?: word("this_ship"), n + 1), MapLook.AMBER, { Sending.meet(it.star, Constellations.place(it.id, n)); chosenPlace = null }, { by -> free(shown).let { all -> chosenPlace = all[(all.indexOf(n) + by).mod(all.size)] } })
			}
			if (!shown.mine) line(word("owner", shown.owner))
			else line(word("drop"), 0xFFFF8070.toInt(), { AstronauticsNetwork.toServer(Constellations.Drop(it.id)); picked = null })
			line(word("new"), WHITE, { picked = null })
		} else {
			line(word("for", word(if (kind == Kind.GPS) "gps" else "survey")), WHITE, { kind = if (kind == Kind.GPS) Kind.SURVEY else Kind.GPS; if (kind == Kind.SURVEY) { over = Over.WHOLE; high = min(high, SURVEYS) }; count = null; change() })
			val still = still(body)
			if (kind == Kind.GPS) line(word("over", word(if (over == Over.WHOLE) "whole" else "side", body.name)), if (still == null) 0xFF808080.toInt() else WHITE, still?.let { r -> {
				if (over == Over.WHOLE) { over = Over.SIDE; high = (r - body.radius) * SphereFrames.SYSTEM_GRID; view.facing().let { turned = atan2(-it[2], it[0]) } } else over = Over.WHOLE
				count = null; change()
			} })
			line(word("high", WaypointMarks.distance(high)), if (over == Over.SIDE) 0xFFD0D0D0.toInt() else WHITE, null, if (over == Over.SIDE) null else { by ->
				high = (high * 1.1.pow(by)).coerceIn(least(body), (most(body) - body.radius) * SphereFrames.SYSTEM_GRID); count = null; change()
			})
			val it = made?.takeIf { finding == null && !stale }
			line(if (it == null) word(if (finding != null || stale) "finding" else "toolow") else word(if (count == null) "takes" else "count", it.count), WHITE, { count = null; change() }, { by -> made?.let { now -> count = (now.count + by).coerceIn(1, Constellation.MOST); change() } })
			if (it != null) {
				if (kind == Kind.GPS) line(word("share", "%.0f".format(100 * share)), if (share > 0.995) FILLED or MapLook.BLACK else MapLook.AMBER)
				else if (Survey.finest(high) == null) line(word("blind"), 0xFFFF8070.toInt())
				settings(access, chosen, true) { access, chosen -> this.access = access; this.chosen = chosen }
				line(word("keep"), MapLook.AMBER, {
					val plan = Plan(UUID.randomUUID(), kind, view.play.system.star.id, body.path, begun, it, access, chosen)
					AstronauticsNetwork.toServer(Constellations.Keep(plan)); picked = plan.id; told = told + Constellations.Shown(plan, true, "", emptyList())
				})
			}
		}
		for (other in here.filter { it !== shown }.take(6)) line(word("kept", word(if (other.plan.kind == Kind.GPS) "gps" else "survey"), other.filled.size, other.plan.count), 0xFF9FE8FF.toInt(), { picked = other.plan.id })
		tall = 22 + lines.size * ROW + 4
		corner = width - WIDE - 5 to TOP
		val (x, y) = corner
		MapLook.panel(graphics, x, y, WIDE, tall)
		graphics.drawString(font, word("title", body.name), x + 8, y + 8, 0xFFFFFFA0.toInt())
		for ((text, colour, row) in lines) {
			val top = y + 20 + row.y
			if ((row.press != null || row.scroll != null) && mouseX in x + 4 until x + WIDE - 4 && mouseY in top until top + ROW) graphics.fill(x + 4, top, x + WIDE - 4, top + ROW, 0xFF4A688A.toInt())
			graphics.drawString(font, text, x + 8, top + 2, colour)
		}
		rows = lines.map { it.third }
	}

	private fun inside(x: Double, y: Double) = open && x >= corner.first && x < corner.first + WIDE && y >= corner.second && y < corner.second + tall
	private fun row(y: Double) = rows.getOrNull(((y - corner.second - 20) / ROW).let { if (it < 0) -1 else it.toInt() })

	fun pressed(x: Double, y: Double): Boolean { if (!inside(x, y)) return false; row(y)?.press?.invoke(); return true }
	fun scrolled(x: Double, y: Double, by: Double): Boolean { if (!inside(x, y)) return false; row(y)?.scroll?.invoke(if (by > 0) 1 else -1); return true }

	/** The room its panel takes ([left, top, right, bottom]), so no words are put under it; null while it's shut. */
	fun covers(): DoubleArray? = if (!open) null else doubleArrayOf(corner.first.toDouble(), corner.second.toDouble(), corner.first + WIDE.toDouble(), corner.second + tall.toDouble())

	/** For tests: what's being made, how much of the world has enough of them in sight, and the panel's row [n] pressed or scrolled. */
	fun made(): Constellation? = made?.takeIf { finding == null && !stale }
	fun shares() = share
	fun press(n: Int) = rows[n].press!!.invoke()
	fun press(text: String) = (rows.firstOrNull { text in it.text } ?: error("no $text in ${rows.map { it.text }}")).press!!.invoke()
	fun scroll(n: Int, by: Int) = rows[n].scroll!!.invoke(by)
	fun kept() = told

	private companion object {
		const val ASK = 1000L
		/** The most players it lists. */
		const val WHO = 5
		const val STEPS = 120
		const val ROW = 12
		const val WIDE = 150
		/** Under the button that shuts the map. */
		const val TOP = 30
		const val WHITE = 0xFFFFFFFF.toInt()
		const val LINE = 0xB0FFB84D.toInt()
		const val EMPTY = 0xFFB84D
		const val FILLED = 0x60E070
		const val COMING = 0x6FD3FF
		/** As high as a survey's begun with (blocks). */
		const val SURVEYS = 500_000.0
		/** The ground's marks: their places, how big one is (the world's radii), and by how many see it. */
		val DOTS = Constellation.places(1400)
		const val DOT = 0.018
		val SEEN = intArrayOf(0x90D04030.toInt(), 0x90E07828.toInt(), 0x90E8C830.toInt(), 0x9048C860.toInt())
	}
}
