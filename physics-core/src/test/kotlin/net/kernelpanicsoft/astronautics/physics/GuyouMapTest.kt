package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.galaxy.GlobeChart
import net.kernelpanicsoft.astronautics.physics.galaxy.GuyouMap
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GuyouMapTest {
	private val half = 4_000_000.0
	private val map = GuyouMap(half)

	private fun globe(x: Double, z: Double) = DoubleArray(3).also { map.toGlobe(x, z, it) }
	private fun apart(a: DoubleArray, b: DoubleArray) = sqrt((0..2).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })
	private fun assertAt(x: Double, y: Double, z: Double, at: DoubleArray) = assertTrue(apart(doubleArrayOf(x, y, z), at) < 1e-7, at.contentToString())

	/** The middle, the poles, the quarters and the corners are where Guyou's has them, and north's up. */
	@Test
	fun itsLandmarksAreInTheirPlaces() {
		val r = sqrt(0.5)
		assertAt(1.0, 0.0, 0.0, globe(0.0, 0.0))
		assertAt(0.0, 0.0, 1.0, globe(0.0, -half / 2))
		assertAt(0.0, 0.0, -1.0, globe(0.0, half / 2))
		assertAt(0.0, 1.0, 0.0, globe(half / 2, 0.0))
		assertAt(-1.0, 0.0, 0.0, globe(half, 0.0))
		assertAt(0.0, 0.0, 1.0, globe(half, -half / 2))
		assertAt(0.0, r, r, globe(half / 2, -half / 2))
		assertAt(0.0, -r, -r, globe(-half / 2, half / 2))
	}

	/** Every place on the ground is one on the globe, and that one it: to a hundredth of a block, by the corners too. */
	@Test
	fun thereAndBack() {
		val random = Random(1)
		val back = DoubleArray(2)
		var worst = 0.0
		repeat(20_000) {
			val x = (random.nextDouble() * 2 - 1) * half * 0.999999
			val z = (random.nextDouble() - 0.5) * half * 0.999999
			val g = globe(x, z)
			assertEquals(1.0, apart(g, DoubleArray(3)), 1e-12)
			map.toGround(g[0], g[1], g[2], back)
			worst = maxOf(worst, hypot(back[0] - x, back[1] - z))
		}
		assertTrue(worst < 0.01, "$worst blocks off")
	}

	/** The ground carries on over each edge: the north and south ones turned half round. */
	@Test
	fun theEdgesMeet() {
		val random = Random(2)
		val home = DoubleArray(3)
		repeat(2_000) {
			val x = (random.nextDouble() * 2 - 1) * half
			val z = (random.nextDouble() - 0.5) * half
			val over = random.nextDouble() * 1000
			assertTrue(apart(globe(half + over, z), globe(-half + over, z)) < 1e-9)
			for (side in listOf(-1, 1)) {
				val past = globe(x, side * (half / 2 + over))
				assertTrue(apart(past, globe(half - x, side * (half / 2 - over))) < 1e-9)
				assertTrue(apart(past, globe(x, side * (half / 2 - over))) < 0.01, "a step over is a step on")
			}
			map.home(x, -half / 2 - 1 - over, home)
			assertEquals(-1.0, home[2])
			assertTrue(home[0] in -half..half && home[1] in -half / 2..half / 2)
		}
	}

	/** Shapes are true: a step east and one south on the ground are as long on the globe, and square; as long as [GuyouMap.scale] has it. */
	@Test
	fun shapesAreTrue() {
		val random = Random(3)
		val step = 50.0
		repeat(5_000) {
			val x = (random.nextDouble() * 2 - 1) * half
			val z = (random.nextDouble() - 0.5) * half
			if (hypot(abs(x) - half / 2, abs(z) - half / 2) < GuyouMap.SQUASHED * half + 100) return@repeat
			val a = globe(x - step, z); val b = globe(x + step, z)
			val c = globe(x, z - step); val d = globe(x, z + step)
			val east = apart(a, b)
			val south = apart(c, d)
			assertEquals(1.0, east / south, 1e-3)
			assertEquals(0.0, (0..2).sumOf { (b[it] - a[it]) * (d[it] - c[it]) } / (east * south), 1e-3)
			// (East, south and out are right-handed as on the ground: east × north = out.)
			val o = globe(x, z)
			val e = DoubleArray(3) { b[it] - a[it] }
			val n = DoubleArray(3) { c[it] - d[it] }
			assertTrue((e[1] * n[2] - e[2] * n[1]) * o[0] + (e[2] * n[0] - e[0] * n[2]) * o[1] + (e[0] * n[1] - e[1] * n[0]) * o[2] > 0)
			assertEquals(map.scale(x, z), 2 * step / (east * half / Math.PI), 2e-3 * map.scale(x, z))
		}
	}

	/** By a corner too the ground's never past some three times the globe's any way (of a globe as far round as it's wide), nor two to one out of shape; and that eases off to nothing. */
	@Test
	fun cornersAreNotWithoutEnd() {
		for (away in listOf(20.0, 1_000.0, 50_000.0, 400_000.0, 700_000.0)) for (turn in listOf(0.3, 1.0, 2.2, 3.0)) {
			val x = half / 2 + away * Math.cos(turn); val z = -half / 2 + away * Math.sin(turn)
			val step = away * 1e-3
			val toward = apart(globe(x - step * Math.cos(turn), z - step * Math.sin(turn)), globe(x + step * Math.cos(turn), z + step * Math.sin(turn)))
			val round = apart(globe(x + step * Math.sin(turn), z - step * Math.cos(turn)), globe(x - step * Math.sin(turn), z + step * Math.cos(turn)))
			val big = 2 * step / (half / Math.PI)
			assertTrue(big / toward < 3.4 && big / round < 1.8, "$away off: ${big / toward}, ${big / round}")
			assertEquals(2.0, round / toward, 0.1, "$away off")
			assertEquals(map.scale(x, z), sqrt(big / toward * big / round), 0.02 * map.scale(x, z))
		}
		// (Out from one, a little at a time: no step in how big it is, and less and less out of shape.)
		var last = 2.05
		var size = map.scale(half / 2 + 1_000_000.0, 0.0 - half / 2 + 1.0)
		for (away in 1_000_000..1_500_000 step 10_000) {
			val x = half / 2 + away; val z = -half / 2 + 1.0
			val shape = apart(globe(x, z - 50), globe(x, z + 50)) / apart(globe(x - 50, z), globe(x + 50, z))
			assertTrue(shape < last + 0.01 && shape > 0.99, "$shape out of shape $away off, after $last")
			val now = map.scale(x, z)
			assertTrue(abs(now - size) < 0.03 * size, "$now times the globe $away off, after $size")
			last = shape; size = now
		}
		assertEquals(1.0, last, 0.01)
	}

	/** North on the ground is the way to more latitude: a step that way goes up the globe by as much as any does. */
	@Test
	fun northIsTowardThePole() {
		val random = Random(5)
		assertEquals(0.0, map.north(0.0, 0.0), 1e-6)
		assertEquals(0.0, map.north(half / 2, 1000.0), 1e-6)
		repeat(2_000) {
			val x = (random.nextDouble() * 2 - 1) * half
			val z = (random.nextDouble() - 0.5) * half
			if (hypot(abs(x) - half / 2, abs(z) - half / 2) < GuyouMap.SQUASHED * half + 100) return@repeat
			val north = map.north(x, z)
			val step = 40.0
			fun up(turn: Double) = globe(x + step * Math.sin(turn), z - step * Math.cos(turn))[2]
			assertTrue(up(north) > globe(x, z)[2])
			assertEquals(up(north + 0.3), up(north - 0.3), 2e-9)
		}
	}

	/** A chart over ground that folds: whichever way it came, over what's under it, its axes the ground's; and at the ground's middle as one over ground that doesn't. */
	@Test
	fun chartsAreTheGroundUnderThem() {
		val random = Random(5)
		val frame = DoubleArray(9)
		repeat(2_000) {
			val u = random.nextDouble()
			val v = random.nextDouble()
			val x = (u - 0.5) * 2 * half
			val z = (v - 0.5) * half
			val spin = random.nextDouble() * 6
			val from = GlobeChart(map).also { it.startAt(u, v) }
			from.frame(spin, frame)
			val there = GlobeChart(map).also { it.startAt(random.nextDouble(), random.nextDouble()); it.follow(DoubleArray(3) { k -> frame[k] * 1e6 }, spin) }
			assertEquals(u, there.u, 1e-8)
			assertEquals(v, there.v, 1e-8)
			// (A little off its corners, where the ground's axes swing round in no way at all.)
			if (hypot(abs(x) - half / 2, abs(z) - half / 2) > half * 0.01) assertTrue(there.apart(from) < 1e-4, "${there.apart(from)} apart at $x, $z")
			// (Out, east and north: square, and right-handed; ground to its east is that way on the globe, but by a corner.)
			assertEquals(0.0, (0..2).sumOf { from.s[it] * from.e[it] }, 1e-9)
			for (k in 0..2) assertEquals(from.s[k], from.e[(k + 1) % 3] * from.n[(k + 2) % 3] - from.e[(k + 2) % 3] * from.n[(k + 1) % 3], 1e-9)
			if (hypot(abs(x) - half / 2, abs(z) - half / 2) > half * 0.4) {
				val on = GlobeChart(map).also { it.startAt((x + 1000) / (2 * half) + 0.5, v) }
				val way = DoubleArray(3) { on.s[it] - from.s[it] }
				val far = sqrt(way.sumOf { it * it })
				assertTrue((0..2).sumOf { way[it] / far * from.e[it] } > 0.999, "east is off at $x, $z")
			}
		}
		val folded = GlobeChart(map).also { it.startAt(0.5, 0.5) }
		val plain = GlobeChart().also { it.startAt(0.5, 0.5) }
		assertTrue(folded.apart(plain) < 1e-6 && (0..2).all { abs(folded.s[it] - plain.s[it]) < 1e-9 }, "the ground's middle isn't the same place")
	}
}
