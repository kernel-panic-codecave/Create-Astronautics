package net.kernelpanicsoft.astronautics.physics

import net.kernelpanicsoft.astronautics.physics.compile.FieldCompiler
import net.kernelpanicsoft.astronautics.physics.compile.FieldSet
import net.kernelpanicsoft.astronautics.physics.field.KrasnikovSegment
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import net.kernelpanicsoft.astronautics.physics.field.WarpBubble
import net.kernelpanicsoft.astronautics.physics.field.WarpTubeSegment
import net.kernelpanicsoft.astronautics.physics.integrate.LightPath
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Light through a warp bubble and warp and Krasnikov tubes, their walls as soft as the mod has them, as the lens
 * follows it (bubble.glsl, tube.glsl, lens_core's lensWarp*: straight outside and across the uniform inside, RK4
 * steps of about the wall's thickness through it), against the light integrator through the fields themselves (fine
 * steps, tight tolerances): followed back from a camera outside, which way it leaves, or that it's kept in.
 */
class WarpLightTest {
	private class V(val x: Double, val y: Double, val z: Double) {
		operator fun plus(o: V) = V(x + o.x, y + o.y, z + o.z)
		operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
		operator fun times(s: Double) = V(x * s, y * s, z * s)
		fun dot(o: V) = x * o.x + y * o.y + z * o.z
		fun len() = sqrt(dot(this))
		fun unit() = this * (1.0 / len())
		fun arr() = doubleArrayOf(x, y, z)
	}

	/** A warp's field as the lens has it: where in its wall a point is (s, and its gradient), which way it pushes there. */
	private interface Field {
		fun s(x: V): Pair<Double, V>
		val axis: V
		val scale: Double
		val kind: Int
		val strength: Double
		/** Where the line from [from] along [dir] first meets s = [r] (−1: never). */
		fun enters(from: V, dir: V, r: Double): Double
	}

	private class Ball(val radius: Double, override val axis: V, override val strength: Double) : Field {
		override fun s(x: V) = (x.len() / radius) to x.unit() * (1.0 / radius)
		override val scale = radius
		override val kind = 0
		override fun enters(from: V, dir: V, r: Double): Double {
			val b = from.dot(dir)
			val h = b * b - from.dot(from) + r * r * radius * radius
			return if (h <= 0.0) -1.0 else -b - sqrt(h)
		}
	}

	private class Stretch(val a: V, val b: V, val radius: Double, override val kind: Int, override val strength: Double) : Field {
		override val axis = (b - a).unit()
		override val scale = radius
		override fun s(x: V): Pair<Double, V> {
			val v = b - a
			val u = ((x - a).dot(v) / v.dot(v)).coerceIn(0.0, 1.0)
			val off = x - a - v * u
			return (off.len() / radius) to off.unit() * (1.0 / radius)
		}
		override fun enters(from: V, dir: V, r: Double): Double {
			// (Its side only: the rays here don't come near its ends.)
			val ba = b - a
			val oa = from - a
			val baba = ba.dot(ba)
			val bard = ba.dot(dir)
			val baoa = ba.dot(oa)
			val qa = baba - bard * bard
			val qb = baba * dir.dot(oa) - baoa * bard
			val qc = baba * oa.dot(oa) - baoa * baoa - r * r * radius * radius * baba
			val h = qb * qb - qa * qc
			return if (h < 0.0 || qa < 1e-9) -1.0 else (-qb - sqrt(h)) / qa
		}
	}

	private val sigma = 8.0

	/** lensWarpProfile (a tanh wall). */
	private fun profile(s: Double): Pair<Double, Double> {
		val a = tanh(sigma * (s + 1.0))
		val b = tanh(sigma * (s - 1.0))
		val norm = 2.0 * tanh(sigma)
		return (a - b) / norm to sigma * ((1.0 - a * a) - (1.0 - b * b)) / norm
	}

	/** lensWarpMetric: (g^tt, tau, c) and their rates in f. */
	private fun metric(kind: Int, f: Double, strength: Double): Pair<DoubleArray, DoubleArray> {
		if (kind == 1) {
			val k = 1.0 - (1.0 - strength) * f
			val q = 1.0 / ((1.0 + k) * (1.0 + k))
			val dq = -2.0 * q / (1.0 + k)
			val dk = -(1.0 - strength)
			return doubleArrayOf(-4.0 * k * q, 2.0 * (1.0 - k) * q, 4.0 * q - 1.0) to
				doubleArrayOf((-4.0 * q - 4.0 * k * dq) * dk, (-2.0 * q + 2.0 * (1.0 - k) * dq) * dk, 4.0 * dq * dk)
		}
		return doubleArrayOf(-1.0, strength * f, -strength * strength * f * f) to doubleArrayOf(0.0, strength, -2.0 * strength * strength * f)
	}

	/** bubble_flow / tube_flow: dx/dλ and dp/dλ. */
	private fun flow(field: Field, x: V, p: V): Pair<V, V> {
		val (s, grad) = field.s(x)
		val (f, rate) = profile(s)
		val (g, dg) = metric(field.kind, f, field.strength)
		val a = field.axis
		val ap = a.dot(p)
		val dHdf = dg[0] - 2.0 * dg[1] * ap + dg[2] * ap * ap
		return (a * (-2.0 * g[1]) + p * 2.0 + a * (2.0 * g[2] * ap)) to grad * (-dHdf * rate)
	}

	/** The lens's march: which way light seen from [eye] along [dir] leaves (followed back), or null if it's kept in. */
	private fun march(field: Field, eye: V, dir: V): V? {
		val band = doubleArrayOf(maxOf(1.0 - 4.0 / sigma, 0.0), 1.0 + 4.0 / sigma)
		val t = field.enters(eye, dir, band[1])
		if (t <= 0.0) return dir
		var x = eye + dir * t
		var p = dir
		val ds = field.scale * (band[1] - band[0]) / 8.0
		var i = 0
		var straight = 0
		while (i < 64 && straight < 100_000) {
			val s = field.s(x).first
			if (s >= band[1] && i > 0) return p.unit()
			if (s <= band[0]) {
				// (Straight across its uniform inside, as the lens's one jump: stepped finely here (its shape's exit isn't
				// this test's to find), not counted.)
				x += flow(field, x, p).first.unit() * (0.25 * ds)
				straight++
				continue
			}
			i++
			val (dx1, dp1) = flow(field, x, p)
			val h = ds / dx1.len()
			val (dx2, dp2) = flow(field, x + dx1 * (0.5 * h), p + dp1 * (0.5 * h))
			val (dx3, dp3) = flow(field, x + dx2 * (0.5 * h), p + dp2 * (0.5 * h))
			val (dx4, dp4) = flow(field, x + dx3 * h, p + dp3 * h)
			x += (dx1 + dx2 * 2.0 + dx3 * 2.0 + dx4) * (h / 6.0)
			p += (dp1 + dp2 * 2.0 + dp3 * 2.0 + dp4) * (h / 6.0)
			if (p.dot(p) > 1e6) return null
		}
		return null
	}

	/**
	 * Rays from [eye] at [field]'s middle (within [spread] of [aim]), each followed back by the integrator through
	 * [fields] and by the lens's march: the worst and mean angle between where they go (rad), and how many disagree on
	 * whether light gets out.
	 */
	private fun compare(name: String, fields: FieldSet, field: Field, eye: V, aim: V, spread: Double, rays: Int = 80, survey: Boolean = false) {
		val light = LightPath(fields, rtol = 1e-10, atol = 1e-12)
		val random = Random(7)
		var worst = 0.0
		var sum = 0.0
		var both = 0
		var disagree = 0
		for (i in 0 until rays) {
			val jitter = V(random.nextDouble(-1.0, 1.0), random.nextDouble(-1.0, 1.0), random.nextDouble(-1.0, 1.0)) * spread
			val dir = (aim + jitter - eye).unit()
			if (field.enters(eye, dir, 1.0) <= 0.0) continue
			val mine = march(field, eye, dir)
			val path = light.trace(LightPath.Trace(eye.arr(), dir.arr(), arriving = true), maxLength = 160.0, maxSegment = 0.02)
			val end = path.point(path.size - 1, DoubleArray(3)).let { V(it[0], it[1], it[2]) }
			val out = (end - aim).len() > 60.0 && path.end == LightPath.End.LENGTH
			if ((mine == null) == out) { disagree++; continue }
			if (mine == null) continue
			both++
			val heading = V(-path.direction[0], -path.direction[1], -path.direction[2])
			val angle = acos(heading.dot(mine).coerceIn(-1.0, 1.0))
			worst = max(worst, angle)
			sum += angle
		}
		println("$name: $both out both ways, $disagree disagree; direction worst ${"%.2e".format(worst)} mean ${"%.2e".format(sum / max(both, 1))} rad")
		if (survey) return
		assertTrue(both > rays / 4, "$name: too few rays through")
		assertTrue(disagree <= rays / 40, "$name: $disagree rays disagree on whether light gets out")
		assertTrue(worst < 0.01, "$name: a direction's off by $worst rad")
	}

	@Test
	fun bubble() {
		for (v in listOf(0.3, 0.9, 2.0)) {
			val r = 4.0
			val n = V(1.0, 0.0, 0.0)
			val axes = listOf(V(1.0 / r, 0.0, 0.0), V(0.0, 1.0 / r, 0.0), V(0.0, 0.0, 1.0 / r))
			val params = axes.flatMap { it.arr().toList() } + n.arr().toList() + listOf(v, sigma)
			val fields = FieldSet(listOf(SourceInstance(WarpBubble, doubleArrayOf(0.0, 0.0, 0.0), params.toDoubleArray())), FieldCompiler::compile)
			// (Past c: shown, not checked; light near its horizons is the integrator's hardest.)
			compare("bubble v $v", fields, Ball(r, n, v), V(1.0, 2.0, -15.0), V(0.0, 0.0, 0.0), 5.0, survey = v > 1.0)
		}
	}

	private fun tubeParams(span: V, r: Double, vararg more: Double): DoubleArray {
		val own = span.unit()
		return (span.arr().toList() + own.arr().toList() + own.arr().toList() + listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, r, sigma / r) + more.toList()).toDoubleArray()
	}

	@Test
	fun warpTube() {
		val a = V(-40.0, 0.0, 0.0)
		val span = V(80.0, 0.0, 0.0)
		val r = 3.0
		for (v in listOf(0.5, 2.0)) {
			val fields = FieldSet(listOf(SourceInstance(WarpTubeSegment, a.arr(), tubeParams(span, r, v))), FieldCompiler::compile)
			compare("warp tube v $v", fields, Stretch(a, a + span, r, 0, v), V(1.0, 1.5, -12.0), V(0.0, 0.0, 0.0), 6.0, survey = v > 1.0)
		}
	}

	@Test
	fun krasnikovTube() {
		val a = V(-40.0, 0.0, 0.0)
		val span = V(80.0, 0.0, 0.0)
		val r = 3.0
		for (k in listOf(0.5, 0.2)) {
			val fields = FieldSet(listOf(SourceInstance(KrasnikovSegment, a.arr(), tubeParams(span, r, k, k))), FieldCompiler::compile)
			compare("Krasnikov k $k", fields, Stretch(a, a + span, r, 1, k), V(1.0, 1.5, -12.0), V(0.0, 0.0, 0.0), 6.0)
		}
	}
}
