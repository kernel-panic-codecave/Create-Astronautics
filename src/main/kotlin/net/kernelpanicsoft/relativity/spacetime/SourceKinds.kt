package net.kernelpanicsoft.relativity.spacetime

import net.kernelpanicsoft.relativity.physics.field.CompactWarpBubble
import net.kernelpanicsoft.relativity.physics.field.KerrHole
import net.kernelpanicsoft.relativity.physics.field.KrasnikovSegment
import net.kernelpanicsoft.relativity.physics.field.SourceInstance
import net.kernelpanicsoft.relativity.physics.field.WarpTubeSegment
import net.kernelpanicsoft.relativity.physics.field.WeakMass
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import net.kernelpanicsoft.relativity.physics.field.WarpBubble as WarpBubbleField
import net.kernelpanicsoft.relativity.physics.field.WormholeMouth as WormholeMouthField

// The mod's own kinds of field source (RelativitySourceKinds registers them), and what each describes its sources by.

private fun box(centre: Vector3dc, reach: Double): AABB =
	Vec3(centre.x(), centre.y(), centre.z()).let { AABB(it, it).inflate(reach) }

private fun spineBox(spine: List<Vector3dc>, radius: Double): AABB =
	AABB(spine.minOf { it.x() }, spine.minOf { it.y() }, spine.minOf { it.z() }, spine.maxOf { it.x() }, spine.maxOf { it.y() }, spine.maxOf { it.z() })
		.inflate(2.0 * radius)

/** [position]'s distance from the polyline [spine] (its nearest point). */
fun polylineDistance(spine: List<Vector3dc>, position: Vector3dc): Double {
	var best = Double.MAX_VALUE
	for (k in 0 until spine.size - 1) {
		val a = spine[k]
		val d = Vector3d(spine[k + 1]).sub(a)
		val l2 = d.lengthSquared()
		val u = if (l2 > 0) (Vector3d(position).sub(a).dot(d) / l2).coerceIn(0.0, 1.0) else 0.0
		best = minOf(best, Vector3d(a).fma(u, d).distance(position))
	}
	return best
}

/**
 * A polyline tube's segments: each its start (placed) and its parameters (span, the previous and next directions, its
 * start and end joints' plane normals, radius, sharpness 8 / radius, then [extra]'s for segment k). A segment of no
 * length is left out.
 */
private fun segments(spine: List<Vector3dc>, radius: Double, frame: SourceFrame, extra: (Int) -> DoubleArray): List<Pair<DoubleArray, DoubleArray>> {
	val kept = (0 until spine.size - 1).filter { Vector3d(spine[it + 1]).sub(spine[it]).lengthSquared() > 1e-12 }
	fun direction(k: Int) = Vector3d(spine[k + 1]).sub(spine[k]).normalize()
	return kept.mapIndexed { i, k ->
		val own = direction(k)
		val before = if (i > 0) direction(kept[i - 1]) else own
		val after = if (i < kept.size - 1) direction(kept[i + 1]) else own
		val startNormal = if (i > 0) Vector3d(before).add(own).normalize() else Vector3d()
		val endNormal = if (i < kept.size - 1) Vector3d(own).add(after).normalize() else Vector3d()
		val parameters = frame.turn(Vector3d(spine[k + 1]).sub(spine[k])) + frame.turn(before) + frame.turn(after) + frame.turn(startNormal) +
			frame.turn(endNormal) + doubleArrayOf(radius, 8.0 / radius) + extra(k)
		frame.place(spine[k]) to parameters
	}
}

/** Black holes ([BlackHole]): each a Kerr hole. */
object BlackHoleKind : SourceKind<BlackHole> {
	override val name = "black hole"

	override fun instances(data: BlackHole, frame: SourceFrame) = listOf(SourceInstance(KerrHole, frame.place(Vector3d(data.x, data.y, data.z)),
		doubleArrayOf(data.mass) + frame.turn(Vector3d(0.0, data.spin * data.mass, 0.0))))

	override fun strengthAt(data: BlackHole, position: Vector3dc) =
		data.mass / maxOf(position.distanceSquared(data.x, data.y, data.z), data.schwarzschildRadius * data.schwarzschildRadius)

	/** Deep inside the horizon ([BlackHole.SINGULARITY_CUTOFF] r_s), where the connection diverges toward the singularity. */
	override fun excludes(data: BlackHole, position: Vector3dc) = position.distance(data.x, data.y, data.z) < BlackHole.SINGULARITY_CUTOFF * data.schwarzschildRadius

	override fun centre(data: BlackHole): Vector3dc = Vector3d(data.x, data.y, data.z)
	override fun contains(data: BlackHole, position: Vector3dc) = position.distance(data.x, data.y, data.z) < maxOf(1.5 * data.schwarzschildRadius, 0.75)
	override fun region(data: BlackHole) = box(centre(data), max(8.0 * data.schwarzschildRadius, 6.0))
	override fun outline(data: BlackHole) = listOf(SourceOutline.Hole(data))
}

/**
 * A weak-field mass of [mass] (geometric, blocks: `M = G m / c²`) at [center], either sign: negative pushes matter and
 * light away. [softening] keeps it finite inside the body (blocks).
 */
data class Mass(val center: Vector3dc, val mass: Double, val softening: Double = 1.0) {
	fun source() = MassKind.of(this)
}

/** Weak masses ([Mass]). */
object MassKind : SourceKind<Mass> {
	override val name = "mass"
	override fun instances(data: Mass, frame: SourceFrame) = listOf(SourceInstance(WeakMass, frame.place(data.center), doubleArrayOf(data.mass, data.softening)))
	override fun strengthAt(data: Mass, position: Vector3dc) = abs(data.mass) / (data.center.distanceSquared(position) + data.softening * data.softening)
	override fun centre(data: Mass) = data.center
	override fun contains(data: Mass, position: Vector3dc) = position.distance(data.center) < maxOf(data.softening, 0.75)
	override fun region(data: Mass) = box(data.center, max(6.0 * data.softening, 6.0))
	override fun outline(data: Mass) = listOf(SourceOutline.Sphere(data.center, maxOf(data.softening, 0.25), 0xffa040, cross = true))
}

/**
 * One mouth of a Morris–Thorne wormhole at [center]: its throat a sphere of [throat] blocks, its redshift [redshift]
 * (blocks: it pulls like a mass of that much and slows clocks near it). Whatever reaches the throat heading in comes out
 * of its [twin] mouth (Wormholes), at the same place round it, heading out; the twin in [twinLevel] (null: this level).
 */
data class WormholeMouth(
	val center: Vector3dc, val throat: Double, val redshift: Double, val twin: Vector3dc,
	val twinLevel: ResourceKey<Level>? = null,
) {
	fun source() = WormholeMouthKind.of(this)
}

/** Wormhole mouths ([WormholeMouth]). */
object WormholeMouthKind : SourceKind<WormholeMouth> {
	override val name = "wormhole mouth"
	override fun instances(data: WormholeMouth, frame: SourceFrame) = listOf(SourceInstance(WormholeMouthField, frame.place(data.center), doubleArrayOf(data.throat, data.redshift)))

	// (Its pull, as a mass's: the redshift's; and its shape's bend of light and paths, about the throat's area / r².)
	override fun strengthAt(data: WormholeMouth, position: Vector3dc): Double {
		val r2 = maxOf(data.center.distanceSquared(position), data.throat * data.throat)
		return (abs(data.redshift) + data.throat) / r2
	}

	// (Its field never evaluated at or inside the throat: what reaches it has gone through.)
	override fun excludes(data: WormholeMouth, position: Vector3dc) = data.center.distance(position) <= data.throat
	override fun centre(data: WormholeMouth) = data.center
	override fun contains(data: WormholeMouth, position: Vector3dc) = position.distance(data.center) < 1.05 * data.throat
	override fun region(data: WormholeMouth) = box(data.center, max(6.0 * data.throat, 6.0))
	override fun outline(data: WormholeMouth) = listOf(SourceOutline.Sphere(data.center, data.throat, 0x40ffb0))
}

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
			else SourceInstance(WarpBubbleField, frame.place(data.center), axes + n + doubleArrayOf(data.speed, 8.0), velocity = velocity),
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
