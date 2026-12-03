package net.kernelpanicsoft.astronautics.spacetime

import net.kernelpanicsoft.astronautics.physics.field.KrasnikovSegment
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import org.joml.Vector3dc

/**
 * A Krasnikov tube: static, of [radius] blocks round the curve [curve] (game coordinates), light along it running at
 * 1 / [k] times c: Krasnikov track's, along the routes trains are scheduled over it; its tilt at each of [curve]'s
 * pieces' ends (one more than its pieces) [tilts], changing smoothly between ([k] all along by default).
 */
data class KrasnikovTube(
	val curve: List<Cubic>,
	val k: Double,
	val radius: Double,
	val tilts: List<Double> = List(curve.size + 1) { k },
) {
	private val samples by lazy { samples(curve, { SPINE_TOLERANCE }) }

	/** Its centre line as points, finely ([SPINE_TOLERANCE] off the curve at most). */
	val spine: List<Vector3dc> by lazy { samples.map { it.first } }

	/** Its tilt at each of [spine]'s points. */
	val spineTilts: List<Double> by lazy { samples.map { along(tilts, it.second) } }

	/** Its distance from [position] (to the nearest point of the spine). */
	fun distance(position: Vector3dc): Double = polylineDistance(spine, position)

	fun source() = KrasnikovKind.of(this)

	companion object {
		/** How far (blocks) [spine] strays from the curve at most. */
		const val SPINE_TOLERANCE = 0.02

		/** A tube along straight pieces through [points]. */
		fun through(points: List<Vector3dc>, k: Double, radius: Double) = KrasnikovTube(Cubic.polyline(points), k, radius)
	}
}

/** Krasnikov tubes ([KrasnikovTube]): each a chain of Krasnikov segments, one union group. */
object KrasnikovKind : SourceKind<KrasnikovTube> {
	override val name = "Krasnikov tube"

	override fun instances(data: KrasnikovTube, frame: SourceFrame): List<SourceInstance> {
		val group = frame.group()
		val tilts = data.spineTilts
		return segments(data.spine, data.radius, frame) { k -> doubleArrayOf(tilts[k], tilts[k + 1]) }.map { (start, parameters) -> SourceInstance(KrasnikovSegment, start, parameters, group) }
	}

	// Of order (1 − k) / radius within a wall's reach of it, nothing past.
	override fun strengthAt(data: KrasnikovTube, position: Vector3dc) = if (data.distance(position) < 1.5 * data.radius) (1.0 - data.k) / data.radius else 0.0
	override fun centre(data: KrasnikovTube) = data.spine[data.spine.size / 2]
	override fun contains(data: KrasnikovTube, position: Vector3dc) = data.distance(position) < data.radius
	override fun region(data: KrasnikovTube) = spineBox(data.spine, data.radius)
	override fun outline(data: KrasnikovTube) = listOf(SourceOutline.Tube(data.spine, data.radius, 1, 0xff60c0))
}
