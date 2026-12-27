package net.kernelpanicsoft.astronautics.physics.field

import space.kscience.kmath.expressions.MST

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
	override val id = "astronautics:warp_tube"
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
	override val id = "astronautics:krasnikov_tube"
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
