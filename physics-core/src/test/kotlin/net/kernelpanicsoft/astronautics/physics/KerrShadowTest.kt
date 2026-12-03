package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.shadow.KerrShadow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

class KerrShadowTest {
	@Test
	fun `without spin the shadow is a circle of 3 root 3 M`() {
		val radii = KerrShadow.radii(0.0, PI / 3.0, 32)
		for (r in radii) assertClose(3.0 * sqrt(3.0), r, 1e-3, "radius")
	}

	@Test
	fun `near-extreme spin seen edge-on spans about -2 to 7 M across the axis and 5 M along it`() {
		val loop = KerrShadow.outline(0.998, PI / 2.0)
		val left = loop.minOf { it[0] }
		val right = loop.maxOf { it[0] }
		val top = loop.maxOf { it[1] }
		assertTrue(left in -2.6..-1.8, "flattened (approaching) side at α = $left")
		assertTrue(right in 6.6..7.1, "far side at α = $right")
		assertTrue(top in 4.9..5.3, "height ±$top")
	}

	@Test
	fun `the shadow is mirror symmetric along the axis and negative spin mirrors it across`() {
		val bins = 32
		val radii = KerrShadow.radii(0.9, 1.2, bins)
		for (k in 0 until bins) assertClose(radii[k], radii[bins - 1 - k], 1e-6, "β mirror at bin $k")
		val mirrored = KerrShadow.radii(-0.9, 1.2, bins)
		// (Bin k at angle θ_k; mirrored across β, π − θ_k: bin bins/2 − 1 − k.)
		for (k in 0 until bins) assertClose(radii[k], mirrored[(bins / 2 - 1 - k + bins) % bins], 1e-6, "α mirror at bin $k")
	}

	@Test
	fun `seen down the spin axis the shadow is round`() {
		val radii = KerrShadow.radii(0.9, 0.0, 32)
		val spread = radii.max() - radii.min()
		assertTrue(spread < 0.02 * radii.average(), "round within 2%: ${radii.min()}..${radii.max()}")
		assertTrue(abs(radii.average() - 3.0 * sqrt(3.0)) < 0.6, "about the round radius: ${radii.average()}")
	}
}
