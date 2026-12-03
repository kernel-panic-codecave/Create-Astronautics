package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.kernelpanicsoft.astronautics.physics.field.WarpTubeSegment
import org.joml.Vector3dc
import kotlin.math.abs

/**
 * A warp tube: a warp field of [radius] blocks round the polyline [spine] (game coordinates), pushing at [speed] times c
 * along it (more than 1 is faster than light): a maglev train's, round its carriages and bending with its track.
 */
data class WarpTube(val spine: List<Vector3dc>, val speed: Double, val radius: Double) {
	/** Its distance from [position] (to the nearest point of the spine). */
	fun distance(position: Vector3dc): Double = polylineDistance(spine, position)

	fun source() = WarpTubeKind.of(this)
}

/** Warp tubes ([WarpTube]): each a chain of warp tube segments, one union group. */
object WarpTubeKind : SourceKind<WarpTube> {
	override val name = "warp tube"

	override fun instances(data: WarpTube, frame: SourceFrame): List<SourceInstance> {
		val group = frame.group()
		return segments(data.spine, data.radius, frame) { doubleArrayOf(data.speed) }.map { (start, parameters) -> SourceInstance(WarpTubeSegment, start, parameters, group) }
	}

	// As a bubble's: of order speed / radius within a wall's reach of it, nothing past.
	override fun strengthAt(data: WarpTube, position: Vector3dc) = if (data.distance(position) < 1.5 * data.radius) abs(data.speed) / data.radius else 0.0
	override fun centre(data: WarpTube) = data.spine[data.spine.size / 2]
	override fun contains(data: WarpTube, position: Vector3dc) = data.distance(position) < data.radius
	override fun region(data: WarpTube) = spineBox(data.spine, data.radius)
	override fun outline(data: WarpTube) = listOf(SourceOutline.Tube(data.spine, data.radius, if (data.speed < 0.0) -1 else 1, 0x40c0ff))
	override val pushes = true
}
