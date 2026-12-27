package net.kernelpanicsoft.astronautics.space

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A globe's map as six square faces, a cube's blown up into a ball ([SIZE] texels a side, evenly by angle), so its texels
 * are all but as big everywhere: none pinched at a pole, as rows of latitude are. Its ways out along the planet's own axes
 * (y north; longitude as GlobeChart has it).
 */
object GlobeFaces {
	/** A face's texels a side. */
	const val SIZE = 160
	const val FACES = 6

	/** The way out ([out], a unit vector) of [face] at ([p], [q]): −1 to 1 across it either way (a little past, on beyond its edge). */
	fun out(face: Int, p: Double, q: Double, out: DoubleArray) {
		val a = face shr 1
		val u = tan(p * PI / 4.0)
		val v = tan(q * PI / 4.0)
		val by = 1.0 / sqrt(1.0 + u * u + v * v)
		out[a] = if (face and 1 == 0) by else -by
		out[(a + 1) % 3] = u * by
		out[(a + 2) % 3] = v * by
	}

	/** Where [n] (a way out) is on the faces ([out]: across, and down) in texels; which face, returned. */
	fun on(n: DoubleArray, out: DoubleArray): Int {
		val a = if (abs(n[0]) >= abs(n[1]) && abs(n[0]) >= abs(n[2])) 0 else if (abs(n[1]) >= abs(n[2])) 1 else 2
		val by = abs(n[a])
		out[0] = (atan(n[(a + 1) % 3] / by) * 4.0 / PI + 1.0) * 0.5 * SIZE
		out[1] = (atan(n[(a + 2) % 3] / by) * 4.0 / PI + 1.0) * 0.5 * SIZE
		return a * 2 + if (n[a] >= 0.0) 0 else 1
	}

	/** Where across a face (−1 to 1) texel [i]'s middle is. */
	fun middle(i: Int): Double = (i + 0.5) / SIZE * 2.0 - 1.0
}
