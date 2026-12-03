package net.kernelpanicsoft.astronautics.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Light round a Kerr hole, exactly, in closed form (Gralla & Lupsasca 2020, "Null geodesics of the Kerr exterior"):
 * lengths in M, spin a (|a| < 1), Boyer–Lindquist (r, θ, φ), the spin along θ = 0. Light seen by a camera at (r, θ)
 * (zero angular momentum: [seen]) is followed back from it in Mino time s (dr/ds = ±√R(r), dθ/ds = ±√Θ(θ)): where its
 * radial potential's roots fall says whether it turns outside the horizon and escapes, or falls in ([Path.escapes]);
 * r(s) and cos θ(s) are Jacobi elliptic functions ([Path.r], [Path.cosTheta]); φ(s) the integral of its potential along
 * them ([Path.phi]). Where it crosses the equator (the disk's plane) are cos θ's zeros ([Path.crossings]).
 */
object KerrLight {
	/**
	 * Light seen by a camera at rest with respect to the hole's rotation (a zero-angular-momentum observer) at [r], [theta],
	 * along the unit direction ([dr], [dtheta], [dphi]) in its own frame (toward increasing r, θ, φ): its constants
	 * λ = L/E and η (Carter's), and which way it goes back from the camera.
	 */
	fun seen(a: Double, r: Double, theta: Double, dr: Double, dtheta: Double, dphi: Double): Ray {
		val c = cos(theta)
		val s = sin(theta)
		val sigma = r * r + a * a * c * c
		val delta = r * r - 2.0 * r + a * a
		val big = (r * r + a * a).let { it * it } - a * a * delta * s * s
		val omega = 2.0 * a * r / big
		val alpha = sqrt(sigma * delta / big)
		// The light arriving moves along −d: p_φ = −d_φ sin θ √(A/Σ), p_θ = −d_θ √Σ; E = α + ω L.
		val l = -dphi * s * sqrt(big / sigma)
		val e = alpha + omega * l
		val lambda = l / e
		val ptheta = -dtheta * sqrt(sigma) / e
		val eta = ptheta * ptheta - a * a * c * c + lambda * lambda * c * c / (s * s)
		return Ray(a, lambda, eta, r, c, dr > 0.0, if (dtheta >= 0.0) 1.0 else -1.0)
	}

	/**
	 * Light's constants and where it's seen from: spin [a], [lambda], [eta]; the camera's radius [r0] and cos θ [u0];
	 * whether it goes back [outward] from there, and θ's way back ([sigma] +1: θ growing).
	 */
	data class Ray(val a: Double, val lambda: Double, val eta: Double, val r0: Double, val u0: Double, val outward: Boolean, val sigma: Double)

	/** The outer horizon, 1 + √(1 − a²). */
	fun horizon(a: Double): Double = 1.0 + sqrt(1.0 - a * a)

	/** A complex number, for the radial roots. */
	data class C(val re: Double, val im: Double = 0.0) {
		operator fun plus(o: C) = C(re + o.re, im + o.im)
		operator fun minus(o: C) = C(re - o.re, im - o.im)
		operator fun times(o: C) = C(re * o.re - im * o.im, re * o.im + im * o.re)
		operator fun times(k: Double) = C(re * k, im * k)
		operator fun div(o: C): C {
			val d = o.re * o.re + o.im * o.im
			return C((re * o.re + im * o.im) / d, (im * o.re - re * o.im) / d)
		}
		operator fun unaryMinus() = C(-re, -im)
		val abs: Double get() = hypot(re, im)

		fun sqrt(): C {
			val m = abs
			val x = sqrt(0.5 * (m + re))
			val y = sqrt(0.5 * (m - re)).let { if (im < 0.0) -it else it }
			return C(x, y)
		}

		/** The principal cube root (a real one for a real, either sign). */
		fun cbrt(): C {
			if (abs(im) < 1e-300) return C(cbrt(re))
			val m = cbrt(abs)
			val t = atan2(im, re) / 3.0
			return C(m * cos(t), m * sin(t))
		}
	}

	/**
	 * The radial potential's roots r₁..r₄ (R(r) = r⁴ + (a² − η − λ²) r² + 2(η + (λ − a)²) r − a²η), by its resolvent cubic
	 * (Gralla & Lupsasca's eq. 95): r₁, r₂ = −z ∓ √(−A/2 − z² + B/4z), r₃, r₄ = z ∓ √(−A/2 − z² − B/4z).
	 */
	fun roots(a: Double, lambda: Double, eta: Double): Array<C> {
		val bigA = a * a - eta - lambda * lambda
		val bigB = 2.0 * (eta + (lambda - a) * (lambda - a))
		val bigC = -a * a * eta
		val p = -bigA * bigA / 12.0 - bigC
		val q = -bigA / 3.0 * ((bigA / 6.0) * (bigA / 6.0) - bigC) - bigB * bigB / 8.0
		val disc = C((p / 3.0) * (p / 3.0) * (p / 3.0) + (q / 2.0) * (q / 2.0)).sqrt()
		val wp = (C(-q / 2.0) + disc).cbrt()
		val wm = (C(-q / 2.0) - disc).cbrt()
		val z = sqrt(((wp + wm) * 0.5).re - bigA / 6.0).coerceAtLeast(1e-12)
		val inner1 = C(-bigA / 2.0 - z * z + bigB / (4.0 * z)).sqrt()
		val inner2 = C(-bigA / 2.0 - z * z - bigB / (4.0 * z)).sqrt()
		return arrayOf(C(-z) - inner1, C(-z) + inner1, C(z) - inner2, C(z) + inner2)
	}

	/** Light's way back from the camera. */
	class Path(val ray: Ray) {
		val a = ray.a
		private val lambda = ray.lambda
		private val eta = ray.eta
		val roots = roots(a, lambda, eta)
		private val horizon = horizon(a)

		/** Whether all four roots are real (then I(r) below holds from r₄ out, whether r₄'s outside the horizon or in). */
		private val real4: Boolean = roots.all { abs(it.im) < 1e-9 * maxOf(1.0, abs(it.re)) }

		/** Whether it turns outside the horizon (four real roots, r₄ there): from far off, back out to far off. */
		private val turns: Boolean = real4 && roots[3].re > horizon

		/** Whether it escapes to far off (going back from the camera): heading out, or turning before the horizon. */
		val escapes: Boolean = ray.outward || turns

		// Four real roots: I(r) = ∫ from r₄ to r of dr/√R = 2/√(r₃₁r₄₂) F(asin √(r₃₁(r − r₄) / (r₄₁(r − r₃))) | k).
		private val r1 = roots[0].re
		private val r2 = roots[1].re
		private val r3 = roots[2].re
		private val r4 = roots[3].re
		private val k2 = if (real4) (r3 - r2) * (r4 - r1) / ((r3 - r1) * (r4 - r2)) else 0.0
		private val scale2 = if (real4) 2.0 / sqrt((r3 - r1) * (r4 - r2)) else 0.0

		private fun i2(r: Double): Double {
			if (r.isInfinite()) return scale2 * Elliptic.f(asin(sqrt((r3 - r1) / (r4 - r1)).coerceAtMost(1.0)), k2)
			val x = sqrt(((r3 - r1) * (r - r4) / ((r4 - r1) * (r - r3))).coerceIn(0.0, 1.0))
			return scale2 * Elliptic.f(asin(x), k2)
		}

		private fun r2Of(i: Double): Double {
			val sn = Elliptic.sn(i / scale2, k2)
			val s2 = sn * sn
			return (r4 * (r3 - r1) - r3 * (r4 - r1) * s2) / ((r3 - r1) - (r4 - r1) * s2)
		}

		// Two real roots and a complex pair (falling in): I(r) = 1/√(AB) F(acos((A(r − r₁) − B(r − r₂)) / (A(r − r₁) + B(r − r₂))) | k),
		// from r₂; A = |r₃ − r₂|, B = |r₃ − r₁|, k = ((A + B)² − r₂₁²) / 4AB.
		private val pair = !real4 && abs(roots[0].im) < 1e-9 * maxOf(1.0, abs(roots[0].re)) && abs(roots[1].im) < 1e-9 * maxOf(1.0, abs(roots[1].re))
		private val ca = if (pair) (roots[2] - roots[1]).abs else 0.0
		private val cb = if (pair) (roots[2] - roots[0]).abs else 0.0
		private val k3 = if (pair) (((ca + cb) * (ca + cb) - (r2 - r1) * (r2 - r1)) / (4.0 * ca * cb)).coerceIn(0.0, 1.0) else 0.0

		private fun i3(r: Double): Double {
			val x = (if (r.isInfinite()) (ca - cb) / (ca + cb) else (ca * (r - r1) - cb * (r - r2)) / (ca * (r - r1) + cb * (r - r2))).coerceIn(-1.0, 1.0)
			return Elliptic.f(acos(x), k3) / sqrt(ca * cb)
		}

		private fun r3Of(i: Double): Double {
			val cn = Elliptic.cn(i * sqrt(ca * cb), k3)
			return ((cb * r2 - ca * r1) + (cb * r2 + ca * r1) * cn) / ((cb - ca) + (cb + ca) * cn)
		}

		/** Whether it goes back out to far off with no turn (heading out) and neither closed form holds (η < 0). */
		private val bare = ray.outward && !real4 && !pair

		/** Whether it neither turns nor meets a real root (all four complex): r runs one way, from the camera, throughout. */
		private val complex4 = !real4 && !pair

		// Then in v = 1/r: ds = dv/√Q(v), Q = v⁴R(1/v) = 1 + A v² + B v³ + C v⁴, never 0 (R has no real root).
		private val qa = a * a - eta - lambda * lambda
		private val qb = 2.0 * (eta + (lambda - a) * (lambda - a))
		private val qc = -a * a * eta

		private fun q(v: Double) = 1.0 + v * v * (qa + v * (qb + v * qc))

		/** ∫ g(1/v) dv/√Q from [v0] to [v1] (by Gauss–Legendre, [pieces] of 5 points: smooth throughout). */
		private fun inV(v0: Double, v1: Double, pieces: Int, g: (Double) -> Double): Double {
			var sum = 0.0
			val h = (v1 - v0) / pieces
			for (p in 0 until pieces) for (n in NODES.indices) {
				val v = v0 + h * (p + 0.5 + 0.5 * NODES[n])
				sum += WEIGHTS[n] * g(v) / sqrt(q(v))
			}
			return sum * 0.5 * h
		}

		/** Where it ends, in v: 0 far off (heading out), the horizon's (falling in). */
		private val vEnd = if (ray.outward) 0.0 else 1.0 / horizon

		/** v at [s] along (all four complex): S(v) = s by Newton's method. */
		private fun v4(s: Double): Double {
			val v0 = 1.0 / ray.r0
			var v = v0 + (vEnd - v0) * (s / length).coerceIn(0.0, 1.0)
			repeat(6) {
				val at = abs(inV(v0, v, 4) { 1.0 })
				v = (v - sign(vEnd - v0) * (at - s) * sqrt(q(v))).coerceIn(minOf(v0, vEnd), maxOf(v0, vEnd))
			}
			return v
		}

		/** How long (Mino time) it's followed back: to far off, or till it reaches the horizon (falling in). */
		val length: Double = when {
			real4 && ray.outward -> i2(Double.POSITIVE_INFINITY) - i2(ray.r0)
			turns -> i2(Double.POSITIVE_INFINITY) + i2(ray.r0)
			real4 -> i2(ray.r0) - i2(horizon)
			pair && ray.outward -> i3(Double.POSITIVE_INFINITY) - i3(ray.r0)
			pair -> i3(ray.r0) - i3(horizon)
			else -> abs(inV(1.0 / ray.r0, vEnd, 16) { 1.0 })
		}

		/** Its radius [s] (Mino time) back from the camera. */
		fun r(s: Double): Double = when {
			real4 && ray.outward -> r2Of(i2(ray.r0) + s)
			turns -> r2Of(abs(i2(ray.r0) - s))
			real4 -> r2Of(i2(ray.r0) - s)
			pair && ray.outward -> r3Of(i3(ray.r0) + s)
			pair -> r3Of(i3(ray.r0) - s)
			else -> 1.0 / v4(s)
		}

		/**
		 * ∫ g(r) ds over I from [i0] to [i1] (0 ≤ i0 ≤ i1), taken in the amplitude x of I = c F(x | k): ds = c dx/√(1 − k sin²x),
		 * r a rational function of sin x (four real roots) or cos x (two), so nothing elliptic is needed along the way.
		 */
		private fun inX(i0: Double, i1: Double, pieces: Int, g: (Double) -> Double): Double {
			if (i1 <= i0) return 0.0
			val c = if (real4) scale2 else 1.0 / sqrt(ca * cb)
			val k = if (real4) k2 else k3
			val x0 = Elliptic.am(i0 / c, k)
			val x1 = Elliptic.am(i1 / c, k)
			var sum = 0.0
			val h = (x1 - x0) / pieces
			for (p in 0 until pieces) for (n in NODES.indices) {
				val x = x0 + h * (p + 0.5 + 0.5 * NODES[n])
				val sx = sin(x)
				val r = if (real4) {
					val s2 = sx * sx
					(r4 * (r3 - r1) - r3 * (r4 - r1) * s2) / ((r3 - r1) - (r4 - r1) * s2)
				} else {
					val cx = cos(x)
					((cb * r2 - ca * r1) + (cb * r2 + ca * r1) * cx) / ((cb - ca) + (cb + ca) * cx)
				}
				sum += WEIGHTS[n] * g(r) * c / sqrt(1.0 - k * sx * sx)
			}
			return sum * 0.5 * h
		}

		/** ∫ g(r) ds from the camera to [s] along. */
		private fun radial(s: Double, pieces: Int, g: (Double) -> Double): Double {
			if (complex4) {
				// (s grows whichever way v goes: taken from the smaller v to the larger.)
				val v0 = 1.0 / ray.r0
				val v1 = 1.0 / r(s)
				return inV(minOf(v0, v1), maxOf(v0, v1), pieces) { v -> g(1.0 / v) }
			}
			val i0 = if (real4) i2(ray.r0) else i3(ray.r0)
			return when {
				ray.outward -> inX(i0, i0 + s, pieces, g)
				// (Turning: in to r₄, I down to 0, and out again.)
				turns && s > i0 -> inX(0.0, i0, pieces, g) + inX(0.0, s - i0, pieces, g)
				else -> inX(i0 - s, i0, pieces, g)
			}
		}

		/**
		 * The radial part of φ for light falling in, from the camera down to [end]: ∫ a(2r − aλ)/(Δ√R) dr. By the horizon
		 * it runs up as 1/(r − r₊), so it's taken in t = ln(r − r₊), dr = (r − r₊) dt: smooth all the way (falling light
		 * has no turn, √R stays clear of 0).
		 */
		private fun falling(end: Double, pieces: Int): Double {
			val inner = 1.0 - sqrt(1.0 - a * a)
			val t0 = ln(maxOf(end - horizon, 1e-12))
			val t1 = ln(ray.r0 - horizon)
			return gauss(t0, t1, pieces) { t ->
				val d = exp(t)
				val r = horizon + d
				val big = r * r * r * r + qa * r * r + qb * r + qc
				a * (2.0 * r - a * lambda) / ((r - inner) * sqrt(maxOf(big, 1e-300)))
			}
		}

		// The angular motion, in u = cos θ: (du/ds)² = a²(u₊ − u²)(u² − u₋), u₊u₋ = −η/a², u₊ + u₋ = 2Δθ,
		// Δθ = (1 − (η + λ²)/a²)/2 (each root taken without cancelling). η > 0: u between ±√u₊, through the equator;
		// η < 0 (only by the axis): u² between u₋ and u₊, both > 0, on one side of it.
		private val etaSafe = if (abs(eta) < 1e-12) 1e-12 else eta
		private val dtheta = 0.5 * (1.0 - (etaSafe + lambda * lambda) / (a * a))
		private val root = sqrt(dtheta * dtheta + etaSafe / (a * a))
		private val up = if (dtheta >= 0.0) dtheta + root else -etaSafe / (a * a) / (dtheta - root)
		private val um = if (dtheta >= 0.0) -etaSafe / (a * a) / (dtheta + root) else dtheta - root
		private val vortical = etaSafe < 0.0

		/**
		 * 1 − u₊, exactly: the quartic a²(u² − u₊)(u² − u₋) is λ² at u = 1, so a²(1 − u₊)(1 − u₋) = λ². By the axis u₊ is all
		 * but 1, and the subtraction would leave rounding.
		 */
		private val gap = lambda * lambda / (a * a * (1.0 - um))

		// η > 0: u = −σ√u₊ sn(w s − σF₀ | m), m = u₊/u₋ (< 0), w = √(−u₋a²), F₀ = F(asin(u₀/√u₊) | m).
		// η < 0: u = h√u₊ dn(w s + v₀ | m), m = 1 − u₋/u₊, w = |a|√u₊, h u₀'s sign, v₀ = σh F(asin √((1 − u₀²/u₊)/m) | m).
		private val m = if (vortical) 1.0 - um / up else up / um
		private val w = if (vortical) abs(a) * sqrt(up) else sqrt(-um * a * a)
		private val h = if (ray.u0 >= 0.0) 1.0 else -1.0
		private val fo = if (vortical) ray.sigma * h * Elliptic.f(asin(sqrt(((1.0 - ray.u0 * ray.u0 / up) / m).coerceIn(0.0, 1.0))), m)
		else Elliptic.f(asin((ray.u0 / sqrt(up)).coerceIn(-1.0, 1.0)), m)

		/** Its cos θ [s] back from the camera. */
		fun cosTheta(s: Double): Double = if (vortical) h * sqrt(up) * Elliptic.scd(w * s + fo, m)[2]
		else -ray.sigma * sqrt(up) * Elliptic.sn(w * s - ray.sigma * fo, m)

		/** The Mino times (back from the camera, within [length]) at which it crosses the equator, in turn: cos θ's zeros. */
		fun crossings(most: Int = 4): List<Double> {
			if (vortical) return emptyList()
			val period = 2.0 * Elliptic.k(m)
			val out = ArrayList<Double>()
			// (Zeros at w s = σF₀ + 2Kj: the first with s > 0.)
			var j = kotlin.math.floor(-ray.sigma * fo / period).toInt() + 1
			while (out.size < most) {
				val s = (ray.sigma * fo + period * j) / w
				j++
				if (s <= 1e-12) continue
				if (s >= length) break
				out += s
			}
			return out
		}

		/**
		 * Its φ [s] back from the camera (from the camera's φ, 0): −∫ (a(r² + a² − aλ)/Δ − a + λ/sin²θ) ds over the way.
		 * The angular part in closed form, Π: η > 0, ∫ λ/(1 − u²) ds = (λ/w) Π(u₊; am ψ | m), ψ = w s − σF₀, exact through
		 * passes by the pole (where φ jumps by π); η < 0, 1 − u² = (1 − u₊)(1 − n sn²), n = −u₊m/(1 − u₊), so
		 * (λ/(w(1 − u₊))) Π(n; am v | m). The radial part, smooth, by Gauss–Legendre ([radial], [pieces] of 5 points).
		 */
		fun phi(s: Double, pieces: Int = 8): Double {
			if (s <= 0.0) return 0.0
			val angular = when {
				vortical && gap < 1e-18 -> {
					// (Through the axis itself (λ → 0, u₊ → 1): φ jumps by π each time it's passed, where dn = 1, v a multiple of 2K.)
					val period = 2.0 * Elliptic.k(m)
					PI * maxOf(0.0, kotlin.math.floor((w * s + fo) / period) - kotlin.math.floor(fo / period))
				}
				vortical -> {
					// (A quarter period on, v′ = v + K: dn v = √(1 − m)/dn v′, so 1/(1 − u²) = 1 + (u₋/(1 − u₋))/(1 − N sn²v′),
					// N = m/(1 − u₋), 1 − N = u₋ gap/(u₊(1 − u₋)). Taken at v, Π's n = −u₊m/gap runs off to −∞ by the axis, and
					// Π is then what's left of two near-equal terms.)
					val shifted = fo + Elliptic.k(m)
					val n = m / (1.0 - um)
					val nGap = um * gap / (up * (1.0 - um))
					lambda * s + lambda / w * um / (1.0 - um) *
						(Elliptic.pi(n, Elliptic.am(w * s + shifted, m), m, nGap) - Elliptic.pi(n, Elliptic.am(shifted, m), m, nGap))
				}
				gap < 1e-18 -> {
					// (Through the axis itself (λ → 0): φ jumps by π each time it's passed, at ψ an odd multiple of K. Which
					// way doesn't matter: ±π are the same turn.)
					val psi0 = -ray.sigma * fo
					val k = Elliptic.k(m)
					val first = kotlin.math.floor((psi0 / k - 1.0) / 2.0) + 1.0
					val last = kotlin.math.floor(((w * s + psi0) / k - 1.0) / 2.0)
					PI * maxOf(0.0, last - first + 1.0)
				}
				else -> {
					val psi0 = -ray.sigma * fo
					lambda / w * (Elliptic.pi(up, Elliptic.am(w * s + psi0, m), m, gap) - Elliptic.pi(up, Elliptic.am(psi0, m), m, gap))
				}
			}
			val radial = if (!ray.outward && !turns) falling(r(s), pieces)
			else radial(s, pieces) { r -> a * (r * r + a * a - a * lambda) / (r * r - 2.0 * r + a * a) - a }
			return -(angular + radial)
		}
	}

	/** ∫ from [x0] to [x1] of [f], Gauss–Legendre: [pieces] of 5 points. */
	private inline fun gauss(x0: Double, x1: Double, pieces: Int, f: (Double) -> Double): Double {
		val h = (x1 - x0) / pieces
		var sum = 0.0
		for (p in 0 until pieces) {
			val mid = x0 + (p + 0.5) * h
			for (q in NODES.indices) sum += WEIGHTS[q] * f(mid + 0.5 * h * NODES[q])
		}
		return sum * 0.5 * h
	}

	private val NODES = doubleArrayOf(-0.9061798459386640, -0.5384693101056831, 0.0, 0.5384693101056831, 0.9061798459386640)
	private val WEIGHTS = doubleArrayOf(0.2369268850561891, 0.4786286704993665, 0.5688888888888889, 0.4786286704993665, 0.2369268850561891)
}

/** Elliptic integrals and functions (parameter m = k²): Carlson's R_F, F and K, and Jacobi's sn, cn, dn by the AGM. */
object Elliptic {
	/** Carlson's R_F(x, y, z) (x, y, z ≥ 0, at most one 0), by duplication. */
	fun rf(x0: Double, y0: Double, z0: Double): Double {
		var x = x0
		var y = y0
		var z = z0
		repeat(40) {
			val l = sqrt(x * y) + sqrt(y * z) + sqrt(z * x)
			x = 0.25 * (x + l)
			y = 0.25 * (y + l)
			z = 0.25 * (z + l)
			val mu = (x + y + z) / 3.0
			if (maxOf(abs(1.0 - x / mu), abs(1.0 - y / mu), abs(1.0 - z / mu)) < 1e-6) {
				val dx = 1.0 - x / mu
				val dy = 1.0 - y / mu
				val dz = 1.0 - z / mu
				val e2 = dx * dy - dz * dz
				val e3 = dx * dy * dz
				return (1.0 - e2 / 10.0 + e3 / 14.0 + e2 * e2 / 24.0 - 3.0 * e2 * e3 / 44.0) / sqrt(mu)
			}
		}
		return 1.0 / sqrt((x + y + z) / 3.0)
	}

	/** K(m), the complete integral of the first kind (m < 1). */
	fun k(m: Double): Double = rf(0.0, 1.0 - m, 1.0)

	/** F(φ | m), the incomplete integral of the first kind, any real φ (m < 1). */
	fun f(phi: Double, m: Double): Double {
		// (Past ±π/2 by K's periods.)
		val n = kotlin.math.round(phi / PI)
		val rest = phi - n * PI
		val s = sin(rest)
		val c = cos(rest)
		return s * rf(c * c, 1.0 - m * s * s, 1.0) + 2.0 * n * k(m)
	}

	/** sn, cn, dn of [u] at parameter [m] (m < 1; negative by the imaginary modulus transformation). */
	fun scd(u: Double, m: Double): DoubleArray {
		if (m < 0.0) {
			// sn(u|m) = sd(v|μ)/√(1 − m), cn(u|m) = cd(v|μ), dn(u|m) = nd(v|μ); v = u√(1 − m), μ = −m/(1 − m).
			val mu = -m / (1.0 - m)
			val v = u * sqrt(1.0 - m)
			val (s, c, d) = scd(v, mu).let { Triple(it[0], it[1], it[2]) }
			return doubleArrayOf(s / (sqrt(1.0 - m) * d), c / d, 1.0 / d)
		}
		if (m < 1e-12) return doubleArrayOf(sin(u), cos(u), 1.0)
		// The AGM, then back down (Abramowitz & Stegun 16.4).
		val a = DoubleArray(16)
		val c = DoubleArray(16)
		a[0] = 1.0
		var b = sqrt(1.0 - m)
		c[0] = sqrt(m)
		var n = 0
		while (n < 15 && abs(c[n]) > 1e-15) {
			a[n + 1] = 0.5 * (a[n] + b)
			c[n + 1] = 0.5 * (a[n] - b)
			b = sqrt(a[n] * b)
			n++
		}
		var phi = (1 shl n) * a[n] * u
		for (j in n downTo 1) {
			phi = 0.5 * (phi + asin((c[j] / a[j] * sin(phi)).coerceIn(-1.0, 1.0)))
		}
		val sn = sin(phi)
		val cn = cos(phi)
		// (dn as √(1 − m sn²), always positive for real u: the AGM's cn / cos(φ₁ − φ₀) is 0/0 at the quarter period.)
		return doubleArrayOf(sn, cn, sqrt((1.0 - m * sn * sn).coerceAtLeast(0.0)))
	}

	/** Carlson's R_C(x, y) (y > 0). */
	fun rc(x0: Double, y0: Double): Double {
		var x = x0
		var y = y0
		repeat(40) {
			val l = 2.0 * sqrt(x * y) + y
			x = 0.25 * (x + l)
			y = 0.25 * (y + l)
			val mu = (x + 2.0 * y) / 3.0
			val sd = (y - mu) / mu
			if (abs(sd) < 1e-6) return (1.0 + sd * sd * (0.3 + sd * (1.0 / 7.0 + sd * (0.375 + sd * 9.0 / 22.0)))) / sqrt(mu)
		}
		return 1.0 / sqrt((x + 2.0 * y) / 3.0)
	}

	/** Carlson's R_J(x, y, z, p) (x, y, z ≥ 0, at most one 0; p > 0), by duplication. */
	fun rj(x0: Double, y0: Double, z0: Double, p0: Double): Double {
		var x = x0
		var y = y0
		var z = z0
		var p = p0
		var sum = 0.0
		var factor = 1.0
		repeat(40) {
			val sx = sqrt(x)
			val sy = sqrt(y)
			val sz = sqrt(z)
			val l = sx * sy + sy * sz + sz * sx
			val alpha = (p * (sx + sy + sz) + sx * sy * sz).let { it * it }
			val beta = p * (p + l) * (p + l)
			sum += factor * rc(alpha, beta)
			factor *= 0.25
			x = 0.25 * (x + l)
			y = 0.25 * (y + l)
			z = 0.25 * (z + l)
			p = 0.25 * (p + l)
			val mu = 0.2 * (x + y + z + 2.0 * p)
			val dx = (mu - x) / mu
			val dy = (mu - y) / mu
			val dz = (mu - z) / mu
			val dp = (mu - p) / mu
			if (maxOf(abs(dx), abs(dy), abs(dz), abs(dp)) < 1e-5) {
				val ea = dx * (dy + dz) + dy * dz
				val eb = dx * dy * dz
				val ec = dp * dp
				val ed = ea - 3.0 * ec
				val ee = eb + 2.0 * dp * (ea - ec)
				val series = 1.0 + ed * (-3.0 / 14.0 + 9.0 / 88.0 * ed - 4.5 / 26.0 * ee) + eb * (1.0 / 6.0 + dp * (-9.0 / 22.0 + dp * 3.0 / 26.0)) +
					dp * ea * (1.0 / 3.0 - dp * 3.0 / 22.0) - dp * ec / 3.0
				return 3.0 * sum + factor * series / (mu * sqrt(mu))
			}
		}
		return 3.0 * sum
	}

	/**
	 * Π(n; φ | m), the incomplete integral of the third kind (n < 1), any real φ (past ±π/2 by its periods); [gap], 1 − n
	 * given exactly, for n by 1 (1 − n sin²φ is then cos²φ + gap sin²φ, not a subtraction).
	 */
	fun pi(n: Double, phi: Double, m: Double, gap: Double = 1.0 - n): Double {
		val j = kotlin.math.round(phi / PI)
		val rest = phi - j * PI
		val s = sin(rest)
		val c = cos(rest)
		val part = s * rf(c * c, 1.0 - m * s * s, 1.0) + n / 3.0 * s * s * s * rj(c * c, 1.0 - m * s * s, 1.0, (c * c + gap * s * s).coerceAtLeast(1e-300))
		val complete = if (j == 0.0) 0.0 else rf(0.0, 1.0 - m, 1.0) + n / 3.0 * rj(0.0, 1.0 - m, 1.0, gap.coerceAtLeast(1e-300))
		return part + 2.0 * j * complete
	}

	/** am(u | m), Jacobi's amplitude, continuous in u (π more each 2K). */
	fun am(u: Double, m: Double): Double {
		val k2 = 2.0 * k(m)
		val j = kotlin.math.floor((u + 0.5 * k2) / k2)
		val rest = u - j * k2
		return j * PI + asin(sn(rest, m).coerceIn(-1.0, 1.0))
	}

	fun sn(u: Double, m: Double): Double = scd(u, m)[0]
	fun cn(u: Double, m: Double): Double = scd(u, m)[1]
}
