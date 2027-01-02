package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.land.Rides
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RidesTest {
	private val walk = { ax: Double, az: Double, bx: Double, bz: Double -> hypot(bx - ax, bz - az) / 4.0 }
	private fun stop(x: Double, z: Double = 0.0, level: String = "land") = Rides.Stop(level, x, z)

	/** Between stops a thousand blocks apart in 50 seconds, 10 at each. */
	private fun line(vararg trains: Rides.Due, stops: List<Rides.Stop> = listOf(stop(0.0), stop(1000.0), stop(2000.0), stop(1000.0))) =
		Rides.Line(stops, DoubleArray(stops.size) { 50.0 }, DoubleArray(stops.size) { 10.0 }, trains.toList())

	@Test
	fun `to the stop, by the next train, and on`() {
		val line = line(Rides.Due(0, 30.0))
		val plan = assertNotNull(Rides.find(listOf(line), "land", 0.0, 40.0, 2000.0, 80.0, walk = walk))
		val ride = plan.rides.single()
		assertEquals(0, ride.from); assertEquals(2, ride.to)
		// (It leaves at 40, there 50 + 10 + 50 on, and 20 on foot.)
		assertEquals(40.0, ride.leaves, 1e-9); assertEquals(150.0, ride.comes, 1e-9); assertEquals(170.0, plan.seconds, 1e-9)
	}

	@Test
	fun `a train that's missed comes round again`() {
		val line = line(Rides.Due(0, -9.0))
		assertEquals(1.0, line.leaves(0, 0.0), 1e-9)
		assertEquals(241.0, line.leaves(0, 10.0), 1e-9)
		assertEquals(121.0, line(Rides.Due(0, -9.0), Rides.Due(2, -9.0)).leaves(0, 10.0), 1e-9)
		assertEquals(Double.POSITIVE_INFINITY, line().leaves(0, 0.0))
		assertNull(Rides.find(listOf(line()), "land", 0.0, 0.0, 2000.0, 0.0, walk = walk))
	}

	@Test
	fun `a change from one line to another`() {
		val other = line(Rides.Due(0, 200.0), stops = listOf(stop(2000.0, 40.0), stop(2000.0, 3000.0)))
		val plan = assertNotNull(Rides.find(listOf(line(Rides.Due(0, 0.0)), other), "land", 0.0, 0.0, 2000.0, 3000.0, walk = walk))
		assertEquals(listOf(0, 1), plan.rides.map { it.line })
		assertEquals(2, plan.rides[0].to); assertEquals(1, plan.rides[1].to)
		assertEquals(260.0, plan.seconds, 1e-9)
	}

	@Test
	fun `aboard, off where it's soonest from`() {
		val train = Rides.Due(1, 20.0)
		val plan = assertNotNull(Rides.find(listOf(line(train)), "land", 500.0, 0.0, 2000.0, 0.0, 0 to train, walk))
		assertEquals(2, plan.rides.single().to); assertEquals(80.0, plan.seconds, 1e-9)
		val near = assertNotNull(Rides.find(listOf(line(train)), "land", 500.0, 0.0, 1040.0, 0.0, 0 to train, walk))
		assertEquals(1, near.rides.single().to)
	}

	@Test
	fun `through another level, and not off where nobody knows`() {
		val line = line(Rides.Due(0, 0.0), stops = listOf(stop(0.0), stop(0.0, 0.0, "nether"), stop(0.0, 0.0, ""), stop(3000.0)))
		val plan = assertNotNull(Rides.find(listOf(line), "land", 0.0, 0.0, 3000.0, 0.0, walk = walk))
		assertEquals(3, plan.rides.single().to)
		assertTrue(plan.seconds < 250.0)
	}
}
