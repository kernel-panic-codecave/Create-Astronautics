package net.kernelpanicsoft.relativity.physics.field

import net.kernelpanicsoft.relativity.physics.field.FieldType.Companion.X
import net.kernelpanicsoft.relativity.physics.field.FieldType.Companion.Y
import net.kernelpanicsoft.relativity.physics.field.FieldType.Companion.Z
import space.kscience.kmath.expressions.MST
import space.kscience.kmath.expressions.MstExtendedField
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

// The built-in kinds of field source besides the Kerr hole (KerrHole), each its metric as KMath expressions. Vectors
// are lists of three expressions; the helpers below are their arithmetic.

private typealias V = List<MST>

private val M = MstExtendedField

@OptIn(ExperimentalContracts::class)
private inline fun <reified R> mst(function: MstExtendedField.() -> R): R {
	contract {
		callsInPlace(function, InvocationKind.EXACTLY_ONCE)
	}
	return with(M) { function() }
}

private fun vec(p: FieldParameter): V = p.symbols
private val POSITION: V = listOf(X, Y, Z)
private fun dot(a: V, b: V): MST = with(M) { a[0] * b[0] + a[1] * b[1] + a[2] * b[2] }
private fun scale(a: V, s: MST): V = with(M) { a.map { it * s } }
private fun plus(a: V, b: V): V = with(M) { listOf(a[0] + b[0], a[1] + b[1], a[2] + b[2]) }
private fun minus(a: V, b: V): V = with(M) { listOf(a[0] - b[0], a[1] - b[1], a[2] - b[2]) }
private fun tanh(x: MST): MST = MST.Unary("tanh", x)
private fun clamp01(x: MST): MST = MST.Unary("clamp01", x)
private fun num(v: Double): MST = M.number(v)

/** δg^ij from a symmetric product a ⊗ a scaled by [s] (xx, xy, xz, yy, yz, zz). */
private fun outer(a: V, s: MST): List<MST> = mst { listOf(0 to 0, 0 to 1, 0 to 2, 1 to 1, 1 to 2, 2 to 2).map { (i, j) -> s * a[i] * a[j] } }

/** A wall's profile on a distance d from the middle: 1 well inside [radius], 0 well outside, [sigma] its sharpness. */
private fun wall(d: MST, radius: MST, sigma: MST): MST = mst {
	(tanh(sigma * (d + radius)) - tanh(sigma * (d - radius))) / (num(2.0) * tanh(sigma * radius))
}

/**
 * A weak-field mass [mass] (of either sign) softened by [softening]: Φ = −m / √(r² + ε²), δg^tt = 2Φ, δg^ij = 2Φ δ^ij.
 * Light bends twice as Newton says; a negative mass pushes away. (physics-core's PointMass.)
 */
object WeakMass : FieldType {
	override val id = "relativity:weak_mass"
	val mass = FieldParameter("m")
	val softening = FieldParameter("softening")
	override val parameters = listOf(mass, softening)
	override val metric: InverseMetric = mst {
		val e = softening.scalar
		val phi = -mass.scalar / sqrt(dot(POSITION, POSITION) + e * e)
		val two = num(2.0) * phi
		InverseMetric(two, listOf(num(0.0), num(0.0), num(0.0)), listOf(two, num(0.0), num(0.0), two, num(0.0), two))
	}
}

/**
 * One mouth of a Morris–Thorne wormhole: throat [throat] b, redshift [redshift] μ (it pulls like a mass μ):
 * δg^tt = 1 − e^{2μ/r}, δg^ij = −b² x_i x_j / r⁴ (the radial stretch 1 / (1 − b²/r²) inverted), outside the throat.
 * What reaches the throat goes through to the twin (a portal: carried across by the game). (MorrisThorneMouth.)
 */
object WormholeMouth : FieldType {
	override val id = "relativity:wormhole_mouth"
	override val winding = true
	val throat = FieldParameter("b")
	val redshift = FieldParameter("mu")
	override val parameters = listOf(throat, redshift)
	/**
	 * Light into the throat (a little outside it, where it crawls) goes through to the twin: here, it's ended (the
	 * mouth's portal shows what's beyond).
	 */
	override val capture: MST = mst { sqrt(dot(POSITION, POSITION)) - num(1.05) * throat.scalar }

	override val metric: InverseMetric = mst {
		val r2 = dot(POSITION, POSITION)
		val r = sqrt(r2)
		val b = throat.scalar
		InverseMetric(
			tt = num(1.0) - exp(num(2.0) * redshift.scalar / r),
			ti = listOf(num(0.0), num(0.0), num(0.0)),
			ij = outer(POSITION, -(b * b) / (r2 * r2)),
		)
	}
}

/**
 * A tube's segment geometry, shared by the warp tube and the Krasnikov tube: from its start (the source's anchor) along
 * [span] (start to end), the distance ρ to the segment (a capsule), how far along it (u, 0 to 1), and the spine's
 * direction there, turning to the neighbours' across each joint's plane over a wall's thickness (as the walls rise): its
 * previous segment's direction [before] across the start joint's plane (normal [startNormal]), the next one's [after]
 * across the end joint's (normal [endNormal]). A segment with no neighbour has that one's direction its own and a zero
 * normal. (physics-core's WarpTube.frame.)
 */
private class Segment(span: V, before: V, after: V, startNormal: V, endNormal: V, sigma: MST) {
	val u: MST
	val rho: MST
	val direction: V

	init {
		mst {
			u = clamp01(dot(POSITION, span) / dot(span, span))
			val off = minus(POSITION, scale(span, u))
			rho = sqrt(dot(off, off))
			val own = scale(span, num(1.0) / sqrt(dot(span, span)))
			// (The previous direction behind the start joint's plane, this one between, the next past the end joint's:
			// before (1 − wStart) + own (wStart − wEnd) + after wEnd. With no neighbour its direction is this one's, and
			// the blend leaves this one as it is.)
			val wStart = num(0.5) * (num(1.0) + tanh(sigma * dot(POSITION, startNormal)))
			val wEnd = num(0.5) * (num(1.0) + tanh(sigma * dot(minus(POSITION, span), endNormal)))
			val t = plus(plus(scale(before, num(1.0) - wStart), scale(own, wStart - wEnd)), scale(after, wEnd))
			direction = scale(t, num(1.0) / sqrt(dot(t, t)))
		}
	}
}

/** A tube segment's parameters (its span, neighbours' directions, joint normals, radius, sharpness). */
private object TubeParameters {
	val span = FieldParameter("span", 3)
	val before = FieldParameter("before", 3)
	val after = FieldParameter("after", 3)
	val startNormal = FieldParameter("startNormal", 3)
	val endNormal = FieldParameter("endNormal", 3)
	val radius = FieldParameter("radius")
	val sigma = FieldParameter("sigma")
	val all = listOf(span, before, after, startNormal, endNormal, radius, sigma)

	fun segment() = Segment(vec(span), vec(before), vec(after), vec(startNormal), vec(endNormal), sigma.scalar)
	fun profile(segment: Segment) = wall(segment.rho, radius.scalar, sigma.scalar)
}

/**
 * One segment of an Alcubierre warp tube (a bubble stretched along a polyline: a train's track), pushing at coordinate
 * speed [speed] along the spine's direction t̂: F = f(ρ) t̂, δg^ti = −v F^i, δg^ij = −v² F^i F^j. A tube's segments join
 * as a union (the strongest where they overlap: one smooth tube). (physics-core's WarpTube.)
 */
object WarpTubeSegment : FieldType {
	override val id = "relativity:warp_tube"
	val speed = FieldParameter("v")
	override val parameters = TubeParameters.all + speed
	override val combine = Combine.UNION
	private val segment = TubeParameters.segment()
	private val profile = TubeParameters.profile(segment)
	override val weight: MST = profile
	override val metric: InverseMetric = mst {
		val v = speed.scalar
		val push = scale(segment.direction, profile)
		InverseMetric(num(0.0), scale(push, -v), outer(push, -(v * v)))
	}
}

/**
 * One segment of a Krasnikov tube: static, its light cones tipped toward t̂, k 1 outside and from [tiltStart] at its
 * start to [tiltEnd] at its end inside (each in (0, 1]: no time travel), blended by the wall: k = 1 − (1 − k_in) f.
 * Along t̂: δg^tt = 1 − 4k / (1 + k)², δg^ts = −2 (1 − k) / (1 + k)², δg^ss = 4 / (1 + k)² − 1. Segments join as a
 * union. (physics-core's KrasnikovTube.)
 */
object KrasnikovSegment : FieldType {
	override val id = "relativity:krasnikov_tube"
	val tiltStart = FieldParameter("kStart")
	val tiltEnd = FieldParameter("kEnd")
	override val parameters = TubeParameters.all + listOf(tiltStart, tiltEnd)
	override val combine = Combine.UNION
	private val segment = TubeParameters.segment()
	private val profile = TubeParameters.profile(segment)
	override val weight: MST = profile
	override val metric: InverseMetric = mst {
		val inside = tiltStart.scalar + (tiltEnd.scalar - tiltStart.scalar) * segment.u
		val k = num(1.0) - (num(1.0) - inside) * profile
		val q = num(1.0) / ((num(1.0) + k) * (num(1.0) + k))
		val t = segment.direction
		InverseMetric(
			tt = num(1.0) - num(4.0) * k * q,
			ti = scale(t, -(num(2.0) * (num(1.0) - k) * q)),
			ij = outer(t, num(4.0) * q - num(1.0)),
		)
	}
}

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
	override val id = "relativity:warp_bubble"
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
	override val id = "relativity:compact_warp_bubble"
	val inner = FieldParameter("inner")
	override val parameters = BubbleParameters.all + inner
	override val metric: InverseMetric = mst {
		val t = clamp01((num(1.0) - BubbleParameters.radius()) / (num(1.0) - inner.scalar))
		BubbleParameters.metric(t * t * t * (t * (num(6.0) * t - num(15.0)) + num(10.0)))
	}
}

/**
 * A Kerr black hole in Kerr–Schild form, its spin along any axis: δg^μν = −h l^μ l^ν with l^μ = (−1, l), written with
 * the spin vector a (blocks) directly, so no frame is needed and spin 0 is Schwarzschild exactly:
 * w = |x|² − a², r² = ½ w + √(¼ w² + (a·x)²), h = 2 M r³ / (r⁴ + (a·x)²),
 * l = (r² x − r (a × x) + (a·x) a) / (r (r² + a²)). (Spin along z: l = ((r x + a y), (r y − a x)) / (r² + a²), z / r,
 * physics-core's Kerr.) Captures inside its outer horizon, r < M + √(M² − a²).
 */
object KerrHole : FieldType {
	override val id = "relativity:kerr_hole"
	override val winding = true

	/** M (blocks: half its Schwarzschild radius). */
	val mass = FieldParameter("m")

	/** Its spin vector a (blocks, |a| ≤ M), along its axis. */
	val spin = FieldParameter("a", 3)

	override val parameters = listOf(mass, spin)

	private class Parts(val r: MST, val r2: MST, val ax: MST)

	private fun MstExtendedField.parts(): Parts {
		val (ax_, ay_, az_) = spin.symbols
		val a2 = ax_ * ax_ + ay_ * ay_ + az_ * az_
		val ax = ax_ * X + ay_ * Y + az_ * Z
		val w = X * X + Y * Y + Z * Z - a2
		val r2 = number(0.5) * w + sqrt(number(0.25) * w * w + ax * ax)
		return Parts(sqrt(r2), r2, ax)
	}

	override val metric: InverseMetric = mst {
		val (ax_, ay_, az_) = spin.symbols
		val m = mass.scalar
		val p = parts()
		val a2 = ax_ * ax_ + ay_ * ay_ + az_ * az_
		val h = number(2) * m * p.r * p.r2 / (p.r2 * p.r2 + p.ax * p.ax)
		// a × x
		val cx = ay_ * Z - az_ * Y
		val cy = az_ * X - ax_ * Z
		val cz = ax_ * Y - ay_ * X
		val d = p.r * (p.r2 + a2)
		val l = listOf(
			(p.r2 * X - p.r * cx + p.ax * ax_) / d,
			(p.r2 * Y - p.r * cy + p.ax * ay_) / d,
			(p.r2 * Z - p.r * cz + p.ax * az_) / d,
		)
		// δg^tt = −h (l^t)² = −h; δg^ti = −h l^t l^i = h l^i; δg^ij = −h l^i l^j.
		InverseMetric(
			tt = -h,
			ti = l.map { h * it },
			ij = listOf(0 to 0, 0 to 1, 0 to 2, 1 to 1, 1 to 2, 2 to 2).map { (i, j) -> -(h * l[i] * l[j]) },
		)
	}

	/** Inside its innermost (prograde) photon orbit, r_ph = 2M (1 + cos(⅔ acos(−|a| / M))): heading in, lost. */
	override val doomed: MST = mst {
		val (ax_, ay_, az_) = spin.symbols
		val m = mass.scalar
		val spinLength = sqrt(ax_ * ax_ + ay_ * ay_ + az_ * az_)
		parts().r - number(2.0) * m * (number(1.0) + cos(number(2.0 / 3.0) * MST.Unary("acos", -spinLength / m)))
	}

	override val capture: MST = mst {
		val (ax_, ay_, az_) = spin.symbols
		val m = mass.scalar
		val a2 = ax_ * ax_ + ay_ * ay_ + az_ * az_
		parts().r - (m + sqrt(m * m - a2))
	}
}
