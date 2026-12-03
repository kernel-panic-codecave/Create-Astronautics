package net.kernelpanicsoft.astronautics.physics.integrate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import net.kernelpanicsoft.astronautics.physics.compile.FieldSet
import net.kernelpanicsoft.astronautics.physics.geodesic.Dopri5
import space.kscience.kmath.structures.Float64Buffer
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Light through a [FieldSet] (any sources, any kinds): Hamilton's equations for its compiled H(x, p) (energy 1),
 * dx/dλ = ∂H/∂p, dp/dλ = −∂H/∂x, by adaptive Dormand–Prince 5(4). State (x, p), six numbers.
 *
 * [trace] follows light out from a point along a direction, or ([Trace.arriving]) the light that arrives there seen
 * along it, followed back: that's H̃(x, q) = H(x, −q) forward (exact with spin or flow, where H isn't even in p).
 * A path records its points, how it ended, and how far round each source it went ([Path.winding]: the angle swept about
 * each source's centre; image orders are told apart by it).
 */
class LightPath(val field: FieldSet, val rtol: Double = 1e-9, val atol: Double = 1e-12) {
	/** How a path ended. */
	enum class End { LENGTH, CAPTURED, STALLED }

	/**
	 * A traced path: [points] (x, y, z each, Float64Buffer), how it [end]ed, its length, and its [winding] about each of
	 * the field's sources (radians, in source order) with its [closest] approach to each.
	 */
	class Path(val points: Float64Buffer, val end: End, val length: Double, val winding: DoubleArray, val closest: DoubleArray, val direction: DoubleArray) {
		/** How many points. */
		val size: Int get() = points.size / 3

		/** Point [i] into [out]. */
		fun point(i: Int, out: DoubleArray): DoubleArray {
			for (k in 0..2) out[k] = points[3 * i + k]
			return out
		}
	}

	/** What to trace: from [origin] along unit [direction] (light out), or with [arriving] the light seen along it, back. */
	class Trace(val origin: DoubleArray, val direction: DoubleArray, val arriving: Boolean = false)

	private val out = ThreadLocal.withInitial { DoubleArray(7) }

	/** The right-hand side at state [y] (x, p) into [dy]; [sign] −1 follows H̃(x, q) = H(x, −q). */
	/** Scratch per thread: the place and momentum handed to the field (KMath's Float64Buffer over their arrays). */
	private class Scratch {
		val x = Float64Buffer(DoubleArray(3))
		val p = Float64Buffer(DoubleArray(3))
	}

	private val scratch = ThreadLocal.withInitial { Scratch() }

	private fun derivative(y: DoubleArray, dy: DoubleArray, sign: Double) {
		val o = out.get()
		val s = scratch.get()
		val x = s.x.array
		val p = s.p.array
		x[0] = y[0]; x[1] = y[1]; x[2] = y[2]
		p[0] = sign * y[3]; p[1] = sign * y[4]; p[2] = sign * y[5]
		field.evaluate(x, p, o)
		// dx/dλ = ∂H̃/∂q = sign ∂H/∂p (at p = sign q); dq/dλ = −∂H̃/∂x = −∂H/∂x.
		for (k in 0..2) {
			dy[k] = sign * o[4 + k]
			dy[3 + k] = -o[1 + k]
		}
	}

	/**
	 * The momentum for light at [x] moving along unit [direction] (its coordinate velocity dx/dλ along it, as a camera
	 * sees light: along the way it travels), on the light cone. With G = g^ij, b = g^ti, c = g^tt (from H and ∂H/∂p at
	 * p = 0 and the unit p's): ∂H/∂p = G p − b, so p = G⁻¹ (κ d + b), and H = 0 gives κ² = (b·G⁻¹b − c) / (d·G⁻¹d).
	 * Followed back ([sign] −1: H̃(x, q) = H(x, −q)) q = G⁻¹ (κ d − b), the same κ.
	 */
	fun lightlike(x: DoubleArray, direction: DoubleArray, sign: Double = 1.0): DoubleArray {
		val o = out.get()
		field.evaluate(x, doubleArrayOf(0.0, 0.0, 0.0), o)
		val c = 2.0 * o[0]
		val b = doubleArrayOf(-o[4], -o[5], -o[6])
		val g = Array(3) { DoubleArray(3) }
		for (k in 0..2) {
			field.evaluate(x, DoubleArray(3) { if (it == k) 1.0 else 0.0 }, o)
			for (i in 0..2) g[i][k] = o[4 + i] + b[i]
		}
		val inv = invert(g)
		fun apply(v: DoubleArray) = DoubleArray(3) { i -> inv[i][0] * v[0] + inv[i][1] * v[1] + inv[i][2] * v[2] }
		fun dot(u: DoubleArray, v: DoubleArray) = u[0] * v[0] + u[1] * v[1] + u[2] * v[2]
		val kappa = sqrt(((dot(b, apply(b)) - c) / dot(direction, apply(direction))).coerceAtLeast(0.0))
		return apply(DoubleArray(3) { kappa * direction[it] + sign * b[it] })
	}

	private fun invert(m: Array<DoubleArray>): Array<DoubleArray> {
		val a = m[0][0]; val b = m[0][1]; val c = m[0][2]
		val d = m[1][0]; val e = m[1][1]; val f = m[1][2]
		val g = m[2][0]; val h = m[2][1]; val i = m[2][2]
		val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
		return arrayOf(
			doubleArrayOf((e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det),
			doubleArrayOf((f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det),
			doubleArrayOf((d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det),
		)
	}

	/**
	 * [trace] followed until its path is [maxLength] long, a source captures it, or it stalls ([maxSteps]); points at
	 * most [maxSegment] apart. Light inside a hole's innermost photon orbit heading in is doomed: stopped there, or with
	 * [pastDoom] followed that much further first (where a tube of light must reach what's seen just before it).
	 */
	fun trace(trace: Trace, maxLength: Double, maxSegment: Double = 0.25, maxSteps: Long = 200_000, pastDoom: Double = 0.0): Path {
		val sign = if (trace.arriving) -1.0 else 1.0
		val y = DoubleArray(6)
		for (k in 0..2) y[k] = trace.origin[k]
		val q = lightlike(trace.origin, trace.direction, sign)
		for (k in 0..2) y[3 + k] = q[k]
		val integrator = Dopri5(6, rtol, atol) { s, d -> derivative(s, d, sign) }
		integrator.maxStepsPerCall = maxSteps
		val sources = field.sources
		val winding = DoubleArray(sources.size)
		val closest = DoubleArray(sources.size) { Double.POSITIVE_INFINITY }
		val points = ArrayList<Double>()
		fun record(s: DoubleArray) { points += s[0]; points += s[1]; points += s[2] }
		val v = DoubleArray(6)
		fun velocity(s: DoubleArray): DoubleArray { derivative(s, v, sign); return doubleArrayOf(v[0], v[1], v[2]) }
		record(y)
		val previous = y.copyOf(3)
		var length = 0.0
		var end = End.STALLED
		var doomedAt = Double.NaN
		val dy = DoubleArray(6)
		fun note(s: DoubleArray) {
			for ((i, source) in sources.withIndex()) {
				val c = source.centre
				val ax = previous[0] - c[0]; val ay = previous[1] - c[1]; val az = previous[2] - c[2]
				val bx = s[0] - c[0]; val by = s[1] - c[1]; val bz = s[2] - c[2]
				val la = sqrt(ax * ax + ay * ay + az * az)
				val lb = sqrt(bx * bx + by * by + bz * bz)
				closest[i] = minOf(closest[i], lb)
				if (la > 1e-12 && lb > 1e-12) winding[i] += acos(((ax * bx + ay * by + az * bz) / (la * lb)).coerceIn(-1.0, 1.0))
			}
		}
		for (i in sources.indices) closest[i] = sqrt((0..2).sumOf { (y[it] - sources[i].centre[it]).let { d -> d * d } })
		try {
			integrator.integrate(y, Double.MAX_VALUE, stepLimit = { s ->
				derivative(s, dy, sign)
				maxSegment / sqrt(dy[0] * dy[0] + dy[1] * dy[1] + dy[2] * dy[2]).coerceAtLeast(1e-9)
			}) { s ->
				val dx = s[0] - previous[0]
				val dyy = s[1] - previous[1]
				val dz = s[2] - previous[2]
				length += sqrt(dx * dx + dyy * dyy + dz * dz)
				note(s)
				previous[0] = s[0]; previous[1] = s[1]; previous[2] = s[2]
				record(s)
				when {
					// (Not finite: it ran into a singularity's neighbourhood. Lost, as if captured.)
					!s.all { it.isFinite() } -> { end = End.CAPTURED; false }
					field.captured(doubleArrayOf(s[0], s[1], s[2])) -> { end = End.CAPTURED; false }
					// (Inside a hole's innermost photon orbit heading in, light can't come back out, either way in time:
					// followed back it would only creep toward the horizon as coordinate time runs to −∞.)
					doomedAt.isNaN() && field.doomed(doubleArrayOf(s[0], s[1], s[2]), velocity(s)) -> { doomedAt = length; if (pastDoom > 0.0) true else { end = End.CAPTURED; false } }
					// (Followed on past it: light near a spinning horizon, followed back, creeps toward it without end.)
					!doomedAt.isNaN() && length >= doomedAt + pastDoom -> { end = End.CAPTURED; false }
					length >= maxLength -> { end = End.LENGTH; false }
					else -> true
				}
			}
		} catch (e: IllegalArgumentException) {
			// (Followed back, light that fell in only approaches the horizon: the step size underflows there.)
			end = End.CAPTURED
		}
		// (Where it's heading at its end, as light moves: dx/dλ, turned back for light followed back.)
		val heading = velocity(y).let { v -> val n = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); DoubleArray(3) { sign * v[it] / n } }
		return Path(Float64Buffer(points.toDoubleArray()), end, length, winding, closest, heading)
	}

	/** Every one of [traces] (in parallel: coroutines on the default dispatcher), in order. */
	suspend fun traceAll(traces: List<Trace>, maxLength: Double, maxSegment: Double = 0.25): List<Path> = coroutineScope {
		traces.map { t -> async(Dispatchers.Default) { trace(t, maxLength, maxSegment) } }.awaitAll()
	}
}
