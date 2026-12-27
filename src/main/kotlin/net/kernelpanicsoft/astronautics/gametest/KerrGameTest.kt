package net.kernelpanicsoft.astronautics.gametest

import net.kernelpanicsoft.archie.gametest.assertTrue
import net.kernelpanicsoft.astronautics.spacetime.BlackHole
import net.kernelpanicsoft.astronautics.spacetime.SpacetimeField
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestAssertException
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.item.FallingBlockEntity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** Spinning (Kerr) holes (M9). */
@Suppress("unused")
class KerrGameTest {
	/**
	 * Drops debris from rest at 3 r_s on the hole's +x side and returns its sideways (z) drift after [ticks], while
	 * it's still outside: frame dragging carries it around with the spin.
	 */
	private fun GameTestHelper.dragDrift(spin: Double, ticks: Long, check: (Double) -> Unit) {
		val rs = 2.0
		val center = Vec3(10.5, 4.5, 10.5)
		val setupTick = 2L // chunks start entity-ticking a moment after the test does
		var tick = 0L
		var debris: FallingBlockEntity? = null
		var holeAt = Vec3.ZERO
		var angle = 0.0
		val trace = StringBuilder()
		onEachTick {
			tick++
			if (tick == setupTick) {
				placeHole(center, rs)
				val level = level as ServerLevel
				val hole = SpacetimeField.blackHoles(level).single()
				SpacetimeField.updateBlackHole(level, hole.id) { it.copy(spin = spin) }
				holeAt = absoluteVec(center)
				val start = absoluteVec(Vec3(center.x + 3.0 * rs, center.y, center.z))
				debris = FallingBlockEntity.fall(level, BlockPos.containing(start), Blocks.SAND.defaultBlockState()).also {
					it.isNoGravity = true
					it.setPos(start.x, start.y - 0.49, start.z)
					it.deltaMovement = Vec3.ZERO
				}
			}
			debris?.takeIf { !it.isRemoved }?.let {
				val dx = it.x - holeAt.x
				val dz = it.z - holeAt.z
				angle = atan2(dz, dx)
				trace.append("[r=${"%.2f".format(sqrt(dx * dx + dz * dz))} φ=${"%.3f".format(angle)}] ")
			}
			if (tick == setupTick + ticks) {
				try {
					check(angle)
				} catch (failure: GameTestAssertException) {
					throw GameTestAssertException("${failure.message}; fall: $trace")
				}
				debris?.takeIf { !it.isRemoved }?.discard()
				clearHoles()
				succeed()
			}
		}
	}

	/**
	 * A spinning hole's inner horizon is a wall that destroys what reaches it (SpacetimeField.atSingularity): a point on
	 * its equator just inside r₋ has reached its end, one between the horizons hasn't yet; without spin, the
	 * singularity's 0.15 r_s as before.
	 */
	@GameTest(template = MEDIUM, batch = "astronautics_inner_horizon", timeoutTicks = 40)
	fun GameTestHelper.innerHorizonDestroys() {
		val rs = 4.0
		val center = Vec3(10.5, 4.5, 10.5)
		var tick = 0
		onEachTick {
			tick++
			if (tick != 2) return@onEachTick
			placeHole(center, rs)
			val level = level as ServerLevel
			val id = SpacetimeField.blackHoles(level).single().id
			val at = absoluteVec(center)
			// (On the equator, a point at spheroidal radius r is sqrt(r² + a²) from the centre.)
			fun reached(r: Double, a: Double): Boolean {
				val rho = sqrt(r * r + a * a)
				return SpacetimeField.atSingularity(level, Vector3d(at.x + rho, at.y, at.z)) != null
			}
			SpacetimeField.updateBlackHole(level, id) { it.copy(spin = 0.9) }
			val hole = SpacetimeField.blackHoles(level).single()
			val a = hole.spin * hole.mass
			val inner = hole.innerHorizonRadius
			assertTrue(inner > 0.15 * rs) { "the inner horizon ($inner) should lie outside the singularity's ${0.15 * rs}" }
			assertTrue(reached(0.95 * inner, a)) { "a point just inside the inner horizon ($inner) hasn't reached the wall" }
			assertTrue(!reached(0.5 * (inner + hole.horizonRadius), a)) { "a point between the horizons is already at the wall" }
			SpacetimeField.updateBlackHole(level, id) { it.copy(spin = 0.0) }
			assertTrue(SpacetimeField.blackHoles(level).single().innerHorizonRadius == 0.0) { "a non-spinning hole has an inner horizon" }
			assertTrue(reached(0.1 * rs, 0.0)) { "without spin, 0.1 r_s isn't at the singularity" }
			assertTrue(!reached(0.2 * rs, 0.0)) { "without spin, 0.2 r_s is already at the singularity" }
			clearHoles()
			succeed()
		}
	}

	/*
	 * Debris let go at rest (in these Kerr–Schild coordinates "at rest" carries a little retrograde angular momentum, so
	 * it first drifts slightly the other way) is swept around with the spin by the time it reaches the horizon. Positive
	 * spin is counter-clockwise about physics +z (game up): +x turns toward −z, so its game angle atan2(z, x) goes negative.
	 */

	@GameTest(template = MEDIUM, batch = "astronautics_drag_prograde", timeoutTicks = 60)
	fun GameTestHelper.positiveSpinDragsMatterAround() = dragDrift(0.9, 8) { angle ->
		assertTrue(angle < -0.05) { "Debris reached the horizon of a +0.9 hole at angle $angle; expected swept toward −z (negative)" }
	}

	@GameTest(template = MEDIUM, batch = "astronautics_drag_retrograde", timeoutTicks = 60)
	fun GameTestHelper.negativeSpinDragsTheOtherWay() = dragDrift(-0.9, 8) { angle ->
		assertTrue(angle > 0.05) { "Debris reached the horizon of a −0.9 hole at angle $angle; expected swept toward +z (positive)" }
	}

	/** Control: a non-spinning hole pulls straight in. */
	@GameTest(template = MEDIUM, batch = "astronautics_drag_none", timeoutTicks = 60)
	fun GameTestHelper.nonSpinningHolePullsStraightIn() = dragDrift(0.0, 8) { angle ->
		assertTrue(abs(angle) < 1e-3) { "Debris reached the horizon of a non-spinning hole at angle $angle; expected straight in" }
	}
}
