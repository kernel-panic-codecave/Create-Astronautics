package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.physics.field.CompactWarpBubble
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import org.joml.Vector3d
import org.joml.Vector3dc
import kotlin.math.abs
import kotlin.math.sqrt
import net.kernelpanicsoft.astronautics.physics.field.WarpBubble as WarpBubbleField

/**
 * A warp bubble with an ellipsoidal wall: a warp-driven ship's, round its bounds (a round bubble is one with three equal
 * axes). Centred at [center], its three semi-axis vectors [axes] (game axes, their lengths the semi-axes), moving along
 * unit game [direction] at [speed] times c; [inner] the ellipsoidal radius inside which it's exactly flat (its wall from
 * there to 1: the compact wall; 0 for the tanh wall).
 */
data class WarpBubble(val center: Vector3dc, val axes: List<Vector3dc>, val direction: Vector3dc, val speed: Double, val inner: Double = 0.0) {
	/** The ellipsoidal radius of [position] (1 on the wall). */
	fun radius(position: Vector3dc): Double {
		val rel = Vector3d(position).sub(center)
		var s2 = 0.0
		for (axis in axes) {
			val u = rel.dot(axis) / axis.lengthSquared()
			s2 += u * u
		}
		return sqrt(s2)
	}

	/** Its longest semi-axis. */
	val reach: Double get() = axes.maxOf { it.length() }

	fun source() = WarpBubbleKind.of(this)
}

/** Warp bubbles ([WarpBubble]): each a warp bubble (compact where it has an inner flat region), carried at its speed. */
object WarpBubbleKind : SourceKind<WarpBubble> {
	override val name = "warp bubble"

	override fun instances(data: WarpBubble, frame: SourceFrame): List<SourceInstance> {
		val axes = data.axes.flatMap { axis -> frame.turn(Vector3d(axis).div(axis.lengthSquared())).toList() }.toDoubleArray()
		val n = frame.turn(Vector3d(data.direction).normalize())
		// (Carried at its speed along its push: matter feels the field move (FieldSet.timeRate); the lens takes it frozen.)
		val velocity = DoubleArray(3) { n[it] * data.speed }
		return listOf(
			if (data.inner > 0.0) SourceInstance(CompactWarpBubble, frame.place(data.center), axes + n + doubleArrayOf(data.speed, data.inner), velocity = velocity)
			else SourceInstance(WarpBubbleField, frame.place(data.center), axes + n + doubleArrayOf(data.speed, WALL_SHARPNESS), velocity = velocity),
		)
	}

	// As a bubble's: of order speed over its size within a wall's reach of it, nothing past.
	override fun strengthAt(data: WarpBubble, position: Vector3dc) = if (data.radius(position) < 1.5) abs(data.speed) / data.reach else 0.0
	override fun centre(data: WarpBubble) = data.center
	override fun contains(data: WarpBubble, position: Vector3dc) = data.radius(position) < 1.0
	override fun region(data: WarpBubble) = box(data.center, 1.6 * data.reach)
	override fun outline(data: WarpBubble) = listOf(SourceOutline.Wall(data.center, data.axes, data.direction, data.speed, 0xffffff))
	override val pushes = true
}
