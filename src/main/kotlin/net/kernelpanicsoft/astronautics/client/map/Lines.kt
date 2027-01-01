package net.kernelpanicsoft.astronautics.client.map

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity
import net.kernelpanicsoft.astronautics.map.TrainLines
import net.kernelpanicsoft.astronautics.physics.land.Rides
import net.kernelpanicsoft.astronautics.physics.land.Walk
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.chat.Component
import org.joml.Vector3d
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * The train lines there are, on the client ([TrainLines]): drawn on the map; and taken on the way somewhere, when that's sooner than walking all of it ([Rides],
 * docs/space.md: Train lines): to a station on foot, by the next train, and on from where it's left.
 */
object Lines {
	/** A way on foot is so much longer than straight there, where it's not been found. */
	private const val DETOUR = 1.25

	/** Trains are taken if they save at least so much of the time walking takes; and, once they are, till walking's sooner. */
	private const val SAVES = 0.85

	/** Nobody takes one to somewhere nearer than this (blocks). */
	private const val NEAREST = 100.0

	/** At its station, this near (blocks). */
	private const val THERE = 14.0
	private const val EVERY = 500L

	private class Running(val times: TrainLines.Times, val since: Long)

	var all: List<TrainLines.Line> = emptyList()
		private set
	private var running: Map<UUID, Running> = emptyMap()

	/** A way by train: its rides' [lines]; whether the player's [aboard] the first now; and when it was worked out. */
	class Going(val plan: Rides.Plan, val lines: List<TrainLines.Line>, val aboard: Boolean, val since: Long) {
		val first get() = plan.rides[0]
		/** Where the first of them's got on and off. */
		val on get() = lines[0].stops[first.from]
		val off get() = lines[0].stops[first.to]
		val gone get() = (Util.getMillis() - since) / 1000.0
	}

	var going: Going? = null
		private set
	private var looked = 0L

	/** Walking to [goal]: how much longer it was found to take than straight there. */
	private var goal: Vector3d? = null
	private var longer = Double.NaN

	fun told(lines: List<TrainLines.Line>) { all = lines }
	fun running(times: List<TrainLines.Times>) { val now = Util.getMillis(); running = times.associate { it.id to Running(it, now) } }
	fun forget() { all = emptyList(); running = emptyMap(); stop() }
	fun stop() { going = null; goal = null; longer = Double.NaN; looked = 0L }

	fun near(x: Double, z: Double, byX: Double, byZ: Double): Pair<Double, Double> = MapClient.shape()?.near(x, z, byX, byZ)?.let { it.x(x) to it.z(z) } ?: (x to z)

	private fun crow(ax: Double, az: Double, bx: Double, bz: Double): Double = near(bx, bz, ax, az).let { (x, z) -> hypot(x - ax, z - az) }

	/** Which train the player's on: in one of its seats, or standing in it. */
	private fun train(player: LocalPlayer): UUID? = (player.rootVehicle as? CarriageContraptionEntity)?.trainId
		?: player.clientLevel.getEntitiesOfClass(CarriageContraptionEntity::class.java, player.boundingBox.inflate(2.0)) { it.collidingEntities.containsKey(player) }.firstOrNull()?.trainId

	private fun timetable(line: TrainLines.Line): Rides.Line? {
		val it = running[line.id] ?: return null
		if (it.times.legs.size != line.stops.size) return null
		val gone = (Util.getMillis() - it.since) / 1000.0
		return Rides.Line(line.stops.map { stop -> Rides.Stop(stop.level, stop.x, stop.z) }, DoubleArray(line.stops.size) { k -> it.times.legs[k] / 20.0 }, DoubleArray(line.stops.size) { k -> it.times.stays[k] / 20.0 },
			it.times.trains.map { due -> Rides.Due(due.next, due.ticks / 20.0 - gone) })
	}

	/** Each tick, on the way to [to] (null: nowhere): where the player's to walk now: there, or to a station; null if nowhere (aboard a train). */
	fun tick(player: LocalPlayer, to: Vector3d?): Vector3d? {
		if (to == null) { if (going != null || goal != null) stop(); return null }
		if (goal?.let { hypot(it.x - to.x, it.z - to.z) > 50.0 } != false) { stop(); goal = Vector3d(to) }
		val straight = hypot(to.x - player.x, to.z - player.z)
		if (going == null) Routes.route?.takeIf { it.to.distance(to) < 50.0 && straight > NEAREST }?.let { longer = it.seconds * Walk.PACE / straight }
		val now = Util.getMillis()
		if (now - looked >= EVERY) { looked = now; going = find(player, to, straight) }
		val it = going ?: return to
		if (it.aboard) return null
		return near(it.on.x, it.on.z, player.x, player.z).let { (x, z) -> Vector3d(x, it.on.y, z) }
	}

	private fun find(player: LocalPlayer, to: Vector3d, straight: Double): Going? {
		val lines = all.mapNotNull { line -> timetable(line)?.let { line to it } }
		if (lines.isEmpty()) return null
		val on = train(player)?.let { id -> lines.indices.firstNotNullOfOrNull { n -> running[lines[n].first.id]!!.times.trains.indexOfFirst { it.train == id }.takeIf { it >= 0 }?.let { n to lines[n].second.trains[it] } } }
		if (on == null && (straight < NEAREST || !Routes.afoot(player))) return null
		val level = player.clientLevel.dimension().location().toString()
		val plan = Rides.find(lines.map { it.second }, level, player.x, player.z, to.x, to.z, on) { ax, az, bx, bz -> crow(ax, az, bx, bz) * DETOUR / Walk.PACE } ?: return null
		val walking = straight / Walk.PACE * if (longer.isNaN()) DETOUR else longer
		if (on == null && plan.seconds > walking * if (going == null) SAVES else 1.0) return null
		return Going(plan, plan.rides.map { lines[it.line].first }, on != null, Util.getMillis())
	}

	/** What's told of the way to [name] by train, if it's by one. */
	fun told(name: String): Component? {
		val it = going ?: return null
		val player = Minecraft.getInstance().player ?: return null
		val whole = Guide.time((it.plan.seconds - it.gone).coerceAtLeast(0.0))
		if (it.aboard) {
			val left = it.first.comes - it.gone
			return if (left < 1.0) Component.translatable("map.astronautics.lines.off", name, whole, it.off.name) else Component.translatable("map.astronautics.lines.aboard", name, whole, it.off.name, Guide.time(left))
		}
		val leaves = Guide.time((it.first.leaves - it.gone).coerceAtLeast(0.0))
		val away = crow(player.x, player.z, it.on.x, it.on.z)
		if (away < THERE) return Component.translatable("map.astronautics.lines.wait", name, whole, it.lines[0].name, it.off.name, leaves)
		return Component.translatable("map.astronautics.lines.walk", name, whole, it.on.name, WaypointMarks.distance(Routes.route?.blocks ?: away), it.lines[0].name, it.off.name, leaves)
	}

	// --- Drawn ---

	/** Where the map's drawn: ([x], [y]) its middle, [r]ight and down as far as it goes; [round], only so far from its middle. */
	class Frame(val x: Double, val y: Double, val w: Double, val h: Double, val round: Boolean = false)

	/** A line from ([ax], [ay]) to ([bx], [by]), what's of it on the [frame]. */
	private fun line(graphics: GuiGraphics, frame: Frame, ax: Double, ay: Double, bx: Double, by: Double, wide: Float, colour: Int) {
		var from = 0.0; var to = 1.0
		for ((p, d, mid, half) in listOf(listOf(ax, bx - ax, frame.x, frame.w), listOf(ay, by - ay, frame.y, frame.h))) {
			if (d == 0.0) { if (p < mid - half || p > mid + half) return; continue }
			val a = (mid - half - p) / d; val b = (mid + half - p) / d
			from = maxOf(from, minOf(a, b)); to = minOf(to, maxOf(a, b))
		}
		if (from >= to) return
		if (frame.round) {
			// (Where it crosses the circle.)
			val dx = bx - ax; val dy = by - ay; val px = ax - frame.x; val py = ay - frame.y
			val a = dx * dx + dy * dy; val b = px * dx + py * dy
			val under = b * b - a * (px * px + py * py - frame.w * frame.w)
			if (a <= 0.0 || under <= 0.0) return
			from = maxOf(from, (-b - sqrt(under)) / a); to = minOf(to, (-b + sqrt(under)) / a)
			if (from >= to) return
		}
		MapLook.line(graphics, ax + (bx - ax) * from, ay + (by - ay) * from, ax + (bx - ax) * to, ay + (by - ay) * to, wide, colour)
	}

	private fun on(frame: Frame, x: Double, y: Double) = if (frame.round) hypot(x - frame.x, y - frame.y) < frame.w else x > frame.x - frame.w && x < frame.x + frame.w && y > frame.y - frame.h && y < frame.y + frame.h

	/** [run]'s corners on the map, as they're nearest ([x], [z]): each stretch of it. */
	private inline fun stretches(run: TrainLines.Run, x: Double, z: Double, screen: (Double, Double, Double) -> Pair<Double, Double>?, each: (Pair<Double, Double>, Pair<Double, Double>) -> Unit) {
		var was: Pair<Double, Double>? = null
		var wasX = 0.0; var wasZ = 0.0
		for (k in run.x.indices) {
			val (px, pz) = near(run.x[k].toDouble(), run.z[k].toDouble(), x, z)
			val at = screen(px, run.y[k] + 0.5, pz)
			// (Not across from one edge of a folded world to the other.)
			val long = if (k == 0) 0.0 else hypot((run.x[k] - run.x[k - 1]).toDouble(), (run.z[k] - run.z[k - 1]).toDouble())
			if (was != null && at != null && hypot(px - wasX, pz - wasZ) < 1.5 * long + 1.0) each(was, at)
			was = at; wasX = px; wasZ = pz
		}
	}

	/** All there are in [level], the map looked at about ([x], [z]): their track. */
	fun draw(graphics: GuiGraphics, level: String, x: Double, z: Double, scale: Double, frame: Frame, screen: (Double, Double, Double) -> Pair<Double, Double>?) {
		if (all.isEmpty()) return
		for ((wide, under) in listOf(4.0 to true, 2.4 to false)) for (line in all) for (leg in line.runs) for (run in leg) if (run.level == level)
			stretches(run, x, z, screen) { a, b -> line(graphics, frame, a.first, a.second, b.first, b.second, (wide * scale).toFloat(), if (under) 0xB0000000.toInt() else MapLook.BLACK or line.colour) }
	}

	/** And their stops ([named] or not) and trains, over the way by them. */
	fun marks(graphics: GuiGraphics, level: String, x: Double, z: Double, scale: Double, frame: Frame, named: Boolean, screen: (Double, Double, Double) -> Pair<Double, Double>?) {
		if (all.isEmpty()) return
		val seen = HashSet<Pair<Double, Double>>()
		for (line in all) for (stop in line.stops) {
			if (stop.level != level || !seen.add(stop.x to stop.z)) continue
			val (sx, sz) = near(stop.x, stop.z, x, z)
			val (px, py) = screen(sx, stop.y + 0.5, sz) ?: continue
			if (!on(frame, px, py)) continue
			MapLook.scaled(graphics, px, py, scale) {
				MapLook.disk(graphics, -4, -4, 8, MapLook.BLACK)
				MapLook.disk(graphics, -3, -3, 6, -1)
				if (named) MapLook.strip(graphics, 0, 8, Component.literal(stop.name.replace("*", "").trim()))
			}
		}
		for (line in all) {
			val it = running[line.id] ?: continue
			val gone = (Util.getMillis() - it.since) / 50.0
			for (due in it.times.trains) {
				val leg = line.runs.getOrNull(due.next) ?: continue
				val part = (1.0 - (due.ticks - gone) / it.times.legs[due.next].coerceAtLeast(1)).coerceIn(0.0, 1.0)
				val (on, at) = along(leg, part) ?: continue
				if (on != level) continue
				val (tx, tz) = near(at.x, at.z, x, z)
				val (px, py) = screen(tx, at.y + 0.5, tz) ?: continue
				if (!on(frame, px, py)) continue
				MapLook.scaled(graphics, px, py, scale) { graphics.fill(-3, -3, 3, 3, MapLook.BLACK); graphics.fill(-2, -2, 2, 2, MapLook.BLACK or line.colour); graphics.fill(-1, -1, 1, 1, -1) }
			}
		}
	}

	/** The place [part] of the way along [leg], and the level it's in. */
	private fun along(leg: List<TrainLines.Run>, part: Double): Pair<String, Vector3d>? {
		fun long(run: TrainLines.Run, k: Int) = hypot((run.x[k] - run.x[k - 1]).toDouble(), (run.z[k] - run.z[k - 1]).toDouble())
		var left = part * leg.sumOf { run -> (1 until run.x.size).sumOf { long(run, it) } }
		for (run in leg) for (k in 1 until run.x.size) {
			val far = long(run, k)
			if (left <= far || run === leg.last() && k == run.x.size - 1) {
				val t = if (far > 0.0) (left / far).coerceAtMost(1.0) else 1.0
				return run.level to Vector3d(run.x[k - 1] + (run.x[k] - run.x[k - 1]) * t, run.y[k - 1] + (run.y[k] - run.y[k - 1]) * t, run.z[k - 1] + (run.z[k] - run.z[k - 1]) * t)
			}
			left -= far
		}
		return null
	}

	/** The way by train drawn, from the player at [from] to [to]: what's ridden in its line's colour between amber, and what's walked; whether it goes by one. */
	fun way(graphics: GuiGraphics, level: String, from: Vector3d, to: Vector3d, scale: Double, frame: Frame, land: (Routes.Route) -> Unit, screen: (Double, Double, Double) -> Pair<Double, Double>?): Boolean {
		val it = going ?: return false
		fun straight(a: Vector3d, b: Vector3d) {
			val (bx, bz) = near(b.x, b.z, a.x, a.z)
			val p = screen(a.x, a.y, a.z) ?: return; val q = screen(bx, b.y, bz) ?: return
			val long = hypot(q.first - p.first, q.second - p.second)
			// (Dashed: it's not been found yet.)
			val dashes = ceil(long / (8.0 * scale)).toInt().coerceIn(1, 200)
			for ((wide, colour) in listOf(3.0 to 0xA0000000.toInt(), 1.4 to MapLook.AMBER)) for (k in 0 until dashes) {
				fun at(u: Double) = (p.first + (q.first - p.first) * u / dashes) to (p.second + (q.second - p.second) * u / dashes)
				val a0 = at(k.toDouble()); val b0 = at(k + 0.55)
				line(graphics, frame, a0.first, a0.second, b0.first, b0.second, (wide * scale).toFloat(), colour)
			}
		}
		fun place(stop: TrainLines.Stop) = near(stop.x, stop.z, from.x, from.z).let { (x, z) -> Vector3d(x, stop.y, z) }
		for ((wide, under) in listOf(6.0 to true, 2.4 to false)) for ((n, ride) in it.plan.rides.withIndex()) {
			val line = it.lines[n]
			var k = ride.from
			do {
				k = (k + 1) % line.stops.size
				for (run in line.runs[k]) if (run.level == level) stretches(run, from.x, from.z, screen) { a, b -> line(graphics, frame, a.first, a.second, b.first, b.second, (wide * scale).toFloat(), if (under) MapLook.AMBER else MapLook.BLACK or line.colour) }
			} while (k != ride.to)
		}
		if (!it.aboard) Routes.route?.let(land) ?: straight(from, place(it.on))
		for (n in 1 until it.lines.size) straight(place(it.lines[n - 1].stops[it.plan.rides[n - 1].to]), place(it.lines[n].stops[it.plan.rides[n].from]))
		straight(place(it.lines.last().stops[it.plan.rides.last().to]), to)
		return true
	}
}
