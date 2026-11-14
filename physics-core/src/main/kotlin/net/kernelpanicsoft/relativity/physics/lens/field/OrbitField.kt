package net.kernelpanicsoft.relativity.physics.lens.field

import kotlin.math.sqrt

/**
 * The lens's model of light through several sources, followed finely (the reference [FieldLens] is measured against):
 * the superposed orbit field. Each hole bends light as its own photon orbit does (Cartesian form of u'' + u = 3/2 r_s u^2:
 * -3/2 r_s h^2 x / r^5, h = |x × v|), exact for a hole alone; each mass weakly, twice its Newtonian pull across the light
 * (Plummer-softened: over a whole line 4 m b / (b^2 + s^2), as [MassModule]); added. Positions and directions are
 * coordinates (a hole's Schwarzschild ones).
 */
class OrbitField(val holes: List<HoleModule>, val masses: List<MassModule>) {
	companion object {
		/**
		 * Frame dragging's strength in [acceleration]: fitted against Kerr (SpinFieldTest, spin 0.9 M, equatorial light
		 * from 6 r_s out: -1.22). With it the deflection's off Kerr by under a pixel from 20 r_s out, a few at 10, ~20 at
		 * 6 (without: 5, 25, 100); closer the one-sided (prograde/retrograde) part is wrong and errors run to hundreds.
		 */
		@JvmStatic
		var DRAG_COUPLING = -1.22

		/** The coupling's near-field terms: c0 + c1 (r_s / r) + c2 (r_s / r)², c0 [DRAG_COUPLING] (SpinFieldTest.profile). */
		@JvmStatic
		var DRAG_NEAR1 = 0.0

		@JvmStatic
		var DRAG_NEAR2 = 0.0

		/**
		 * Near a spinning hole, its pull centred off its centre, by -DISPLACE (s x e), s its spin (a, blocks) and e the
		 * viewer's direction to it: a Kerr hole's shadow is a Schwarzschild one moved sideways. The shift fades out by
		 * f = 1 / (1 + (r / (FADE_RADIUS r_s))^FADE_POWER), frame dragging taking over (scaled by 1 - f).
		 * SpinFieldTest.displaced. 0: none.
		 */
		@JvmStatic
		var DISPLACE = 0.0

		@JvmStatic
		var FADE_RADIUS = 3.0

		@JvmStatic
		var FADE_POWER = 4.0
	}

	/** Where the light starts (the camera), for [DISPLACE]: null, none. */
	var viewer: V3? = null

	/**
	 * Whether a spinning hole bends light exactly ([kerrAcceleration]: Kerr's light paths in Kerr–Schild coordinates),
	 * rather than by the frame-dragging and displacement fits. At spin 0 the two are the same.
	 */
	var exactKerr = true

	/**
	 * Light's acceleration d²x/dλ² (λ affine) at [d] from a hole of mass [m], spin [a] along +z (blocks), heading [v]:
	 * exact Kerr, in Kerr–Schild coordinates (g = η + h l l, l = (1, l⃗) null). With ẋ = (ṫ, v) and w = l·ẋ, ṫ from
	 * the null condition, then the geodesic equations: G = ṗ − (v·∇h) l⃗ w − h w (v·∇) l⃗ (ṗ_i = ½ ∂_i h w² + h w ∂_i l⃗·v),
	 * B = (v·∇h) w + v·(v·∇) l⃗, and a = G − h l⃗ (B + l⃗·G). At a = 0 Kerr–Schild's space is Schwarzschild's, and this is
	 * −3 m |d × v|² d / r⁵ exactly. Inside the horizon, where no light heads the way [v] does, zero.
	 */
	fun kerrAcceleration(d: V3, v: V3, m: Double, a: Double): V3 {
		val px = net.kernelpanicsoft.relativity.physics.math.Dual3.x(d.x)
		val py = net.kernelpanicsoft.relativity.physics.math.Dual3.y(d.y)
		val pz = net.kernelpanicsoft.relativity.physics.math.Dual3.z(d.z)
		val a2 = a * a
		val w0 = px * px + py * py + pz * pz - a2
		val r2 = w0 * 0.5 + (w0 * w0 * 0.25 + pz * pz * a2).sqrt()
		val r = r2.sqrt()
		val denom = r2 + a2
		val h = r * r2 * (2.0 * m) / (r2 * r2 + pz * pz * a2)
		val l = arrayOf((r * px + py * a) / denom, (r * py - px * a) / denom, pz / r)
		val vs = doubleArrayOf(v.x, v.y, v.z)
		val lv = DoubleArray(3) { l[it].v }
		val q = lv[0] * vs[0] + lv[1] * vs[1] + lv[2] * vs[2]
		val speed2 = v dot v
		val hv = h.v
		val disc = hv * q * q + (1.0 - hv) * speed2
		if (disc < 0.0) return V3.ZERO
		val sq = sqrt(disc)
		if (sq - hv * q <= 1e-300) return V3.ZERO
		val tdot = (hv * q * q + speed2) / (sq - hv * q)
		val w = tdot + q
		// Gradients: ∇h, and the Jacobian J[k][j] = ∂_k l_j.
		val gh = doubleArrayOf(h.dx, h.dy, h.dz)
		val jac = Array(3) { k -> DoubleArray(3) { j -> l[j].d(k) } }
		val vgh = gh[0] * vs[0] + gh[1] * vs[1] + gh[2] * vs[2]
		// (v·∇) l_i = Σ_k v_k ∂_k l_i
		val vgl = DoubleArray(3) { i -> (0..2).sumOf { k -> vs[k] * jac[k][i] } }
		val g = DoubleArray(3) { i ->
			val pdot = 0.5 * gh[i] * w * w + hv * w * (0..2).sumOf { j -> jac[i][j] * vs[j] }
			pdot - vgh * lv[i] * w - hv * w * vgl[i]
		}
		val b = vgh * w + (0..2).sumOf { j -> vs[j] * vgl[j] }
		val wdot = b + (0..2).sumOf { lv[it] * g[it] }
		return V3(g[0] - hv * lv[0] * wdot, g[1] - hv * lv[1] * wdot, g[2] - hv * lv[2] * wdot)
	}

	/** A hole's own frame: its spin along +z. The basis (e1, e2, e3) for spin [s], e3 its axis. */
	private fun spinBasis(s: V3): Array<V3> {
		val e3 = s.normalized()
		val helper = if (kotlin.math.abs(e3.z) < 0.9) V3(0.0, 0.0, 1.0) else V3(1.0, 0.0, 0.0)
		val e1 = (helper cross e3).normalized()
		return arrayOf(e1, e3 cross e1, e3)
	}

	/** The Kerr–Schild spheroidal radius of [d] from a hole with spin [s] (blocks; axis its direction). */
	fun spheroidalRadius(d: V3, s: V3): Double {
		val a = s.length
		if (a == 0.0) return d.length
		val z = d dot s.normalized()
		val w = (d dot d) - a * a
		return sqrt(0.5 * w + sqrt(0.25 * w * w + a * a * z * z))
	}

	constructor(modules: List<LensModule>) : this(modules.filterIsInstance<HoleModule>(), modules.filterIsInstance<MassModule>())

	/** Where the light is (x) heading (v, any length): its acceleration. */
	fun acceleration(x: V3, v: V3): V3 {
		var a = V3.ZERO
		for (h in holes) {
			var d = x - h.centre
			if (exactKerr && h.spin != V3.ZERO) {
				val basis = spinBasis(h.spin)
				val local = kerrAcceleration(V3(d dot basis[0], d dot basis[1], d dot basis[2]), V3(v dot basis[0], v dot basis[1], v dot basis[2]), 0.5 * h.rs, h.spin.length)
				a += basis[0] * local.x + basis[1] * local.y + basis[2] * local.z
				continue
			}
			var fade = 0.0
			val eye = viewer
			if (DISPLACE != 0.0 && h.spin != V3.ZERO && eye != null) {
				val e = (h.centre - eye).normalized()
				val q = sqrt(d dot d) / (FADE_RADIUS * h.rs)
				fade = 1.0 / (1.0 + Math.pow(q, FADE_POWER))
				d = d + (h.spin cross e) * (DISPLACE * fade)
			}
			val r2 = d dot d
			val hv = d cross v
			a += d * (-1.5 * h.rs * (hv dot hv) / (r2 * r2 * sqrt(r2)))
			// Frame dragging (weak field, first order in the spin): light pushed sideways as by a magnetic field, v × B,
			// B the curl of the gravitomagnetic potential 2 J × x / r^3 (J = M a), a dipole: 2 (3 (J.x^) x^ - J) / r^3.
			if (h.spin != V3.ZERO) {
				val r = sqrt(r2)
				val n = d * (1.0 / r)
				val j = h.spin * (0.5 * h.rs)
				val b = (n * (3.0 * (j dot n)) - j) * (2.0 / (r2 * r))
				val q = h.rs / r
				a += (v cross b) * ((DRAG_COUPLING + DRAG_NEAR1 * q + DRAG_NEAR2 * q * q) * (1.0 - fade))
			}
		}
		if (masses.isNotEmpty()) {
			val speed2 = v dot v
			val u = v * (1.0 / sqrt(speed2))
			for (m in masses) {
				val d = x - m.centre
				val across = d - u * (d dot u)
				val q = (d dot d) + m.softening * m.softening
				a += across * (-2.0 * m.mass * speed2 / (q * sqrt(q)))
			}
		}
		return a
	}

	/** Light followed: where it ends heading (null if a hole captures it), and its path's points as it went. */
	class Traced(val escape: V3?, val points: List<V3>)

	/**
	 * Light leaving [from] along coordinate direction [direction], followed (RK4, steps [tolerance] of the distance to
	 * the nearest source, at most [maxStep]) until a hole captures it or it's [reach] past every source heading away.
	 * [record]: keep its path's points (every [recordEvery] blocks or so).
	 */
	fun trace(from: V3, direction: V3, tolerance: Double = 0.002, maxStep: Double = 0.5, reach: Double = 1e5, record: Boolean = false, recordEvery: Double = 0.2): Traced {
		var x = from
		var v = direction.normalized()
		val points = ArrayList<V3>()
		if (record) points += x
		var sinceRecord = 0.0
		val centres = holes.map { it.centre } + masses.map { it.centre }
		while (true) {
			var nearest = Double.MAX_VALUE
			var away = true
			for (h in holes) {
				val d = x - h.centre
				// (A spinning one's horizon at its spheroidal r₊ = m + sqrt(m² − a²).)
				val m = 0.5 * h.rs
				val spin = h.spin.length.coerceAtMost(m)
				val horizon = if (exactKerr && spin > 0.0) m + sqrt(m * m - spin * spin) else h.rs
				val r = if (exactKerr && spin > 0.0) spheroidalRadius(d, h.spin) else d.length
				if (r <= horizon) return Traced(null, points)
				nearest = minOf(nearest, r - horizon)
			}
			for (c in centres) {
				val d = x - c
				nearest = minOf(nearest, d.length)
				if (d.length < reach || (d dot v) <= 0.0) away = false
			}
			if (away || centres.isEmpty() || (x - from).length > 2.0 * reach) return Traced(v.normalized(), points.also { if (record) it += x })
			val step = minOf(tolerance * nearest.coerceAtLeast(1e-3), maxStep * maxOf(1.0, nearest / 50.0))
			// RK4 on (x, v).
			val a1 = acceleration(x, v)
			val x2 = x + v * (0.5 * step); val v2 = v + a1 * (0.5 * step)
			val a2 = acceleration(x2, v2)
			val x3 = x + v2 * (0.5 * step); val v3 = v + a2 * (0.5 * step)
			val a3 = acceleration(x3, v3)
			val x4 = x + v3 * step; val v4 = v + a3 * step
			val a4 = acceleration(x4, v4)
			x += (v + v2 * 2.0 + v3 * 2.0 + v4) * (step / 6.0)
			v += (a1 + a2 * 2.0 + a3 * 2.0 + a4) * (step / 6.0)
			if (record) {
				sinceRecord += step
				if (sinceRecord >= recordEvery) { points += x; sinceRecord = 0.0 }
			}
		}
	}
}
