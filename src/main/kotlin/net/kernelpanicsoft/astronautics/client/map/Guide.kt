package net.kernelpanicsoft.astronautics.client.map

import net.kernelpanicsoft.astronautics.content.flight.trip.Trip
import net.kernelpanicsoft.astronautics.map.Gps
import net.kernelpanicsoft.astronautics.physics.land.Walk
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.PlayerFaceRenderer
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.network.chat.Component
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What GPS gives, on the client ([Gps]): where whoever shares its satellites and their ships are, going smoothly from where each was last told to be to where it is
 * now; and the way to a waypoint or one of those, picked on the map, told as long as there's an exact place for the player themself.
 */
object Guide {
	const val MEMBER = 0x5AB4FF
	const val SHIP = 0x9FE8FF
	private const val WAY = 0xFFFFB84D.toInt()

	/** How near a waypoint is there (blocks), and how fast it has to be come nearer to for a time to be told (blocks a second). */
	private const val THERE = 6.0
	private const val SLOWEST = 0.5
	private const val ROUND = 48

	/** One told of, and where it was shown when it was. */
	private class Known(val mark: Gps.Mark, val from: Vector3d, val since: Long)

	/** Somewhere to go: at [at] (nearest where it's asked from), within [rough] of it. */
	class Goal(val name: String, val at: Vector3d, val rough: Double, val colour: Int)

	/** One as it's shown: [at] nearest where it's looked at from. */
	class Shown(val id: UUID, val name: Component, val ship: Boolean, val at: Vector3d, val rough: Double) {
		val colour get() = if (ship) SHIP else MEMBER
		val skin: PlayerSkin? get() = if (ship) null else Minecraft.getInstance().connection?.getPlayerInfo(id)?.skin
	}

	/** How many satellites are in view. */
	var sight = 0
		private set
	val exact get() = sight >= Gps.EXACT
	private var known: Map<UUID, Known> = emptyMap()

	/** Where to: a waypoint, or one of those told of by its id, and what it was called. */
	var waypoint: Waypoint? = null
		private set
	var other: UUID? = null
		private set
	private var called = ""
	private var last = Double.NaN
	/** How fast it's being come nearer to (blocks a second), evened out. */
	private var closing = 0.0

	fun told(told: Gps.Told) {
		sight = told.sight
		val now = Util.getMillis()
		known = told.marks.associate { mark -> mark.id to Known(mark, known[mark.id]?.takeIf { it.mark.level == mark.level && it.mark.rough == mark.rough }?.let { place(it, now) } ?: Vector3d(mark.x, mark.y, mark.z), now) }
	}

	fun forget() { sight = 0; known = emptyMap(); stop() }

	private fun place(it: Known, now: Long): Vector3d {
		val to = Vector3d(it.mark.x, it.mark.y, it.mark.z)
		// (Round the planet, or put somewhere else: there at once. By a circle, no going from one to the next.)
		if (it.mark.rough > 0.0 || it.from.distance(to) > 2000.0) return to
		return Vector3d(it.from).lerp(to, ((now - it.since) / (Gps.EVERY * 50.0)).coerceIn(0.0, 1.0))
	}

	private fun near(at: Vector3d, x: Double, z: Double): Vector3d = MapClient.shape()?.near(at.x, at.z, x, z)?.let { Vector3d(it.x(at.x), at.y, it.z(at.z)) } ?: at

	private fun shown(it: Known, x: Double, z: Double): Shown {
		val here = if (it.mark.ship) null else Minecraft.getInstance().level?.getPlayerByUUID(it.mark.id)
		val at = here?.position()?.let { p -> Vector3d(p.x, p.y, p.z) } ?: place(it, Util.getMillis())
		return Shown(it.mark.id, if (it.mark.ship && it.mark.name.isBlank()) Component.translatable("map.astronautics.gps.ship") else Component.literal(it.mark.name), it.mark.ship, near(at, x, z), if (here != null) 0.0 else it.mark.rough)
	}

	/** Those told of in the player's level, nearest ([x], [z]); players who are there to be seen left out, unless [all]. */
	fun shown(x: Double, z: Double, all: Boolean = false): List<Shown> {
		val level = Minecraft.getInstance().level ?: return emptyList()
		val key = level.dimension().location().toString()
		return known.values.filter { it.mark.level == key && (all || it.mark.ship || level.getPlayerByUUID(it.mark.id) == null) }.map { shown(it, x, z) }
	}

	/** Those told of in [level], where they are. */
	fun on(level: String): List<Shown> = known.values.filter { it.mark.level == level }.map { it -> place(it, Util.getMillis()).let { at -> shown(it, at.x, at.z) } }

	val going get() = waypoint != null || other != null
	fun isTo(it: Waypoint) = waypoint === it
	fun isTo(it: UUID) = other == it

	fun to(it: Waypoint) { val was = isTo(it); stop(); if (!was) { waypoint = it; called = it.name } }
	fun to(it: UUID, name: String) { val was = isTo(it); stop(); if (!was) { other = it; called = name } }
	fun stop() { waypoint = null; other = null; last = Double.NaN; closing = 0.0; Routes.forget(); Lines.stop() }

	/** Where it's to, nearest ([x], [z]); null if that's nowhere, or not known. */
	fun goal(x: Double, z: Double): Goal? = if (exact) place(x, z) else null

	/** The same, whether or not the player's own place is known. */
	fun place(x: Double, z: Double): Goal? {
		waypoint?.let { return Goal(it.name, near(Vector3d(it.x + 0.5, it.y + 0.0, it.z + 0.5), x, z), 0.0, it.colour) }
		return other?.let { id -> shown(x, z, true).firstOrNull { it.id == id } }?.let { Goal(called, it.at, it.rough, it.colour) }
	}

	/** Each tick: how fast it's come nearer to, and whether it's there. */
	fun tick() {
		val player = Minecraft.getInstance().player ?: return
		waypoint?.let { if (MapClient.here?.waypoints?.all?.contains(it) != true) stop() }
		val goal = goal(player.x, player.z)
		// (By train if that's sooner: along the land to its station, then.)
		Routes.tick(Lines.tick(player, goal?.takeIf { it.rough == 0.0 }?.at))
		if (goal == null) { last = Double.NaN; return }
		val away = away(goal, player.x, player.z)
		if (waypoint != null && away < THERE) {
			player.displayClientMessage(Component.translatable("map.astronautics.gps.there", goal.name), true)
			stop()
			return
		}
		if (!last.isNaN()) closing += ((last - away) * 20.0 - closing) * 0.05
		last = away
	}

	private fun away(goal: Goal, x: Double, z: Double) = hypot(goal.at.x - x, goal.at.z - z)

	/** What's told of the way there, and how many satellites are in view; null if there's nothing of either. */
	fun told(): Component? {
		val player = Minecraft.getInstance().player ?: return null
		if (!going) return if (sight == 0) null else if (exact) Component.translatable("map.astronautics.gps", sight) else Component.translatable("map.astronautics.gps.few", sight)
		if (!exact) return Component.translatable("map.astronautics.gps.lost", called)
		val goal = goal(player.x, player.z) ?: return Component.translatable("map.astronautics.gps.unknown", called)
		val away = away(goal, player.x, player.z)
		Lines.told(goal.name)?.let { return it }
		// (By land: how long it takes at a walk, over what there is on the way.)
		Routes.route?.let { return Component.translatable("map.astronautics.gps.walk", goal.name, WaypointMarks.distance(it.blocks), time(it.seconds)) }
		val far = WaypointMarks.distance(away)
		return if (goal.rough > 0.0) Component.translatable("map.astronautics.gps.near", goal.name, far)
			else if (closing > SLOWEST) Component.translatable("map.astronautics.gps.to", goal.name, far, time(away / closing))
			else Component.translatable("map.astronautics.gps.away", goal.name, far)
	}

	fun time(seconds: Double): String {
		val s = seconds.roundToInt()
		return if (s < 60) "$s s" else if (s < 3600) "${(s / 60.0).roundToInt()} min" else if (s < 360_000) "${s / 3600} h ${s % 3600 / 60} min" else "${s / 3600} h"
	}

	/** The way there drawn from the player at ([x], [y], [z]), by where the map has each place ([screen]). */
	fun way(graphics: GuiGraphics, x: Double, y: Double, z: Double, frame: Lines.Frame, screen: (Double, Double, Double) -> Pair<Double, Double>?) {
		val goal = goal(x, z) ?: return
		val level = Minecraft.getInstance().level ?: return
		if (Lines.way(graphics, level.dimension().location().toString(), Vector3d(x, y, z), goal.at, MapLook.scale(), frame, { land(graphics, it, x, y, z, 1.0, screen) }, screen)) return
		Routes.route?.let { return land(graphics, it, x, y, z, 1.0, screen) }
		var was: Pair<Double, Double>? = null
		val lines = (0..WAY_PARTS).mapNotNull { k ->
			val part = k / WAY_PARTS.toDouble()
			val at = screen(x + (goal.at.x - x) * part, y + (goal.at.y - y) * part, z + (goal.at.z - z) * part)
			(was?.let { a -> at?.let { b -> a to b } }).also { was = at }
		}
		for ((wide, colour) in listOf(3f to 0xA0000000.toInt(), 1.4f to WAY)) for ((a, b) in lines) MapLook.line(graphics, a.first, a.second, b.first, b.second, wide * MapLook.scale().toFloat(), colour)
	}

	/** Where the ship here's been sent by land or air, from where it's got to. */
	fun trip(graphics: GuiGraphics, trip: Trip, from: Vector3d, screen: (Double, Double, Double) -> Pair<Double, Double>?) {
		val near = (trip.at until trip.size).minBy { hypot(trip.x[it] - from.x, trip.z[it] - from.z) }
		val places = listOf(from.x to from.z) + (minOf(near + 1, trip.size - 1) until trip.size).map { trip.x[it] to trip.z[it] }
		val shown = places.map { (x, z) -> screen(x, from.y, z) }
		for ((wide, colour) in listOf(3f to 0xA0000000.toInt(), 1.6f to TRIP)) for (k in 1 until shown.size) {
			val a = shown[k - 1] ?: continue; val b = shown[k] ?: continue
			MapLook.line(graphics, a.first, a.second, b.first, b.second, wide * MapLook.scale().toFloat(), colour)
		}
	}

	private const val TRIP = 0xFF9FE8FF.toInt()

	/** The [route] along the land from the player at ([x], [y], [z]): fainter where nobody's seen the ground; only what's of it [within] the map. */
	fun land(graphics: GuiGraphics, route: Routes.Route, x: Double, y: Double, z: Double, wide: Double, screen: (Double, Double, Double) -> Pair<Double, Double>?, within: (Double, Double) -> Boolean = { _, _ -> true }) {
		class Part(val a: Pair<Double, Double>, val b: Pair<Double, Double>, val seen: Boolean)
		val parts = ArrayList<Part>()
		val w = route.way
		var high = y
		var was = screen(x, y, z)
		for (k in route.at + 1 until w.size) {
			if (!w.y[k].isNaN()) high = w.y[k] + 1.0
			val at = screen(w.x[k], high, w.z[k])
			// (No shorter than shows.)
			val a = was
			if (a != null && at != null && k < w.size - 1 && hypot(at.first - a.first, at.second - a.second) < 2.5 * MapLook.scale()) continue
			if (a != null && at != null && within(a.first, a.second) && within(at.first, at.second)) parts += Part(a, at, w.kinds[k] != Walk.UNSEEN)
			was = at
		}
		val scale = (MapLook.scale() * wide).toFloat()
		for (it in parts) MapLook.line(graphics, it.a.first, it.a.second, it.b.first, it.b.second, 3f * scale, if (it.seen) 0xA0000000.toInt() else 0x50000000)
		for (it in parts) MapLook.line(graphics, it.a.first, it.a.second, it.b.first, it.b.second, 1.6f * scale, if (it.seen) WAY else FAINT)
	}

	private const val FAINT = 0xB0B8B0A0.toInt()
	private const val WAY_PARTS = 32

	/** The circle [it]'s in, if it's not known better; only what's of it [within] the map. */
	fun circle(graphics: GuiGraphics, it: Shown, width: Float, screen: (Double, Double, Double) -> Pair<Double, Double>?, within: (Double, Double) -> Boolean = { _, _ -> true }) {
		if (it.rough <= 0.0) return
		val round = (0..ROUND).map { k -> val a = 2 * PI * k / ROUND; screen(it.at.x + it.rough * cos(a), it.at.y, it.at.z + it.rough * sin(a)) }
		for (k in 0 until ROUND step 2) {
			val a = round[k] ?: continue; val b = round[k + 1] ?: continue
			if (within(a.first, a.second) && within(b.first, b.second)) MapLook.line(graphics, a.first, a.second, b.first, b.second, width, MapLook.BLACK or it.colour)
		}
	}

	/** Its mark, its middle at (0, 0): a player's face, or a ship's diamond. */
	fun mark(graphics: GuiGraphics, it: Shown, x: Int = 0, y: Int = 0) {
		val skin = it.skin
		if (skin != null) { graphics.fill(x - 5, y - 5, x + 5, y + 5, MapLook.BLACK or it.colour); PlayerFaceRenderer.draw(graphics, skin, x - 4, y - 4, 8) } else MapLook.diamond(graphics, x, y, it.colour, 3)
	}
}
