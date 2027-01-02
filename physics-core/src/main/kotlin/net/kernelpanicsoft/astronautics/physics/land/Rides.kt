package net.kernelpanicsoft.astronautics.physics.land

import java.util.PriorityQueue
import kotlin.math.ceil

/**
 * Ways to go that take trains part of it (docs/space.md: Train lines): on foot to a stop, by the next train there, on foot to another's stop if that's sooner, and on foot
 * from the last. All times are seconds from now.
 */
object Rides {
	/** Where a line stops, in [level] ("" : nowhere that's known). */
	class Stop(val level: String, val x: Double, val z: Double)

	/** A train: in [seconds] it's at its line's stop [next]; less than none, it's been there that long. */
	class Due(val next: Int, val seconds: Double)

	/** A line going round its [stops] for ever: [legs] the seconds it takes to each from the one before, [stays] how long it's at each. */
	class Line(val stops: List<Stop>, val legs: DoubleArray, val stays: DoubleArray, val trains: List<Due>) {
		val size get() = stops.size
		/** Once round. */
		val round = legs.sum() + stays.sum()

		/** How long after it's come to [from] it comes to [to] (the same: once round). */
		fun between(from: Int, to: Int): Double {
			var sum = 0.0
			var k = from
			do { sum += stays[k]; k = (k + 1) % size; sum += legs[k] } while (k != to)
			return sum
		}

		/** When [train] first comes to [stop], from now on or staying there now. */
		fun comes(train: Due, stop: Int): Double = if (train.next == stop) train.seconds else train.seconds + between(train.next, stop)

		/** When the first train leaves [stop] that one who's there at [since] can take; infinite if none does. */
		fun leaves(stop: Int, since: Double): Double = trains.minOfOrNull { train ->
			val first = comes(train, stop) + stays[stop]
			if (first >= since || round <= 0.0) first else first + round * ceil((since - first) / round)
		} ?: Double.POSITIVE_INFINITY
	}

	/** On [line] from its stop [from], left at [leaves], to [to], come to at [comes]. */
	class Ride(val line: Int, val from: Int, val to: Int, val leaves: Double, val comes: Double)

	/** The [rides] of a way, in turn (none: all of it on foot), and how long it takes in all. */
	class Plan(val rides: List<Ride>, val seconds: Double)

	/** Nobody changes trains for one farther off than this on foot (seconds). */
	private const val CHANGES = 300.0

	/** Time to be on the platform before it leaves. */
	private const val BOARDS = 2.0

	private class At(val line: Int, val stop: Int, val time: Double, val before: At?, val ride: Ride?)

	/**
	 * The soonest way from ([x], [z]) to ([toX], [toZ]) in [level] that takes a train; null if none does. [walk]: how long it's on foot from one place to another.
	 * Or from [aboard] a train (which of the lines, and which of its trains): the first of its rides is the rest of that one.
	 */
	fun find(lines: List<Line>, level: String, x: Double, z: Double, toX: Double, toZ: Double, aboard: Pair<Int, Due>? = null, walk: (Double, Double, Double, Double) -> Double): Plan? {
		val soonest = lines.map { DoubleArray(it.size) { Double.POSITIVE_INFINITY } }
		val queue = PriorityQueue<At>(compareBy { it.time })
		var best = Double.POSITIVE_INFINITY
		var last: At? = null
		fun waits(line: Int, stop: Int, time: Double, before: At?, ride: Ride?) {
			if (time >= soonest[line][stop] || time >= best) return
			soonest[line][stop] = time
			queue += At(line, stop, time, before, ride)
		}
		/** Off [line] at [stop] by [ride]: on to where it's to, or to where another stops. */
		fun off(ride: Ride, before: At?) {
			val at = lines[ride.line].stops[ride.to]
			if (at.level == "") return
			val here = At(ride.line, ride.to, ride.comes, before, ride)
			if (at.level == level) (ride.comes + walk(at.x, at.z, toX, toZ)).let { if (it < best) { best = it; last = here } }
			for ((n, line) in lines.withIndex()) for ((k, stop) in line.stops.withIndex()) {
				if (n == ride.line || stop.level != at.level) continue
				val far = walk(at.x, at.z, stop.x, stop.z)
				if (far <= CHANGES) waits(n, k, ride.comes + far, here, ride)
			}
		}
		if (aboard == null) {
			for ((n, line) in lines.withIndex()) for ((k, stop) in line.stops.withIndex()) if (stop.level == level) waits(n, k, walk(x, z, stop.x, stop.z), null, null)
		} else {
			val (n, train) = aboard
			val line = lines[n]
			for (k in 0 until line.size) { val comes = line.comes(train, k); off(Ride(n, (train.next + line.size - 1) % line.size, k, 0.0, comes.coerceAtLeast(0.0)), null) }
		}
		while (true) {
			val at = queue.poll() ?: break
			if (at.time >= best) break
			if (at.time > soonest[at.line][at.stop]) continue
			val line = lines[at.line]
			val leaves = line.leaves(at.stop, at.time + BOARDS)
			if (leaves >= best) continue
			var comes = leaves
			for (k in 1 until line.size) {
				val to = (at.stop + k) % line.size
				comes += line.legs[to]
				off(Ride(at.line, at.stop, to, leaves, comes), at)
				comes += line.stays[to]
			}
		}
		val rides = ArrayList<Ride>()
		// (Each one waiting was let off the ride before it; the last's ride is its own.)
		var k = last ?: return null
		while (true) { rides += k.ride!!; val waiting = k.before ?: break; k = waiting.before ?: break }
		return Plan(rides.reversed(), best)
	}
}
