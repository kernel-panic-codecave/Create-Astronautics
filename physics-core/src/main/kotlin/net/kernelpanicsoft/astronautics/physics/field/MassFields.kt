package net.kernelpanicsoft.astronautics.physics.field

import net.kernelpanicsoft.astronautics.physics.field.FieldType.Companion.X
import net.kernelpanicsoft.astronautics.physics.field.FieldType.Companion.Y
import net.kernelpanicsoft.astronautics.physics.field.FieldType.Companion.Z
import space.kscience.kmath.expressions.MST
import space.kscience.kmath.expressions.MstExtendedField

/**
 * A weak-field mass [mass] (of either sign) softened by [softening]: Φ = −m / √(r² + ε²), δg^tt = 2Φ, δg^ij = 2Φ δ^ij.
 * Light bends twice as Newton says; a negative mass pushes away. (physics-core's PointMass.)
 */
object WeakMass : FieldType {
	override val id = "astronautics:weak_mass"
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
 * A Kerr black hole in Kerr–Schild form, its spin along any axis: δg^μν = −h l^μ l^ν with l^μ = (−1, l), written with
 * the spin vector a (blocks) directly, so no frame is needed and spin 0 is Schwarzschild exactly:
 * w = |x|² − a², r² = ½ w + √(¼ w² + (a·x)²), h = 2 M r³ / (r⁴ + (a·x)²),
 * l = (r² x − r (a × x) + (a·x) a) / (r (r² + a²)). (Spin along z: l = ((r x + a y), (r y − a x)) / (r² + a²), z / r,
 * physics-core's Kerr.) Captures inside its outer horizon, r < M + √(M² − a²).
 */
object KerrHole : FieldType {
	override val id = "astronautics:kerr_hole"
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
