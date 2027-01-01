package net.kernelpanicsoft.astronautics.client.map

import dev.ryanhcode.sable.Sable
import net.kernelpanicsoft.astronautics.client.flight.FlightWords
import net.kernelpanicsoft.astronautics.content.flight.Flight
import net.kernelpanicsoft.astronautics.content.flight.FlightMark
import net.kernelpanicsoft.astronautics.content.flight.PilotInput
import net.kernelpanicsoft.astronautics.content.flight.plan.Arrivals
import net.kernelpanicsoft.astronautics.content.flight.plan.Errands
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlock
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputerBlockEntity
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightComputers
import net.kernelpanicsoft.astronautics.content.flight.plan.FlightPlan
import net.kernelpanicsoft.astronautics.content.flight.plan.Goal
import net.kernelpanicsoft.astronautics.content.flight.plan.Voyages
import net.kernelpanicsoft.astronautics.content.flight.plan.Warps
import net.kernelpanicsoft.astronautics.content.warp.WarpCoreBlockEntity
import net.kernelpanicsoft.astronautics.network.AstronauticsNetwork
import net.kernelpanicsoft.astronautics.physics.galaxy.Burn
import net.kernelpanicsoft.astronautics.physics.galaxy.Falling
import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.PlayBody
import net.kernelpanicsoft.astronautics.physics.galaxy.Trajectory
import net.kernelpanicsoft.astronautics.space.GlobeMaps
import net.kernelpanicsoft.astronautics.space.PlanetGravity
import net.kernelpanicsoft.astronautics.space.ShipOrbits
import net.kernelpanicsoft.astronautics.space.SpaceClock
import net.kernelpanicsoft.astronautics.space.SphereFrames
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.Vec3
import org.lwjgl.glfw.GLFW
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A ship's flight plan on its system's map ([view]; docs/space.md: flight plans), for whoever's aboard with a flight computer: the way it goes,
 * burn by burn, on into whatever pulls it next. Its way clicked, a burn's put there; one picked is dragged along it, pulled by its six
 * marks (or set in its panel: clicked or scrolled, a metre a second at a time, ten with Shift, a tenth with Ctrl), and everything after it
 * follows. What's past into another body's pull is drawn round that where it'll be then; round it as it is, while it's looked at.
 */
class PlanView(private val view: SystemView) {
	private val play = view.play

	/** The computer whose plan it is, and its ship. */
	private var computer: FlightComputerBlockEntity? = null
	private var ship: UUID? = null
	private var looked = 0L

	/** The plan as it is here (ahead of the server's word for it while it's being changed), and what it was made from. */
	private var burns: List<Burn> = emptyList()
	private var from: FlightPlan? = null
	private var edited = 0L
	private var sent = 0L
	private var unsent = false

	/** The way it goes, from where its ship was told to be. */
	var path: Trajectory? = null
		private set
	private var track: ShipOrbits.Track? = null
	private var drawn: List<Drawn> = emptyList()

	/** The burn picked, or −1. */
	var picked = -1
		private set

	/** What's held by the mouse: the burn itself, or one of its marks. */
	private var held: FlightMark? = null
	private var moving = false

	private val now: Double get() = view.now

	/** Whether there's a plan to be made here: a computer aboard, and its ship in this system's space. */
	val here: Boolean get() = path != null

	/** The body whose ground its ship's on, in this system; null in space. */
	private var ground: PlayBody? = null

	/** On the ground, the orbit it'd be come up to, were it to go up now: what's planned there is from then on. When that was worked out (ms). */
	private var lift: Falling? = null
	private var lifted = 0L

	/** Whether what's planned is waiting for its ship to have come up to orbit. */
	private val rising: Boolean get() = from?.before == true && lift == null

	/** Sent somewhere while the game's held still: it's not been seen to yet. */
	private var waits = false

	/** What it's round, or on; and whether it's there to be sent anywhere: a computer aboard, its ship in this system. */
	private val on: PlayBody? get() = path?.arcs?.get(0)?.body ?: ground
	val ready: Boolean get() = on != null || away

	/** Whether its ship's by another star, or between them: it's sent here at warp, or not at all. By what of its drives, and how far it is (blocks). */
	private val away: Boolean get() = on == null && ship != null
	private var drive: WarpCoreBlockEntity? = null
	private var far = 0.0

	/** Whether [id]'s way is drawn by this. */
	fun draws(id: UUID) = here && id == ship

	/** A stretch as it's drawn: its [points] (from its body's middle) and when each is; where they are on the screen this frame. */
	private class Drawn(val arc: Trajectory.Arc, val n: Int, val burns: Int, val points: List<DoubleArray>, val times: DoubleArray) {
		val x = DoubleArray(points.size)
		val y = DoubleArray(points.size) { Double.NaN }
	}

	private fun find() {
		if (Util.getMillis() - looked < 500 && computer?.isRemoved != true) return
		looked = Util.getMillis()
		val game = Minecraft.getInstance()
		val level = game.level ?: return
		val at = game.player?.position() ?: return
		computer = Flight.loaded(level).mapNotNull { level.getBlockEntity(it) as? FlightComputerBlockEntity }
			.map { it to Sable.HELPER.distanceSquaredWithSubLevels(level, at, Vec3.atCenterOf(it.blockPos)) }.filter { it.second < REACH * REACH }.minByOrNull { it.second }?.first
			?.let { near -> FlightComputers.guiding(level, near.blockPos) }
		ship = computer?.let { PilotInput.shipAt(level, it.blockPos) }
		drive = ship?.let { Warps.drive(level, it, false) }
		far = Warps.far(level, at, play.system.star.id) ?: 0.0
		ground = if (ship == null) null else PlanetGravity.of(level)?.takeIf { it.star == play.system.star.id }?.let { play.body(it.body.path) }
	}

	/** Brought up to now: the plan as told, and the way it goes as its ship's told to be. */
	fun update() {
		find()
		val now = computer?.plan
		if (!Minecraft.getInstance().isPaused) waits = false
		if (now == null) { burns = emptyList(); lift = null; path = null; drawn = emptyList(); picked = -1; from = null; track = null; return }
		if (unsent && Util.getMillis() - sent > SENDS) send()
		var changed = lift(now)
		if (now !== from && !moving && held == null && !unsent && Util.getMillis() - edited > SETTLES) {
			val was = burns.getOrNull(picked)
			from = now
			burns = if (now.star == play.system.star.id && now.before == (lift != null)) now.burns.map { it.copy(time = it.time + (lift?.t ?: 0.0)) } else emptyList()
			picked = if (was == null) -1 else burns.indices.minByOrNull { abs(burns[it].time - was.time) }?.takeIf { abs(burns[it].time - was.time) < 1.0 } ?: -1
			changed = true
		}
		val told = view.ships.firstOrNull { it.ship.id == ship }
		if (told !== track) { track = told; changed = true }
		if (changed) follow()
	}

	/** Where it'd come up to orbit from the ground brought up to now, its burns with it, for [plan]; whether that's changed. */
	private fun lift(plan: FlightPlan): Boolean {
		val was = lift
		val level = Minecraft.getInstance().level
		val body = ground
		if (track != null || level == null || body == null || plan.goal != null && !plan.before) { lift = null; if (was != null) { burns = emptyList(); from = null }; return was != null }
		// (On its way up already, it's as it was left; and it's let be while a burn's held.)
		if (was != null && (plan.goal != null || held != null || moving || Util.getMillis() - lifted < LIFTS || abs(was.t - now) < 1e-9)) return false
		lifted = Util.getMillis()
		val at = InSystem.now(level, Minecraft.getInstance().player!!.position(), now)?.at ?: return false
		val centre = DoubleArray(3).also { play.position(body, now, it) }
		val next = Arrivals.lifted(body, DoubleArray(3) { at[it] - centre[it] }, now)
		lift = next
		if (was == null) { burns = emptyList(); from = null } else burns = burns.map { it.copy(time = it.time - was.t + next.t) }
		return true
	}

	private fun follow() {
		val lift = lift
		val track = track
		val path = if (track != null) Trajectory(play, track.body, track.ship.r.toDoubleArray(), track.ship.v.toDoubleArray(), track.told, burns)
			else if (lift != null) Trajectory(play, lift.body, lift.r, lift.v, lift.t, burns)
			else { path = null; drawn = emptyList(); return }
		this.path = path
		var burnt = 0
		drawn = path.arcs.mapIndexed { n, arc ->
			val times = ArrayList<Double>()
			// (Closer together where it turns faster: near in.)
			val at = DoubleArray(3); val v = DoubleArray(3)
			val lap = arc.conic.period
			val least = (min(arc.to, arc.from + (if (lap.isFinite()) lap else Double.MAX_VALUE)) - arc.from) / MOST
			// (Waiting for a burn many laps off, a lap's drawn.)
			val last = if (lap.isFinite()) max(arc.from, arc.to - lap) else arc.from
			var t = if (n == 0) arc.from else last
			val end = if (n == 0 && lap.isFinite()) min(arc.to, arc.from + lap) else arc.to
			while (t < end && times.size < MOST) {
				times += t
				arc.conic.at(t, at, v)
				t += max(TURN * length(at) / max(length(v), 1e-30), least)
			}
			times += end
			val points = times.map { s -> DoubleArray(3).also { arc.conic.at(s, it, null) } }
			Drawn(arc, n, burnt, points, times.toDoubleArray()).also { if (arc.end == Trajectory.End.BURN) burnt++ }
		}
	}

	private fun length(a: DoubleArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])

	/** Where the middle of what [arc]'s round is drawn: where it is, if it's round it now, or it's what's looked at; else where it'll be as it's come to. */
	private fun centre(arc: Trajectory.Arc): DoubleArray = if (now(arc)) view.place(arc.body) else DoubleArray(3).also { play.position(arc.body, arc.from, it) }

	private fun now(arc: Trajectory.Arc): Boolean = arc.body === path!!.arcs[0].body || arc.body === view.focus || arc.body.star >= 0

	/** Its lines, each [quad] from one place on the screen to the next in a colour. */
	fun lines(quad: (DoubleArray, DoubleArray, Int, Int) -> Unit) {
		val p = DoubleArray(3)
		for (part in drawn) {
			val centre = centre(part.arc)
			val colour = if (part.burns == 0) COAST else AFTER[(part.burns - 1) % AFTER.size]
			var last: DoubleArray? = null
			for ((k, point) in part.points.withIndex()) {
				for (c in 0..2) p[c] = centre[c] + point[c]
				val at = DoubleArray(3)
				if (!view.screen(p, at) || view.hidden(p)) { part.y[k] = Double.NaN; last = null; continue }
				part.x[k] = at[0]; part.y[k] = at[1]
				last?.let { quad(it, at, colour, colour) }
				last = at
			}
		}
	}

	// --- Its burns ---

	/** Where burn [n] is on the screen, and its marks' places round it; null out of sight, or never come to. */
	private class Node(val x: Double, val y: Double, val marks: List<Triple<FlightMark, Double, Double>>, val r: DoubleArray, val v: DoubleArray)

	private fun node(n: Int): Node? {
		val part = drawn.filter { it.arc.end == Trajectory.End.BURN }.getOrNull(n) ?: return null
		val r = DoubleArray(3); val v = DoubleArray(3)
		part.arc.conic.at(part.arc.to, r, v)
		val centre = centre(part.arc)
		val p = DoubleArray(3) { centre[it] + r[it] }
		val at = DoubleArray(3)
		if (!view.screen(p, at) || view.hidden(p)) return null
		val scale = MapLook.scale()
		val (pro, normal, out) = Burn.axes(r, v)
		// (Each a little way along its own way, as it's seen; one coming straight at you still has a way to be pulled.)
		val step = view.distance * 1e-3
		fun mark(mark: FlightMark, axis: DoubleArray, sign: Double): Triple<FlightMark, Double, Double> {
			val there = DoubleArray(3)
			view.screen(DoubleArray(3) { p[it] + sign * step * axis[it] }, there)
			val dx = there[0] - at[0]; val dy = there[1] - at[1]
			val full = view.pixels(step, at[2])
			val l = hypot(dx, dy).coerceAtLeast(1e-9)
			val long = ARM * scale * (0.45 + 0.55 * min(l / full, 1.0))
			return Triple(mark, at[0] + dx / l * long, at[1] + dy / l * long)
		}
		return Node(at[0], at[1], listOf(mark(FlightMark.PROGRADE, pro, 1.0), mark(FlightMark.RETROGRADE, pro, -1.0), mark(FlightMark.NORMAL, normal, 1.0),
			mark(FlightMark.ANTINORMAL, normal, -1.0), mark(FlightMark.RADIAL_OUT, out, 1.0), mark(FlightMark.RADIAL_IN, out, -1.0)), r, v)
	}

	/** Its marks and words over the lines, and its panel. */
	fun marks(graphics: GuiGraphics, width: Int, claim: (String, Double, Double) -> Boolean) {
		if (!here) { if (ready) { place(graphics); panel(graphics, width) }; return }
		val scale = MapLook.scale()
		val t = now
		fun word(x: Double, y: Double, text: Component, colour: Int) {
			if (claim(text.string, x, y + 8 * scale)) MapLook.scaled(graphics, x, y, scale) { MapLook.strip(graphics, 0, 8, text, colour) }
		}
		for (part in drawn) {
			val arc = part.arc
			val end = part.points.lastIndex
			// (Where it goes in or out of another's pull, or into the ground; and how near it comes to what it goes to.)
			val told = when (arc.end) {
				Trajectory.End.IN -> Component.translatable("map.astronautics.plan.in", arc.next!!.name, FlightWords.clock(arc.to - t))
				Trajectory.End.OUT -> Component.translatable("map.astronautics.plan.out", arc.body.name, FlightWords.clock(arc.to - t))
				Trajectory.End.HIT -> Component.translatable("map.astronautics.plan.hit", arc.body.name, FlightWords.clock(arc.to - t))
				else -> null
			}
			if (told != null && !part.y[end].isNaN()) {
				MapLook.scaled(graphics, part.x[end], part.y[end], scale) { MapLook.diamond(graphics, 0, 0, if (arc.end == Trajectory.End.HIT) BAD else CROSS, 3) }
				word(part.x[end], part.y[end], told, if (arc.end == Trajectory.End.HIT) BAD else 0xFFFFFF)
			}
			if (part.n > 0 && !now(arc)) {
				val at = DoubleArray(3)
				val centre = centre(arc)
				if (view.screen(centre, at) && !view.hidden(centre)) {
					val r = max(view.pixels(arc.body.radius, at[2]), 3.0 * scale)
					for (k in 0 until 24) MapLook.line(graphics, at[0] + r * cos(k * RING), at[1] + r * sin(k * RING), at[0] + r * cos((k + 0.6) * RING), at[1] + r * sin((k + 0.6) * RING), 1f, GHOST)
					word(at[0], at[1] + r, Component.translatable("map.astronautics.plan.then", arc.body.name), 0xB8C4D0)
				}
			}
			// (Its nearest and farthest, after the last burn that's planned.)
			if (part.burns > 0 && part.burns == path!!.burnt) apsis(arc, true)?.let { (x, y, text) -> word(x, y, text, 0xFFD8A0) }
			if (part.burns > 0 && part.burns == path!!.burnt) apsis(arc, false)?.let { (x, y, text) -> word(x, y, text, 0xFFD8A0) }
		}
		graphics.flush()
		for (n in burns.indices) {
			val node = node(n) ?: continue
			MapLook.scaled(graphics, node.x, node.y, scale) {
				MapLook.disk(graphics, -5, -5, 10, MapLook.BLACK)
				MapLook.disk(graphics, -4, -4, 8, if (n == picked) MapLook.AMBER else FlightMark.BURN.colour)
				MapLook.disk(graphics, -2, -2, 4, MapLook.BLACK)
			}
			if (n != picked) continue
			graphics.flush()
			for ((mark, x, y) in node.marks) {
				MapLook.line(graphics, node.x + (x - node.x) * 0.25, node.y + (y - node.y) * 0.25, node.x + (x - node.x) * 0.75, node.y + (y - node.y) * 0.75, 1f, (mark.colour and 0xFFFFFF) or 0x90000000.toInt())
				Navball.mark(graphics, mark, x, y, scale * if (mark == held) 1.0 else 0.75)
			}
		}
		graphics.flush()
		place(graphics)
		panel(graphics, width)
	}

	/** Where [arc] is nearest ([near]) or farthest from what it's round, if it gets there, and what that is above its ground. */
	private fun apsis(arc: Trajectory.Arc, near: Boolean): Triple<Double, Double, Component>? {
		val conic = arc.conic
		val high = (if (near) conic.periapsis else conic.apoapsis) - arc.body.radius
		if (!high.isFinite() || high < 0.0 || conic.eccentricity < 1e-3) return null
		val lap = conic.period
		var at = conic.periapsisAt + if (near) 0.0 else lap / 2
		if (lap.isFinite()) while (at < arc.from) at += lap
		if (at < arc.from || at > arc.to) return null
		val centre = centre(arc)
		val p = DoubleArray(3).also { conic.at(at, it, null) }
		for (k in 0..2) p[k] += centre[k]
		val on = DoubleArray(3)
		if (!view.screen(p, on) || view.hidden(p)) return null
		return Triple(on[0], on[1], Component.translatable(if (near) "map.astronautics.plan.near" else "map.astronautics.plan.far", WaypointMarks.distance(high * SphereFrames.SYSTEM_GRID)))
	}

	// --- Its panel ---

	private var left = 0
	private val rows = listOf("time", "prograde", "normal", "radial")

	/** As soon as there may be a burn: from now on, or from when it's come up to orbit. */
	private val soonest: Double get() = (lift?.t ?: now) + 1.0

	private fun value(burn: Burn, row: Int) = when (row) { 1 -> burn.prograde; 2 -> burn.normal; else -> burn.radial } * SphereFrames.SYSTEM_GRID

	private fun with(burn: Burn, row: Int, by: Double): Burn {
		val d = by / SphereFrames.SYSTEM_GRID
		return when (row) {
			0 -> burn.copy(time = max(burn.time + by, soonest))
			1 -> burn.copy(prograde = burn.prograde + d)
			2 -> burn.copy(normal = burn.normal + d)
			else -> burn.copy(radial = burn.radial + d)
		}
	}

	private val high get() = if (burns.getOrNull(picked) != null) TOP + rows.size * ROW + 3 * 11 + 22 else goes + if (meets != null || to != null) GO + (if (to?.let(::lands) == true) 16 else 0) else 0

	/** The ship it's on its way to, or might be: the one picked. */
	private val meets: ShipOrbits.Track? get() = goal?.let { to -> view.ships.firstOrNull { it.ship.id == to.ship } } ?: if (goal != null) null else view.chosen()?.takeIf { it.ship.id != ship && it.body.star < 0 }

	// (Where it might be sent: what's looked at, how far out; and where it's on its way to.)
	private val goal: Goal? get() = from?.goal?.takeIf { from?.star == play.system.star.id }
	private val to: PlayBody? get() = goal?.let { play.body(it.body) } ?: view.focus.takeIf { it.star < 0 || away }
	private val chosen = HashMap<PlayBody, Double>()

	/** How far its circle round [body] is to be from its middle. */
	private fun radius(body: PlayBody): Double = (chosen[body] ?: 0.0).coerceIn(Voyages.low(body), Voyages.far(body))

	/** Its height a step ([way] 1 or −1) up or down: a tenth, or as much again with Shift, a hundredth with Ctrl. */
	private fun raise(body: PlayBody, way: Int) {
		val by = if (Screen.hasShiftDown()) 2.0 else if (Screen.hasControlDown()) 1.01 else 1.1
		chosen[body] = body.radius + (radius(body) - body.radius) * if (way > 0) by else 1.0 / by
		chosen[body] = radius(body)
	}

	/** Whether it's on its way to a ship, or a place for one. */
	val toShip: Boolean get() = goal?.ship != null

	/** Where in its panel (down it) going somewhere is. */
	private val goes get() = if (burns.isEmpty()) 34 else 20 + burns.size * 12 + 4

	/** The program its computer lacks to go to [body]; null if it has it. */
	private fun lacks(body: PlayBody): Component? = (if (ground != null || away && Minecraft.getInstance().level?.let(PlanetGravity::of) != null) Voyages.ARRIVALS else on?.let { Voyages.takes(it, body) } ?: Voyages.TRANSFERS).takeIf { it > (computer?.programs ?: 0) }?.let { FlightComputerBlock.program(it).description }

	/** The ship sent to what's looked at, as high up as it's been set; or, on its way somewhere, no more. */
	fun go() {
		val computer = computer ?: return
		waits = Minecraft.getInstance().isPaused
		if (goal == null && lift != null && burns.isNotEmpty()) {
			if (computer.programs < Voyages.ARRIVALS) return
			send()
			AstronauticsNetwork.toServer(FlightComputers.Go(computer.blockPos.asLong(), play.system.star.id, null, 0.0, up = true))
			return
		}
		meets?.takeIf { goal == null }?.let { other ->
			if (computer.programs >= Voyages.TRANSFERS) AstronauticsNetwork.toServer(FlightComputers.Go(computer.blockPos.asLong(), play.system.star.id, null, 0.0, other.ship.id))
			return
		}
		val body = to ?: return
		if (goal == null && lacks(body) != null) return
		AstronauticsNetwork.toServer(FlightComputers.Go(computer.blockPos.asLong(), play.system.star.id, if (goal == null) body.path else null, radius(body)))
	}

	/** Whether it can be landed on [body], looked at: it's ground, and the computer has the program. */
	private fun lands(body: PlayBody): Boolean = goal == null && meets == null && body === view.focus && body.body?.let(GlobeMaps::mapped) == true && (computer?.programs ?: 0) >= Voyages.ARRIVALS

	/** The ship sent down to the place that's picked, or to what's in the middle of the view. */
	fun land() {
		val computer = computer ?: return
		val body = to?.takeIf(::lands) ?: return
		waits = Minecraft.getInstance().isPaused
		val spot = view.spots.picked
		if (spot?.who != null) AstronauticsNetwork.toServer(Errands.Send(computer.blockPos.asLong(), spot.who.id))
		else AstronauticsNetwork.toServer(FlightComputers.Go(computer.blockPos.asLong(), play.system.star.id, body.path, radius(body), land = (spot?.way ?: view.middleGround()).toList()))
	}

	/** Where it'd be landed, marked in the middle; or where it's to be. */
	private fun place(graphics: GuiGraphics) {
		val goal = goal
		val scale = MapLook.scale()
		val at = DoubleArray(3)
		if (goal == null) { if (to?.let(::lands) == true && view.spots.picked == null) view.screen(view.place(view.focus), at) else return }
		else {
			val site = goal.land ?: return
			val body = play.body(goal.body) ?: return
			val way = DoubleArray(3).also { GlobeChart.toLevel(site.toDoubleArray(), SphereFrames.spin(play, body, now), it) }
			val p = DoubleArray(3) { view.place(body)[it] + way[it] * body.radius * 1.001 }
			if (!view.screen(p, at) || view.hidden(p)) return
		}
		val colour = if (goal == null) 0xA0FFB84D.toInt() else MapLook.AMBER
		for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) MapLook.line(graphics, at[0] + dx * 3 * scale, at[1] + dy * 3 * scale, at[0] + dx * 8 * scale, at[1] + dy * 8 * scale, 1f, colour)
		graphics.flush()
	}

	/** Where its button for that is, and that for higher (tests). */
	fun goes(): Pair<Double, Double> = left + WIDE / 2.0 to UP + goes + 10.0
	fun landing(): Pair<Double, Double> = left + WIDE / 2.0 to UP + goes + 42.0
	fun higher(): Pair<Double, Double> = left + PLUS + 6.0 to UP + goes + 26.0

	private fun button(graphics: GuiGraphics, x: Int, y: Int, wide: Int, words: Component, colour: Int = 0xFFFFFFFF.toInt()) {
		graphics.fill(x, y, x + wide, y + 13, MapLook.STEEL)
		graphics.fill(x + 1, y + 1, x + wide - 1, y + 12, MapLook.HULL or (0xFF shl 24))
		graphics.drawCenteredString(Minecraft.getInstance().font, words, x + wide / 2, y + 3, colour)
	}

	private fun going(graphics: GuiGraphics) {
		val meets = meets
		val body = meets?.body ?: to ?: return
		val font = Minecraft.getInstance().font
		val y = UP + goes
		graphics.fill(left + 5, y, left + WIDE - 5, y + 1, MapLook.STEEL)
		if (waits) {
			graphics.drawString(font, Component.translatable("map.astronautics.plan.paused"), left + 7, y + 7, 0xFFFFD8A0.toInt())
			return
		}
		val goal = goal
		if (goal != null) {
			button(graphics, left + WIDE - 45, y + 4, 38, Component.translatable("map.astronautics.plan.stop"), BAD or (0xFF shl 24))
			val words = font.split(if (from?.before == true) Component.translatable("map.astronautics.plan.up") else if (goal.land != null) Component.translatable("map.astronautics.plan.landing", body.name) else if (goal.ship != null && view.satellites.place(goal.ship) != null) Component.translatable("map.astronautics.plan.placing", body.name) else if (goal.ship != null) Component.translatable("map.astronautics.plan.meeting", meets?.let(view::called) ?: Component.translatable("map.astronautics.system.ship"))
				else Component.translatable("map.astronautics.plan.going", body.name, up(body, goal.radius)), WIDE - 58)
			for ((k, line) in words.withIndex()) graphics.drawString(font, line, left + 7, y + 7 + k * 10, 0xFFFFD8A0.toInt())
			val guide = computer?.guide
			if (goal.warp) { if (guide != null) graphics.drawString(font, Component.translatable("map.astronautics.plan.warping", long(guide.lasts)), left + 7, y + 7 + words.size * 10, 0xFFA8B4C0.toInt()) }
			else if (burns.isEmpty() && goal.arrives == null && from?.before != true) graphics.drawString(font, Component.translatable("map.astronautics.plan.finding"), left + 7, y + 7 + words.size * 10, 0xFFA8B4C0.toInt())
			return
		}
		val lacks = if (meets == null) lacks(body) else (if (ground != null) Voyages.ARRIVALS else Voyages.TRANSFERS).let { if ((computer?.programs ?: 0) >= it) null else FlightComputerBlock.program(it).description }
		if (lacks != null) {
			for ((k, line) in font.split(Component.translatable("map.astronautics.plan.needs", lacks), WIDE - 14).withIndex()) graphics.drawString(font, line, left + 7, y + 7 + k * 10, 0xFFA8B4C0.toInt())
			return
		}
		if (lift != null && burns.isNotEmpty()) {
			button(graphics, left + 7, y + 4, WIDE - 14, Component.translatable("map.astronautics.plan.lift"), MapLook.AMBER)
			return
		}
		if (meets != null) {
			button(graphics, left + 7, y + 4, WIDE - 14, Component.translatable("map.astronautics.plan.meet", view.called(meets)), MapLook.AMBER)
			return
		}
		button(graphics, left + 7, y + 4, WIDE - 14, Component.translatable(if (body === on) "map.astronautics.plan.circle" else "map.astronautics.plan.go", body.name), MapLook.AMBER)
		if (away && drive == null || body.star >= 0) return
		button(graphics, left + 7, y + 20, 12, Component.literal("-"))
		button(graphics, left + PLUS, y + 20, 12, Component.literal("+"))
		graphics.drawCenteredString(font, Component.translatable("map.astronautics.plan.high", up(body, radius(body))), left + (19 + PLUS) / 2, y + 23, 0xFFFFFFFF.toInt())
		if (lands(body)) button(graphics, left + 7, y + 36, WIDE - 14, view.spots.picked?.let { Component.translatable(if (it.who == null) "map.astronautics.plan.land_at" else "map.astronautics.plan.go_to", it.name) } ?: Component.translatable("map.astronautics.plan.land"), MapLook.AMBER)
	}

	private fun up(body: PlayBody, radius: Double) = WaypointMarks.distance((radius - body.radius) * SphereFrames.SYSTEM_GRID)

	/** Pressed at ([px], [py]) in that part of its panel; whether it was. */
	private fun pressedGoing(px: Double, py: Double): Boolean {
		val body = meets?.body ?: to ?: return false
		val y = py - UP - goes
		if (y < 0) return false
		val x = px - left
		if (goal != null) { if (y < 18 && x > WIDE - 47) go() } else if (y < 18) go()
		else if (meets != null || lift != null && burns.isNotEmpty()) return true
		else if (y >= 35) { if (lands(body)) land() }
		else if (x in 5.0..21.0) raise(body, -1) else if (x >= PLUS - 2 && x <= PLUS + 14) raise(body, 1)
		return true
	}

	/** What its panel covers of the map: its left and top, its right and bottom; null if there's none. */
	fun covers(width: Int): DoubleArray? = if (!ready) null else doubleArrayOf(width - WIDE - 6.0, UP.toDouble(), width - 6.0, UP.toDouble() + high)

	private fun panel(graphics: GuiGraphics, width: Int) {
		val font = Minecraft.getInstance().font
		left = width - WIDE - 6
		MapLook.panel(graphics, left, UP, WIDE, high)
		val x = left + 7
		val burn = burns.getOrNull(picked)
		fun text(words: Component, x: Int, y: Int, colour: Int = 0xFFE8EEF4.toInt()) = graphics.drawString(font, words, x, y, colour)
		fun right(words: Component, to: Int, y: Int, colour: Int = 0xFFE8EEF4.toInt()) = graphics.drawString(font, words, to - font.width(words), y, colour)
		if (burn == null) {
			text(Component.translatable(if (lift != null || rising) "map.astronautics.plan.before" else "map.astronautics.plan"), x, UP + 7, 0xFFFFFFA0.toInt())
			if (burns.isEmpty() && here) text(Component.translatable(if (rising) "map.astronautics.plan.rising" else "map.astronautics.plan.hint"), x, UP + 20, 0xFFA8B4C0.toInt())
			for ((n, each) in burns.withIndex()) {
				text(Component.literal("${n + 1}  " + FlightWords.clock(each.time - now)), x, UP + 20 + n * 12)
				right(speed(each.size * SphereFrames.SYSTEM_GRID), left + WIDE - 7, UP + 20 + n * 12, FlightMark.BURN.colour)
			}
			val drive = drive
			if (away && goal == null) text(if (drive == null) Component.translatable("map.astronautics.plan.no_warp") else Component.translatable("map.astronautics.plan.at_warp", "%.1f".format(Warps.top(drive)), long(Warps.takes(drive, far, true))), x, UP + 20, 0xFFA8B4C0.toInt())
			going(graphics)
			return
		}
		text(Component.translatable("map.astronautics.plan.burn", picked + 1, burns.size), x, UP + 7, 0xFFFFFFA0.toInt())
		right(Component.translatable("map.astronautics.plan.delete"), left + WIDE - 7, UP + 7, BAD or (0xFF shl 24))
		for ((k, row) in rows.withIndex()) {
			val y = UP + TOP + k * ROW
			text(Component.translatable("map.astronautics.plan.$row"), x, y + 3, when (k) { 0 -> 0xFFA8B4C0.toInt(); 1 -> FlightMark.PROGRADE.colour; 2 -> FlightMark.NORMAL.colour; else -> FlightMark.RADIAL_OUT.colour })
			for ((side, sign) in listOf(MINUS to "-", PLUS to "+")) {
				graphics.fill(left + side, y, left + side + 12, y + 12, MapLook.STEEL)
				graphics.fill(left + side + 1, y + 1, left + side + 11, y + 11, MapLook.HULL or (0xFF shl 24))
				graphics.drawCenteredString(font, sign, left + side + 6, y + 2, 0xFFFFFFFF.toInt())
			}
			val words = if (k == 0) Component.literal(FlightWords.clock(burn.time - now)) else speed(value(burn, k))
			graphics.drawCenteredString(font, words, left + (MINUS + 12 + PLUS) / 2, y + 2, 0xFFFFFFFF.toInt())
		}
		var y = UP + TOP + rows.size * ROW + 3
		text(Component.translatable("map.astronautics.plan.total"), x, y, 0xFFA8B4C0.toInt())
		right(speed(burn.size * SphereFrames.SYSTEM_GRID), left + WIDE - 7, y, FlightMark.BURN.colour)
		y += 11
		// (How long it burns: by what the server's found its engines to give, for the first.)
		val pull = computer?.guide?.takeIf { it.lasts.isFinite() && it.lasts > 0 }?.let { it.left / it.lasts }
		text(Component.translatable("map.astronautics.plan.lasts"), x, y, 0xFFA8B4C0.toInt())
		right(Component.literal(pull?.let { FlightWords.clock(burn.size * SphereFrames.SYSTEM_GRID / it) } ?: "—"), left + WIDE - 7, y)
		y += 11
		drawn.lastOrNull { it.burns == picked + 1 }?.let { outcome(it) }?.let { for ((k, line) in font.split(it, WIDE - 14).withIndex()) graphics.drawString(font, line, x, y + k * 10, 0xFFFFD8A0.toInt()) }
	}

	/** How long so many [seconds] are: by the clock, or in days if they're many. */
	private fun long(seconds: Double): String = if (!seconds.isFinite()) "—" else if (seconds < 2 * 86_400) FlightWords.clock(seconds) else "%,.0f d".format(seconds / 86_400)

	private fun speed(v: Double): Component = Component.translatable("map.astronautics.plan.speed", "%,.1f".format(v + 0.0).let { if (it == "-0.0") "0.0" else it })

	/** What comes of a burn: where [part], its last stretch, has it end up. */
	private fun outcome(part: Drawn): Component? {
		val conic = part.arc.conic
		val r = part.arc.body.radius
		fun high(d: Double) = WaypointMarks.distance((d - r) * SphereFrames.SYSTEM_GRID)
		return if (conic.periapsis < r) Component.translatable("map.astronautics.plan.hits", part.arc.body.name)
			else if (conic.apoapsis.isInfinite()) Component.translatable("map.astronautics.plan.passes", part.arc.body.name, high(conic.periapsis))
			else Component.translatable("map.astronautics.plan.orbit", part.arc.body.name, high(conic.periapsis), high(conic.apoapsis))
	}

	// --- The mouse ---

	private fun inPanel(px: Double, py: Double) = ready && px >= left && px < left + WIDE && py >= UP && py < UP + high

	private fun row(px: Double, py: Double): Int? = ((py - UP - TOP) / ROW).toInt().takeIf { burns.getOrNull(picked) != null && py >= UP + TOP && it in rows.indices && px >= left }

	private fun step(row: Int): Double = (if (Screen.hasShiftDown()) 10.0 else if (Screen.hasControlDown()) 0.1 else 1.0) * if (row == 0) 10.0 else 1.0

	/** Pressed at ([px], [py]); whether it was on any of this. */
	fun pressed(px: Double, py: Double, button: Int): Boolean {
		if (!ready) return false
		if (inPanel(px, py)) {
			val burn = burns.getOrNull(picked)
			if (burn == null) { if (pressedGoing(px, py)) return true; ((py - UP - 20) / 12).toInt().takeIf { py >= UP + 20 && it in burns.indices }?.let { picked = it }; return true }
			if (py < UP + TOP - 2) { if (px > left + WIDE - 50) remove(picked) else picked = -1; return true }
			val row = row(px, py) ?: return true
			val at = px - left
			if (at >= MINUS && at < MINUS + 12) set(with(burn, row, -step(row))) else if (at >= PLUS && at < PLUS + 12) set(with(burn, row, step(row)))
			return true
		}
		val near = 8 * MapLook.scale()
		node(picked)?.let { node ->
			node.marks.filter { hypot(it.second - px, it.third - py) < near }.minByOrNull { hypot(it.second - px, it.third - py) }?.let { if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) { held = it.first; return true } }
		}
		for (n in burns.indices) node(n)?.takeIf { hypot(it.x - px, it.y - py) < near }?.let {
			if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) remove(n) else { picked = n; moving = true }
			return true
		}
		if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || burns.size >= FlightPlan.MOST) return false
		val t = along(px, py, 5 * MapLook.scale()) ?: return false
		add(Burn(max(t, soonest + 4.0)))
		moving = true
		return true
	}

	/** A burn put into the plan, and picked. */
	fun add(burn: Burn) {
		if (rising) return
		burns = (burns + burn).sortedBy { it.time }
		picked = burns.indexOf(burn)
		changed()
	}

	private fun remove(n: Int) {
		if (n !in burns.indices) return
		burns = burns.filterIndexed { k, _ -> k != n }
		picked = -1
		changed()
	}

	/** The picked one made [burn]. */
	fun set(burn: Burn) {
		if (picked !in burns.indices) return
		burns = burns.toMutableList().also { it[picked] = burn }.sortedBy { it.time }
		picked = burns.indexOf(burn)
		changed()
	}

	fun dragged(px: Double, py: Double, dx: Double, dy: Double): Boolean {
		val burn = burns.getOrNull(picked) ?: return held != null || moving
		held?.let { mark ->
			val node = node(picked) ?: return true
			val (_, x, y) = node.marks.first { it.first == mark }
			val l = hypot(x - node.x, y - node.y).coerceAtLeast(1e-9)
			// (A pixel's a five-hundredth of how fast it's going: finer with Shift or Ctrl.)
			val by = (dx * (x - node.x) + dy * (y - node.y)) / l / MapLook.scale() * length(node.v) / 500 * SphereFrames.SYSTEM_GRID * (if (Screen.hasShiftDown() || Screen.hasControlDown()) 0.05 else 1.0)
			set(when (mark) {
				FlightMark.PROGRADE -> with(burn, 1, by)
				FlightMark.RETROGRADE -> with(burn, 1, -by)
				FlightMark.NORMAL -> with(burn, 2, by)
				FlightMark.ANTINORMAL -> with(burn, 2, -by)
				FlightMark.RADIAL_OUT -> with(burn, 3, by)
				else -> with(burn, 3, -by)
			})
			return true
		}
		if (!moving) return false
		// (Along the way before it only: what's after it is its own doing.)
		along(px, py, 40 * MapLook.scale(), picked)?.let { set(burn.copy(time = max(it, soonest))) }
		return true
	}

	fun released(): Boolean {
		val was = held != null || moving
		held = null; moving = false
		if (was) send()
		return was
	}

	fun scrolled(px: Double, py: Double, by: Double): Boolean {
		if (!inPanel(px, py)) return false
		if (burns.getOrNull(picked) == null) { to?.takeIf { goal == null && meets == null && py >= UP + goes }?.let { raise(it, if (by > 0) 1 else -1) }; return true }
		val row = row(px, py) ?: return true
		set(with(burns[picked], row, by * step(row)))
		return true
	}

	/** When its ship's nearest ([px], [py]) on the screen, within [reach] of it; along the stretch before burn [only] if given. */
	private fun along(px: Double, py: Double, reach: Double, only: Int? = null): Double? {
		var best = reach
		var at: Double? = null
		for (part in drawn) {
			if (only != null && part.burns != only) continue
			for (k in 1 until part.points.size) {
				if (part.y[k].isNaN() || part.y[k - 1].isNaN()) continue
				val x = part.x[k - 1]; val y = part.y[k - 1]
				val dx = part.x[k] - x; val dy = part.y[k] - y
				val s = (((px - x) * dx + (py - y) * dy) / max(dx * dx + dy * dy, 1e-9)).coerceIn(0.0, 1.0)
				val off = hypot(x + s * dx - px, y + s * dy - py)
				if (off < best) { best = off; at = part.times[k - 1] + s * (part.times[k] - part.times[k - 1]) }
			}
		}
		return at
	}

	/** Where its ship'll be at [t], on the screen (tests). */
	fun shown(t: Double): Pair<Double, Double>? {
		val part = drawn.firstOrNull { t >= it.times.first() && t <= it.times.last() } ?: return null
		val centre = centre(part.arc)
		val p = DoubleArray(3).also { part.arc.conic.at(t, it, null) }
		for (k in 0..2) p[k] += centre[k]
		val at = DoubleArray(3)
		return if (view.screen(p, at)) at[0] to at[1] else null
	}

	private fun changed() {
		edited = Util.getMillis()
		unsent = true
		follow()
	}

	private fun send() {
		val computer = computer ?: return
		if (!unsent) return
		unsent = false
		sent = Util.getMillis(); edited = sent
		AstronauticsNetwork.toServer(FlightComputers.Edit(computer.blockPos.asLong(), play.system.star.id, burns.map { FlightComputers.Sent(it.time - (lift?.t ?: 0.0), it.prograde, it.normal, it.radial) }, Minecraft.getInstance().level?.let { SpaceClock.seconds(it) - SpaceClock.everyones(it) } ?: 0.0, lift != null))
	}

	private companion object {
		/** How far off a computer may be (blocks): aboard its ship. */
		const val REACH = 64.0

		/** How often what's being changed is sent, and how long after that the server's word for it is taken again (ms). */
		const val SENDS = 150L
		const val SETTLES = 700L

		/** How often where it'd come up to orbit from the ground is worked out again (ms). */
		const val LIFTS = 500L

		/** The most points a stretch is drawn by, and how far round it goes between two (radians or so). */
		const val MOST = 400
		const val TURN = 0.04

		/** How far off a burn its marks are (the map's pixels). */
		const val ARM = 30.0

		const val WIDE = 168
		const val UP = 34
		const val TOP = 20
		const val ROW = 15
		const val MINUS = 62
		const val PLUS = 149

		/** How much of its panel going somewhere takes. */
		const val GO = 38

		val COAST = 0xFF60FF80.toInt()
		val AFTER = intArrayOf(0xFFFFB84D.toInt(), 0xFFE070F0.toInt(), 0xFF50E0F0.toInt(), 0xFFFF8A5C.toInt())
		const val CROSS = 0xB0C8E0
		const val BAD = 0xFF6050
		val GHOST = 0xA0B8C4D0.toInt()
		const val RING = PI / 12
	}
}
