package net.kernelpanicsoft.astronautics.physics.field

import space.kscience.kmath.expressions.MST

/**
 * One mouth of a Morris–Thorne wormhole: throat [throat] b, redshift [redshift] μ (it pulls like a mass μ):
 * δg^tt = 1 − e^{2μ/r}, δg^ij = −b² x_i x_j / r⁴ (the radial stretch 1 / (1 − b²/r²) inverted), outside the throat.
 * What reaches the throat goes through to the twin (a portal: carried across by the game). (MorrisThorneMouth.)
 */
object WormholeMouth : FieldType {
	override val id = "astronautics:wormhole_mouth"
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
