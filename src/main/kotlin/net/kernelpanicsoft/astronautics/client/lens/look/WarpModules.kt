package net.kernelpanicsoft.astronautics.client.lens.look

import net.kernelpanicsoft.astronautics.CreateAstronautics
import net.kernelpanicsoft.astronautics.spacetime.KrasnikovKind
import net.kernelpanicsoft.astronautics.spacetime.SourceKind
import net.kernelpanicsoft.astronautics.spacetime.WALL_SHARPNESS
import net.kernelpanicsoft.astronautics.spacetime.KrasnikovTube
import net.kernelpanicsoft.astronautics.spacetime.WarpBubble
import net.kernelpanicsoft.astronautics.spacetime.WarpBubbleKind
import net.kernelpanicsoft.astronautics.spacetime.WarpTube
import net.kernelpanicsoft.astronautics.spacetime.WarpTubeKind
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import org.joml.Vector3dc

/**
 * A warp bubble (lens_modules/bubble.glsl): light through its field as the mod has it (its soft wall), its wall glowing
 * edge-on in the stylized look. Its record: centre, speed (times c), its three semi-axes each over its length squared
 * (a point's coordinates along them are its place in the unit sphere), the way it moves (unit), its flat inside's
 * radius (0: a tanh wall), its wall's sharpness.
 */
object BubbleModule : LensModule<WarpBubble>(WarpBubbleKind) {
	override val solver = CreateAstronautics.id("bubble")
	override val most = 8

	override fun pack(data: WarpBubble, context: LensContext, out: LensPacker): Shown? {
		val at = context.relative(data.center)
		if (at.length() > context.reach + data.reach) return null
		out.put(at).put(data.speed)
		for (axis in data.axes) {
			val l2 = axis.lengthSquared().coerceAtLeast(1e-9)
			out.put(axis.x() / l2).put(axis.y() / l2).put(axis.z() / l2)
		}
		out.put(Vector3d(data.direction).normalize())
		// (Its wall: its flat inside (compact; 0: a tanh wall), and its sharpness.)
		out.put(data.inner).put(WALL_SHARPNESS)
		return Shown(at.length())
	}
}

/**
 * A tube (lens_modules/tube.glsl): light through it exactly (its wall sharp), its walls glowing edge-on in its [tint]
 * (stylized). Its record: its tint, its radius, its strength (a warp tube's speed, signed; a Krasnikov tube's k), how
 * many points its spine has in reach, its [inside], its wall's sharpness, then them (from the camera), each with its
 * tilt.
 */
abstract class TubeModule<D : Any>(kind: SourceKind<D>, private val tint: Vec3) : LensModule<D>(kind) {
	override val solver = CreateAstronautics.id("tube")

	/** Most stretches of a tube drawn: those round its nearest. */
	private val STRETCHES = 64

	abstract fun spine(data: D): List<Vector3dc>

	abstract fun radius(data: D): Double

	abstract fun strength(data: D): Double

	/** Its spacetime inside (tube.glsl): 0 a warp tube's, 1 a Krasnikov tube's. */
	abstract val inside: Int

	/** Its tilt at each of [spine]'s points (a Krasnikov tube's k; 0 for none). */
	open fun tilts(data: D): List<Double>? = null

	override fun pack(data: D, context: LensContext, out: LensPacker): Shown? {
		val whole = spine(data).map { context.relative(it) }
		if (whole.size < 2) return null
		val reach = context.reach + radius(data)
		var nearest = Double.MAX_VALUE
		var nearestAt = 0
		for (k in 0 until whole.size - 1) {
			val d = segmentDistance(whole[k], whole[k + 1])
			if (d < nearest) { nearest = d; nearestAt = k }
		}
		if (nearest > reach) return null
		// (The [STRETCHES] stretches round the nearest: a long tube's far reaches are out of sight anyway.)
		val from = (nearestAt - STRETCHES / 2).coerceIn(0, maxOf(0, whole.size - 1 - STRETCHES))
		val to = minOf(whole.size, from + STRETCHES + 1)
		val spine = whole.subList(from, to)
		val tilts = tilts(data)
		// (Its wall's sharpness over its radius: the field's is WALL_SHARPNESS / radius, in blocks.)
		out.put(tint).put(radius(data)).put(strength(data)).put(spine.size).put(inside).put(WALL_SHARPNESS)
		for ((k, point) in spine.withIndex()) out.put(point).put(tilts?.getOrNull(from + k) ?: 0.0)
		return Shown(nearest)
	}
}

/** A warp tube: cyan. */
object WarpTubeModule : TubeModule<WarpTube>(WarpTubeKind, Vec3(0.35, 0.85, 1.0)) {
	override fun spine(data: WarpTube) = data.spine
	override fun radius(data: WarpTube) = data.radius
	override fun strength(data: WarpTube) = data.speed
	override val inside = 0
}

/** A Krasnikov tube: violet. */
object KrasnikovModule : TubeModule<KrasnikovTube>(KrasnikovKind, Vec3(0.7, 0.45, 1.0)) {
	override fun spine(data: KrasnikovTube) = data.spine
	override fun radius(data: KrasnikovTube) = data.radius
	override fun strength(data: KrasnikovTube) = data.k
	override val inside = 1
	override fun tilts(data: KrasnikovTube) = data.spineTilts
}

/** The segment [a]–[b]'s distance from the origin (the camera). */
internal fun segmentDistance(a: Vec3, b: Vec3): Double {
	val ab = b.subtract(a)
	val t = if (ab.lengthSqr() < 1e-12) 0.0 else (-a.dot(ab) / ab.lengthSqr()).coerceIn(0.0, 1.0)
	return a.add(ab.scale(t)).length()
}
