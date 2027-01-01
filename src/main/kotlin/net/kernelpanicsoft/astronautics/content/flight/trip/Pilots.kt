package net.kernelpanicsoft.astronautics.content.flight.trip

import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** How a craft's going: where it is, how fast, which way its front and its top are, how it's turning (radians a second), all the level's; and what pulls it down (blocks a second a second). */
class Going(val at: Vector3d, val velocity: Vector3d, val front: Vector3d, val spin: Vector3d, val pull: Double, val size: Double) {
	private val flat = hypot(front.x, front.z).coerceAtLeast(1e-6)
	val fx = front.x / flat
	val fz = front.z / flat
	/** How fast it goes the way it faces, and how fast it turns right. */
	val speed = velocity.x * fx + velocity.z * fz
	val turns = -spin.y

	/** How far right of its front ([x], [z]) is (radians; left: below 0). */
	fun off(x: Double, z: Double): Double { val dx = x - at.x; val dz = z - at.z; return atan2(-dx * fz + dz * fx, dx * fx + dz * fz) }
}

/** One step of a trip: what's held, and whether it's over. */
class Step(val held: Held?, val over: End? = null)
enum class End { THERE, STUCK, LOST }

/** One who takes a craft along a [Trip], a tick at a time. */
interface Pilot { fun step(trip: Trip, going: Going): Step }

/** Keeps something going as fast as it's [wanted], by an engine that's on a little or a lot. */
private class Pace {
	private var holds = 0.0

	fun power(wanted: Double, speed: Double): Double {
		val short = wanted - speed
		holds = (holds + short * 0.004).coerceIn(0.0, 1.0)
		return (holds + short * 0.35).coerceIn(0.0, 1.0)
	}
}

/** Along the land on wheels: toward a place on its way a little ahead, slower for bends and what's off to a side, and to a stop at its end. */
class Driving(private val pace: Double) : Pilot {
	private val engine = Pace()
	private var least = Double.POSITIVE_INFINITY
	private var waited = 0
	private var stopping = 0

	override fun step(trip: Trip, going: Going): Step {
		// (Where on its way it is: the nearest of the next stretches of it, never back.)
		var best = Double.POSITIVE_INFINITY
		var part = 0.0
		val from = trip.at
		for (k in from until min(from + LOOKS, trip.size - 1)) {
			val ux = trip.x[k + 1] - trip.x[k]; val uz = trip.z[k + 1] - trip.z[k]
			val t = (((going.at.x - trip.x[k]) * ux + (going.at.z - trip.z[k]) * uz) / max(ux * ux + uz * uz, 1e-9)).coerceIn(0.0, 1.0)
			val d = hypot(trip.x[k] + ux * t - going.at.x, trip.z[k] + uz * t - going.at.z)
			if (d < best - 1e-6) { best = d; trip.at = k; part = t }
		}
		val last = trip.size - 1
		val end = hypot(trip.x[last] - going.at.x, trip.z[last] - going.at.z)
		if (trip.size > 1 && best > LOST) return Step(null, End.LOST)
		var left = end
		if (trip.at < last) {
			left = (1.0 - part) * hypot(trip.x[trip.at + 1] - trip.x[trip.at], trip.z[trip.at + 1] - trip.z[trip.at])
			for (k in trip.at + 1 until last) left += hypot(trip.x[k + 1] - trip.x[k], trip.z[k + 1] - trip.z[k])
		}
		val close = NEAR + going.size / 2
		if (stopping > 0 || left < close && end < 2 * close || left < 0.5) {
			stopping++
			return if (stopping > STOPS || stopping > 10 && abs(going.speed) < 0.1) Step(null, End.THERE) else Step(Held(0.0, 0.0, 0.0, 1.0))
		}
		// (Not got any nearer its end for a while.)
		if (left < least - 1.0) { least = left; waited = 0 } else if (++waited > STUCK) return Step(null, End.STUCK)

		val ahead = (abs(going.speed) * 1.1 + going.size / 2).coerceIn(6.0, 24.0)
		val (tx, tz) = along(trip, part, ahead)
		val off = going.off(tx, tz)
		val turn = (off * 1.6 - going.turns * 0.25).coerceIn(-1.0, 1.0)
		// (As fast as the sharpest bend to come lets it, the nearer ones more so.)
		var fast = pace * (1.15 - abs(off)).coerceIn(0.35, 1.0)
		var (px, pz) = along(trip, part, 0.0)
		var way = Double.NaN
		var far = 0.0
		while (far < 6.0 + going.speed * going.speed / 3.0) {
			far += BEND
			val (qx, qz) = along(trip, part, far)
			val next = atan2(qz - pz, qx - px)
			if (!way.isNaN() && hypot(qx - px, qz - pz) > 1.0) {
				var bend = abs(next - way); if (bend > PI) bend = 2 * PI - bend
				val round = sqrt(SIDEWAYS * BEND / max(bend, 1e-3))
				fast = min(fast, sqrt(round * round + 2 * SLOWS * max(0.0, far - 2 * BEND)))
			}
			way = next; px = qx; pz = qz
		}
		fast = min(fast, sqrt(2 * SLOWS * left) + 0.5).coerceAtLeast(CRAWL)
		return Step(Held(turn, 0.0, engine.power(fast, going.speed), ((going.speed - fast - 0.7) / 3.0).coerceIn(0.0, 1.0), Vector3d(tx - going.at.x, 0.0, tz - going.at.z).normalize()))
	}

	/** The place [far] on along its way from [part] of the stretch it's on. */
	private fun along(trip: Trip, part: Double, far: Double): Pair<Double, Double> {
		var k = trip.at
		if (k >= trip.size - 1) return trip.x.last() to trip.z.last()
		var left = far + part * hypot(trip.x[k + 1] - trip.x[k], trip.z[k + 1] - trip.z[k])
		while (true) {
			val long = hypot(trip.x[k + 1] - trip.x[k], trip.z[k + 1] - trip.z[k])
			if (left <= long || k == trip.size - 2) return (left / max(long, 1e-9)).coerceAtMost(1.0).let { trip.x[k] + (trip.x[k + 1] - trip.x[k]) * it to trip.z[k] + (trip.z[k + 1] - trip.z[k]) * it }
			left -= long; k++
		}
	}

	private companion object {
		/** How many stretches on it may have got to since the last look; how far off its way it's lost (blocks). */
		const val LOOKS = 12
		const val LOST = 60.0
		/** How near its end's there, past half its size; and how long it's braked at most once it is (ticks). */
		const val NEAR = 3.0
		const val STOPS = 200
		/** How long it may get no nearer before it's stuck (ticks). */
		const val STUCK = 400
		/** How hard it's turned and slowed (blocks a second a second), how often its bends are looked at (blocks), and how slow it ever goes. */
		const val SIDEWAYS = 3.0
		const val SLOWS = 1.2
		const val BEND = 6.0
		const val CRAWL = 1.5
	}
}

/**
 * Through the air, [height] over the highest of the land it's coming to ([land]: how high that is, from where it is on toward a place): up to there as it goes, and then
 * round its end, lower, till it's taken down by hand. On its wings: its nose is held up or down for how fast it's to climb, as high as that's found to take.
 */
class Flying(private val pace: Double, private val height: Int, private val land: (Double, Double, Double, Double) -> Double) : Pilot {
	private val engine = Pace()
	private var trim = 0.0
	private var waited = 0
	private var least = Double.POSITIVE_INFINITY

	override fun step(trip: Trip, going: Going): Step {
		val x = trip.x.last(); val z = trip.z.last()
		val far = hypot(x - going.at.x, z - going.at.z)
		val round = max(ROUND, going.speed * going.speed / 4.0)
		if (far < round * 1.3) trip.there = true
		if (trip.there) waited = 0 else if (far < least - 2.0) { least = far; waited = 0 } else if (++waited > STUCK) return Step(null, End.STUCK)
		// (Round over its end, to the right: toward a place a little on from where it is on that circle.)
		var tx = x; var tz = z
		if (trip.there) {
			val now = atan2(going.at.z - z, going.at.x - x) + 0.6
			tx = x + round * cos(now); tz = z + round * sin(now)
		}
		val off = going.off(tx, tz)
		val high = land(going.at.x, going.at.z, tx, tz) + (if (trip.there) min(height, LOW) else height)
		val rises = ((high - going.at.y) * 0.2).coerceIn(-CLIMBS * pace, CLIMBS * pace)
		val fast = pace * (1.2 - abs(off) * 0.4).coerceIn(0.6, 1.0)
		// (Its nose as high as it takes to rise so, found as it goes.)
		val short = rises - going.velocity.y
		val moving = going.speed > pace * 0.4
		trim = if (moving) (trim + short * 0.0012).coerceIn(-0.25, 0.35) else 0.08
		val nose = (trim + short * 0.03).coerceIn(-STEEP, STEEP)
		val pitch = atan2(going.front.y, hypot(going.front.x, going.front.z))
		// (How fast its nose goes up: its turning about its right.)
		val lifting = -(going.spin.x * going.fz - going.spin.z * going.fx)
		val climb = ((nose - pitch) * 3.0 - lifting * 0.8).coerceIn(-1.0, 1.0)
		val turn = (off * 1.2 - going.turns * 0.8).coerceIn(-1.0, 1.0)
		val flat = Vector3d(tx - going.at.x, 0.0, tz - going.at.z).let { if (it.length() > 1e-3) it.normalize() else Vector3d(going.fx, 0.0, going.fz) }
		return Step(Held(turn, climb, engine.power(fast, going.speed), 0.0, flat.mul(cos(nose)).add(0.0, sin(nose), 0.0)))
	}

	private companion object {
		/** How wide it goes round its end (blocks), and how high over it at most. */
		const val ROUND = 70.0
		const val LOW = 35
		/** How fast it climbs for how fast it goes, and how far its nose goes up or down (radians). */
		const val CLIMBS = 0.25
		const val STEEP = 0.4
		const val STUCK = 1200
	}
}

/** Held up by antigravity drives ([lifts], blocks a second a second) and pushed by its engine ([push], the same) whichever way it's pointed: over the land as [Flying] goes, and to a stop over its end, where it's taken down by hand. */
class Hovering(private val pace: Double, private val height: Int, private val lifts: Double, private val push: Double, private val land: (Double, Double, Double, Double) -> Double) : Pilot {
	private var waited = 0
	private var least = Double.POSITIVE_INFINITY
	private var way = Vector3d()

	override fun step(trip: Trip, going: Going): Step {
		val x = trip.x.last(); val z = trip.z.last()
		val to = Vector3d(x - going.at.x, 0.0, z - going.at.z)
		val far = to.length()
		if (far < THERE) trip.there = true
		if (trip.there) waited = 0 else if (far < least - 2.0) { least = far; waited = 0 } else if (++waited > STUCK) return Step(null, End.STUCK)
		val high = land(going.at.x, going.at.z, x, z) + (if (trip.there) min(height, LOW) else height)
		val rises = ((high - going.at.y) * 0.25).coerceIn(-CLIMBS, CLIMBS)
		val lift = Vector3d(0.0, (going.pull + (rises - going.velocity.y) / LIFTS).coerceIn(0.0, lifts), 0.0)
		// (Not off till it's nearly as high as it's to go: there may be a hill in its way.)
		val clear = ((going.at.y - high + height) / height * 2.0 - 0.6).coerceIn(0.0, 1.0)
		// (No faster than it can turn round and stop from.)
		val stops = min(push, 8.0)
		val fast = min(pace * clear, sqrt(2.0 * stops * 0.4 * max(0.0, far - 2.0) + TURNS * stops * TURNS * stops) - TURNS * stops).coerceAtLeast(0.0)
		if (way.length() < 0.5) way.set(going.front.x, 0.0, going.front.z).normalize()
		val short = (if (far > 1e-3) Vector3d(to).mul(fast / far) else Vector3d()).sub(going.velocity.x, 0.0, going.velocity.z)
		val wants = short.length()
		if (wants > IDLE) way = Vector3d(short).normalize() else if (far > 4 * THERE) way = Vector3d(to).normalize()
		val front = going.front.dot(way)
		return Step(Held(0.0, 0.0, if (wants > IDLE && front > 0.95) (wants / (EASES * push)).coerceIn(0.0, 1.0) else 0.0, 0.0, Vector3d(way), lift))
	}

	private companion object {
		const val THERE = 12.0
		const val LOW = 35
		const val CLIMBS = 6.0
		const val LIFTS = 1.5
		const val STUCK = 1200
		/** How long it takes it to turn round (seconds), how little off how it's to go it's let be (blocks a second), and over how long what it's off by is put right. */
		const val TURNS = 2.5
		const val IDLE = 0.6
		const val EASES = 1.5
	}
}
