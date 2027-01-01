package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.land.Walk
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WalkTest {
	/** 200 cells of 4 blocks a side, each by what's at its middle, from the middle of them all. */
	private fun ground(kind: (Double, Double) -> Byte = { _, _ -> Walk.LAND }, height: (Double, Double) -> Double) = Walk(4, -400.0, -400.0, 200, 200).also { w ->
		for (i in w.heights.indices) { w.heights[i] = height(w.x(i), w.z(i)).roundToInt().toShort(); w.kinds[i] = kind(w.x(i), w.z(i)) }
	}

	private fun Walk.Way.aside() = z.maxOf { abs(it) }

	@Test
	fun `on the flat it goes straight, at a walk`() {
		val way = ground { _, _ -> 64.0 }.way(-300.0, -100.0, 300.0, 150.0)
		val far = hypot(600.0, 250.0)
		assertEquals(far, way.length[0], 0.5)
		assertEquals(far / Walk.PACE, way.seconds[0], 0.5)
		assertEquals(300.0, way.x.last()); assertEquals(150.0, way.z.last())
	}

	@Test
	fun `round a steep hill, over a low one`() {
		fun hill(high: Double) = ground { x, z -> 64 + high * exp(-(x * x + z * z) / (2 * 60.0 * 60.0)) }
		val steep = hill(120.0); val round = steep.way(-300.0, 0.0, 300.0, 0.0)
		assertTrue(round.aside() > 50.0, "over the hill, ${round.aside()} aside")
		assertTrue(round.seconds[0] < steep.straight(-300.0, 0.0, 300.0, 0.0) * 0.9, "no quicker than straight over")
		val low = hill(8.0).way(-300.0, 0.0, 300.0, 0.0)
		assertTrue(low.aside() < 40.0, "a low hill's gone round, ${low.aside()} aside")
	}

	@Test
	fun `through the gap in a cliff`() {
		val way = ground { x, z -> if (x < 0 || z in 90.0..110.0) 64.0 else if (x < 40) 94.0 else 64.0 }.way(-200.0, 0.0, 200.0, 0.0)
		assertTrue(way.y.all { it < 65 }, "up the cliff")
		assertTrue(way.z.max() in 88.0..115.0)
	}

	@Test
	fun `across a stream, round a lake, never through lava`() {
		val stream = ground({ x, _ -> if (x in -6.0..6.0) Walk.WATER else Walk.LAND }) { _, _ -> 64.0 }.way(-200.0, 0.0, 200.0, 0.0)
		assertTrue(stream.aside() < 5.0)
		val lake = ground({ x, z -> if (hypot(x, z) < 100) Walk.WATER else Walk.LAND }) { _, _ -> 64.0 }.way(-200.0, 0.0, 200.0, 0.0)
		assertTrue(lake.kinds.none { it == Walk.WATER } && lake.aside() < 130.0, "${lake.aside()} aside")
		val lava = ground({ x, z -> if (x in -6.0..6.0 && z < 300) Walk.LAVA else Walk.LAND }) { _, _ -> 64.0 }.way(-200.0, 0.0, 200.0, 0.0)
		assertTrue(lava.kinds.none { it == Walk.LAVA })
	}

	@Test
	fun `soon found`() {
		val big = Walk(4, 0.0, 0.0, 512, 512)
		for (i in big.heights.indices) { big.kinds[i] = Walk.LAND; big.heights[i] = (64 + 40 * sin(big.x(i) / 90) * cos(big.z(i) / 70)).toInt().toShort() }
		big.way(20.0, 20.0, 2000.0, 2000.0)
		val start = System.nanoTime()
		val way = big.way(20.0, 20.0, 2000.0, 2000.0)
		val ms = (System.nanoTime() - start) / 1e6
		println("Walk: a way of ${way.length[0]} blocks, ${way.seconds[0]} s, found in $ms ms")
		assertTrue(ms < 2000.0, "$ms ms")
	}
}
