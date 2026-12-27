package net.kernelpanicsoft.astronautics.physics.field

import space.kscience.kmath.expressions.MST

/** A bubble's parameters: its semi-axes' reciprocals (each axis over its length squared), push direction and speed. */
private object BubbleParameters {
	val axisA = FieldParameter("axisA", 3)
	val axisB = FieldParameter("axisB", 3)
	val axisC = FieldParameter("axisC", 3)
	val direction = FieldParameter("n", 3)
	val speed = FieldParameter("v")
	val all = listOf(axisA, axisB, axisC, direction, speed)

	/** The ellipsoidal radius s: 1 on the wall. */
	fun radius(): MST = mst {
		val a = dot(POSITION, vec(axisA))
		val b = dot(POSITION, vec(axisB))
		val c = dot(POSITION, vec(axisC))
		sqrt(a * a + b * b + c * c)
	}

	/** δg for profile f: δg^ti = −v f n^i, δg^ij = −v² f² n^i n^j. */
	fun metric(f: MST): InverseMetric = mst {
		val v = speed.scalar
		val n = vec(direction)
		InverseMetric(num(0.0), scale(n, -(v * f)), outer(n, -(v * v * f * f)))
	}
}

/**
 * An Alcubierre warp bubble with an ellipsoidal wall (round a ship), pushing at coordinate speed v along n: its wall
 * [sigma] sharp on the ellipsoidal radius s (1 on the wall). Its parameters' axes are each semi-axis vector over its
 * length squared (so s² = Σ (x · axis)²). (physics-core's WarpEllipsoid, its tanh wall.)
 */
object WarpBubble : FieldType {
	override val id = "astronautics:warp_bubble"
	val sigma = FieldParameter("sigma")
	override val parameters = BubbleParameters.all + sigma
	override val metric: InverseMetric = BubbleParameters.metric(wall(BubbleParameters.radius(), num(1.0), sigma.scalar))
}

/**
 * A warp bubble whose shape has compact support: exactly 1 inside ellipsoidal radius [inner] (a ship's box inside it
 * feels nothing at any warp), easing to exactly 0 at 1 by the C² smootherstep 6t⁵ − 15t⁴ + 10t³. (WarpEllipsoid with
 * inner > 0.)
 */
object CompactWarpBubble : FieldType {
	override val id = "astronautics:compact_warp_bubble"
	val inner = FieldParameter("inner")
	override val parameters = BubbleParameters.all + inner
	override val metric: InverseMetric = mst {
		val t = clamp01((num(1.0) - BubbleParameters.radius()) / (num(1.0) - inner.scalar))
		BubbleParameters.metric(t * t * t * (t * (num(6.0) * t - num(15.0)) + num(10.0)))
	}
}
