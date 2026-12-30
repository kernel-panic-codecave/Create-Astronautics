package net.kernelpanicsoft.astronautics.physics.wormhole

import kotlin.math.sqrt

/**
 * A free fall through a tear's [throat]: at time [epoch] (s) at [from] (its ways: the frame's three axes there), moving [velocity] by those
 * axes (a second), straight along the sheet from then on, the axes carried along with it. Followed a step at a time, and on
 * from where it was last asked for; past either end it's as it is there.
 */
class RiftFall(val throat: RiftThroat, from: RiftThroat.Spot, val velocity: DoubleArray, val epoch: Double) {
	val speed = sqrt(velocity.sumOf { it * it })
	private val start = with(from.copy(), velocity)
	private var now = start.copy()
	private var t = 0.0

	/** At [time]: where, with the frame's axes there. */
	@Synchronized
	fun at(time: Double): RiftThroat.Spot {
		// (Not before it began: it was outside.)
		val to = (time - epoch).coerceIn(0.0, MOST / maxOf(speed, 1e-9))
		if (to < t) {
			t = 0.0
			now = start.copy()
		}
		// (Whole steps kept, the rest gone from there: the same however often it's asked.)
		val each = if (speed > 1e-9) STEP / speed else Double.MAX_VALUE
		while (to - t > each) {
			throat.go(now, STEP)
			t += each
		}
		val here = now.copy()
		if (speed > 1e-9) throat.go(here, (to - t) * speed)
		return RiftThroat.Spot(here.x, here.n, here.ways.copyOfRange(1, here.ways.size))
	}

	companion object {
		private const val STEP = 0.5

		/** The farthest it's ever followed (blocks). */
		private const val MOST = 1e5

		/** [spot] with the way [v] (by its ways) goes ahead of them, 1 long (its first, if [v]'s nothing). */
		private fun with(spot: RiftThroat.Spot, v: DoubleArray): RiftThroat.Spot {
			val l = sqrt(v.sumOf { it * it })
			val way = if (l < 1e-9) spot.ways[0].copyOf() else DoubleArray(4) { k -> (0..2).sumOf { v[it] * spot.ways[it][k] } / l }
			return RiftThroat.Spot(spot.x, spot.n, arrayOf(way, *spot.ways))
		}

		/** [step] (by [spot]'s ways: the frame's axes) from there: straight that way along the sheet. */
		fun moved(throat: RiftThroat, spot: RiftThroat.Spot, step: DoubleArray): RiftThroat.Spot {
			val far = sqrt(step.sumOf { it * it })
			if (far < 1e-9) return spot.copy()
			val there = with(spot.copy(), step)
			throat.go(there, minOf(far, MOST))
			return RiftThroat.Spot(there.x, there.n, there.ways.copyOfRange(1, there.ways.size))
		}
	}
}
