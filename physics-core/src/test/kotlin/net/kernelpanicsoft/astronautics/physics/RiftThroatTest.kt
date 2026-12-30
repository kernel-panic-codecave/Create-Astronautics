package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.Rift
import net.kernelpanicsoft.astronautics.physics.galaxy.SeededRandom
import net.kernelpanicsoft.astronautics.physics.wormhole.RiftFall
import net.kernelpanicsoft.astronautics.physics.wormhole.RiftThroat
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A tear's throat (wormhole.RiftThroat): between its two ends, through either way, as wide as a ship all along. */
class RiftThroatTest {
	private val reach = 120.0
	private val flat = listOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0))
	private fun length(v: DoubleArray) = sqrt(v.sumOf { it * it })
	private fun apart(a: DoubleArray, b: DoubleArray) = sqrt(a.indices.sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
	private fun dot(a: DoubleArray, b: DoubleArray) = a.indices.sumOf { a[it] * b[it] }

	/** Some thing's way in from outside at [seed]'s throat: its face, going [v] (a second). */
	private class In(val throat: RiftThroat, val hit: DoubleArray, val v: DoubleArray)

	private fun ways(seed: Long, many: Int): List<In> {
		val rift = Rift(seed, reach)
		val throat = RiftThroat(rift, seed)
		val some = SeededRandom(seed + 77L)
		val out = ArrayList<In>()
		while (out.size < many) {
			val from = DoubleArray(3) { some.gaussian() }.let { v -> DoubleArray(3) { v[it] / length(v) * 200.0 } }
			val to = DoubleArray(3) { some.range(-20.0, 20.0) }
			val hit = rift.entered(from, to) ?: continue
			val d = DoubleArray(3) { to[it] - from[it] }
			out += In(throat, hit, DoubleArray(3) { d[it] / length(d) * 60.0 })
		}
		return out
	}

	/** Followed from [spot] till it's out; null if it's still in after a minute. */
	private fun out(throat: RiftThroat, spot: RiftThroat.Spot, v: DoubleArray): Pair<RiftThroat.Out, Double>? {
		val fall = RiftFall(throat, spot, v, 0.0)
		var t = 0.05
		while (t < 60.0) {
			val at = fall.at(t)
			if (at.x[3] <= 0.0 || at.x[3] >= throat.length) return throat.leave(at) to t
			t += 0.05
		}
		return null
	}

	/** Its ends are its rift's shape, and that turned through its middle; it's open all along for every seed, wide enough for a ship. */
	@Test
	fun opensAllAlong() {
		for (seed in 0L until 60L) {
			val rift = Rift(seed, reach)
			val throat = RiftThroat(rift, seed)
			val n = DoubleArray(4)
			assertEquals(0.0, throat.knots.first().a)
			assertEquals(0.0, throat.knots.last().b)
			for (k in 0..40) {
				val w = throat.length * k / 40.0
				var most = -1e9
				var size = 0
				for (i in -12..12) for (j in -24..24) for (l in -12..12) {
					val deep = throat.slope(doubleArrayOf(5.0 * i, 5.0 * j, 5.0 * l, w), n)
					if (deep > 0.0) size++
					most = maxOf(most, deep)
				}
				assertTrue(most > 0.05 * reach, "pinched to $most at $w, seed $seed")
				assertTrue(size * 125.0 > 60_000.0, "only ${size * 125} blocks round at $w, seed $seed")
			}
		}
	}

	/** Whatever's carried along keeps its size and is square to what it was; the way's along the sheet, whatever's in the way. */
	@Test
	fun carriesAxesAlong() {
		var ticks = 0
		var leaps = 0
		var off = 0
		for (seed in 0L until 12L) for (each in ways(seed, 8)) {
			val spot = each.throat.enter(each.hit, false, flat)
			val fall = RiftFall(each.throat, spot, each.v, 3.0)
			var before = fall.at(3.0).x
			ticks += 80
			val n = DoubleArray(4)
			for (k in 1..80) {
				val at = fall.at(3.0 + 0.05 * k)
				if (abs(each.throat.slope(at.x, n)) > 0.05) off++
				for ((i, a) in at.ways.withIndex()) {
					assertEquals(0.0, dot(a, at.n), 1e-9)
					for ((j, b) in at.ways.withIndex()) assertEquals(if (i == j) 1.0 else 0.0, dot(a, b), 1e-6)
				}
				if (apart(before, at.x) > 4.0) leaps++
				before = at.x
			}
			// (The same asked for again, back in time.)
			assertTrue(apart(fall.at(4.01).x, RiftFall(each.throat, spot, each.v, 3.0).at(4.01).x) < 1e-9)
		}
		// (60 a second, 20 times a second: 3 blocks a tick. Farther only over an edge of the sheet sharper than a step.)
		println("Rift throat: $leaps leaps in $ticks ticks, off the sheet at $off")
		assertTrue(leaps < 0.01 * ticks, "$leaps leaps in $ticks ticks")
		assertTrue(off < 0.01 * ticks, "off the sheet at $off of $ticks ticks")
	}

	/** In at a face and straight back out of it: by where it was, going back; at either end. */
	@Test
	fun comesBackOutWhereItWent() {
		val far = ArrayList<Double>()
		for (seed in 0L until 20L) for (each in ways(seed, 5)) for (atB in listOf(false, true)) {
			val spot = each.throat.enter(each.hit, atB, flat)
			val out = each.throat.leave(spot)
			assertEquals(atB, out.atB)
			far += apart(out.y, each.hit)
			// (As it was turned; but for what of it faces another of its facets.)
			val same = out.ways.indices.sumOf { dot(out.ways[it], flat[it]) }
			if (apart(out.y, each.hit) < 0.3) assertTrue(same > 2.8, "turned: $same")
		}
		// (Its throat's shape is its own blurred: in by the side of a branch, that's some way off.)
		far.sort()
		println("Rift throat: back out ${far[far.size / 2]} from where it went in, ${far[far.size * 9 / 10]} for one in ten, ${far.last()} at most")
		assertTrue(far[far.size / 2] < 5.0 && far.last() < 30.0, "out as far as ${far.last()} from where it went in, half of them ${far[far.size / 2]}")
	}

	/** Most of what goes in, not only at its middle, comes out of its other end, never turned inside out; and little's caught in it long. */
	@Test
	fun leadsThrough() {
		var through = 0
		var all = 0
		var caught = 0
		for (seed in 0L until 30L) {
			var here = 0
			for (each in ways(seed, 12)) for (atB in listOf(false, true)) {
				all++
				val spot = each.throat.enter(each.hit, atB, flat)
				val (out, took) = out(each.throat, spot, each.v) ?: run { caught++; null } ?: continue
				assertTrue(took > 0.04)
				val x = out.ways
				val det = x[0][0] * (x[1][1] * x[2][2] - x[1][2] * x[2][1]) - x[0][1] * (x[1][0] * x[2][2] - x[1][2] * x[2][0]) + x[0][2] * (x[1][0] * x[2][1] - x[1][1] * x[2][0])
				assertEquals(1.0, det, 1e-6)
				val deep = each.throat.rift.clearance(out.y)
				assertTrue(deep in -4.0..0.05, "out $deep inside the face")
				if (out.atB == atB) continue
				here++
				through++
			}
			assertTrue(here > 6, "only $here of 24 through, seed $seed")
		}
		println("Rift throat: $through of $all through, $caught caught")
		assertTrue(through > 0.6 * all, "$through of $all through")
		assertTrue(caught < 0.03 * all, "$caught of $all caught")
	}
}
