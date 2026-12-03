package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.orbit.KerrOrbits
import net.kernelpanicsoft.astronautics.physics.shadow.KerrShadow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertTrue

class KerrLightTest {
	/** What the truth finds of a ray: whether it escapes, where it ends (θ, φ), and its equatorial crossings (r, φ). */
	private class Truth(val escapes: Boolean, val theta: Double, val phi: Double, val crossings: List<Pair<Double, DoubleArray>>)

	/**
	 * The truth, apart from every closed form: the Mino-time equations stepped (RK4) from the camera, r″ = R′/2,
	 * θ″ = Θ′/2, φ′ = −(its potential), till far off (r 10⁵) or the horizon.
	 */
	private fun truth(ray: KerrLight.Ray, step: Double = 2e-4, fine: Double = 0.001): Truth {
		val a = ray.a
		val l = ray.lambda
		val e = ray.eta
		fun big(r: Double) = r * r * r * r + (a * a - e - l * l) * r * r + 2.0 * (e + (l - a) * (l - a)) * r - a * a * e
		fun rAcc(r: Double) = 2.0 * r * r * r + (a * a - e - l * l) * r + (e + (l - a) * (l - a))
		fun theta(t: Double) = e + a * a * cos(t) * cos(t) - l * l * cos(t) * cos(t) / (sin(t) * sin(t))
		fun tAcc(t: Double) = -a * a * cos(t) * sin(t) + l * l * cos(t) / (sin(t) * sin(t) * sin(t))
		fun rate(r: Double, t: Double) = -(a * (r * r + a * a - a * l) / (r * r - 2.0 * r + a * a) - a + l / (sin(t) * sin(t)))
		val horizon = KerrLight.horizon(a)
		var r = ray.r0
		var t = acos(ray.u0)
		var vr = (if (ray.outward) 1.0 else -1.0) * sqrt(big(r).coerceAtLeast(0.0))
		var vt = ray.sigma * sqrt(theta(t).coerceAtLeast(0.0))
		var phi = 0.0
		val crossings = ArrayList<Pair<Double, DoubleArray>>()
		var steps = 0
		while (steps++ < 20_000_000) {
			// (Finer where φ runs fast: by the horizon, Δ small.)
			// (And by the axis, where λ²/sin²θ turns θ back on a scale of sin θ, each step moves it a small part of that;
			// with λ 0 (to rounding) there's nothing there, and it passes straight through.)
			val near = if (abs(l) < 1e-10) step else maxOf(fine * abs(sin(t)) / (abs(vt) + 1e-9), 1e-9)
			val h = minOf(step * minOf(1.0, 1.0 / r, (r * r - 2.0 * r + a * a) / (r * r)), near)
			val y = doubleArrayOf(r, vr, t, vt, phi)
			fun f(s: DoubleArray) = doubleArrayOf(s[1], rAcc(s[0]), s[3], tAcc(s[2]), rate(s[0], s[2]))
			val k1 = f(y)
			val k2 = f(DoubleArray(5) { y[it] + 0.5 * h * k1[it] })
			val k3 = f(DoubleArray(5) { y[it] + 0.5 * h * k2[it] })
			val k4 = f(DoubleArray(5) { y[it] + h * k3[it] })
			val next = DoubleArray(5) { y[it] + h / 6.0 * (k1[it] + 2 * k2[it] + 2 * k3[it] + k4[it]) }
			if (cos(t) * cos(next[2]) < 0.0) {
				val f0 = cos(t) / (cos(t) - cos(next[2]))
				// (Where, as a direction: past the pole θ goes on through 0 or π, the same as φ + π.)
				crossings += (r + (next[0] - r) * f0) to direction(t + (next[2] - t) * f0, phi + (next[4] - phi) * f0)
			}
			r = next[0]; vr = next[1]; t = next[2]; vt = next[3]; phi = next[4]
			if (r < horizon + 1e-6) return Truth(false, t, phi, crossings)
			if (r > 1e5) return Truth(true, t, phi, crossings)
		}
		error("not done")
	}

	private fun direction(theta: Double, phi: Double) = doubleArrayOf(sin(theta) * cos(phi), cos(theta), sin(theta) * sin(phi))

	private fun angle(x: DoubleArray, y: DoubleArray) = acos((x[0] * y[0] + x[1] * y[1] + x[2] * y[2]).coerceIn(-1.0, 1.0))

	@Test
	fun closedFormsMatchTheEquationsStepped() {
		var worstDirection = 0.0
		var worstRadius = 0.0
		var worstPhi = 0.0
		var mismatched = 0
		var rays = 0
		var vortical = 0
		var where = ""
		var whereRadius = ""
		var wherePhi = ""
		for (a in listOf(0.5, 0.9, 0.99, -0.8)) for (r0 in listOf(15.0, 50.0)) for (theta0 in listOf(1.4, PI / 3, 0.15)) {
			val edge = asin(6.0 / r0)
			// (Toward the hole, round its shadow's edge, and away from it: ψ past π/2.)
			for (psiScale in listOf(0.02 / edge, 0.1 / edge, 0.5, 0.85, 1.15, 1.6, 3.0, 2.0 / edge, 2.8 / edge, (PI - 0.03) / edge)) for (chi in 0 until 14) {
				val psi = edge * psiScale
				// (Twelve round the line of sight, and two all but in the plane through the spin axis: λ ~ 1e-3, light
				// passing the pole close by.)
				val x = if (chi < 12) chi * 2.0 * PI / 12 else if (chi == 12) 1e-3 else PI - 1e-3
				val ray = KerrLight.seen(a, r0, theta0, -cos(psi), sin(psi) * cos(x), sin(psi) * sin(x))
				val path = KerrLight.Path(ray)
				rays++
				if (ray.eta < 0.0) vortical++
				val crossings = path.crossings()
				val end = if (path.escapes) direction(acos(path.cosTheta(path.length).coerceIn(-1.0, 1.0)), path.phi(path.length)) else null
				/** How far off from [truth] it is: whether it escapes alike, its end's direction, its crossings' radius and φ. */
				fun misses(truth: Truth): DoubleArray {
					if (path.escapes != truth.escapes) return doubleArrayOf(1.0, 0.0, 0.0, 0.0)
					val d = if (end != null) angle(end, direction(truth.theta, truth.phi)) else 0.0
					var dr = 0.0
					var dphi = 0.0
					for ((k, s) in crossings.withIndex()) {
						val true0 = truth.crossings.getOrNull(k) ?: break
						// (Only where a disk can be, from its ISCO out: by the horizon φ's rate runs up without limit.)
						if (true0.first < KerrOrbits.isco(1.0, abs(a))) continue
						dr = maxOf(dr, abs(path.r(s) - true0.first) / true0.first)
						dphi = maxOf(dphi, angle(direction(PI / 2, path.phi(s)), true0.second))
					}
					return doubleArrayOf(0.0, d, dr, dphi)
				}
				var miss = misses(truth(ray))
				// (The truth refined where they differ: light passing close by the axis turns there on a scale of sin θ,
				// and a coarse step can miss it. What's still off at a tenth the step is the closed form's.)
				if (miss.any { it > 1e-4 }) miss = misses(truth(ray, 2e-4, 1e-4))
				val place = "a $a r $r0 θ $theta0 ψ× $psiScale χ $chi"
				if (miss[0] > 0.0) mismatched++
				if (miss[1] > worstDirection) { worstDirection = miss[1]; where = place }
				if (miss[2] > worstRadius) { worstRadius = miss[2]; whereRadius = place }
				if (miss[3] > worstPhi) { worstPhi = miss[3]; wherePhi = place }
			}
		}
		println("Kerr light: $rays rays ($vortical with η < 0), $mismatched escape mismatches; worst direction $worstDirection rad ($where), crossing radius $worstRadius ($whereRadius), crossing φ $worstPhi ($wherePhi)")
		assertTrue(mismatched == 0, "$mismatched rays escape in one and not the other")
		assertTrue(worstDirection < 1e-3, "directions off by $worstDirection at $where")
		assertTrue(worstRadius < 1e-3 && worstPhi < 1e-3, "crossings off: radius $worstRadius, φ $worstPhi")
	}

	/** The escape rule against Bardeen's shadow edge (KerrShadow), seen from far off: in it captured, out of it not. */
	@Test
	fun shadowMatchesBardeen() {
		var wrong = 0
		val notes = ArrayList<String>()
		for (a in listOf(0.5, 0.9, 0.99)) for (inclination in listOf(PI / 2, PI / 3)) {
			val radii = KerrShadow.radii(a, inclination, 32)
			for ((k, edge) in radii.withIndex()) {
				val angle = (k + 0.5) / 32 * 2.0 * PI
				for ((scale, escapes) in listOf(0.98 to false, 1.02 to true)) {
					val alpha = edge * scale * cos(angle)
					val beta = edge * scale * sin(angle)
					val lambda = -alpha * sin(inclination)
					val eta = beta * beta + (alpha * alpha - a * a) * cos(inclination) * cos(inclination)
					val ray = KerrLight.Ray(a, lambda, eta, 1e4, cos(inclination), false, if (beta >= 0.0) 1.0 else -1.0)
					if (KerrLight.Path(ray).escapes != escapes) { wrong++; if (notes.size < 6) notes += "a $a i $inclination bin $k ×$scale" }
				}
			}
		}
		assertTrue(wrong == 0, "$wrong rays on the wrong side of Bardeen's edge: $notes")
	}
}
