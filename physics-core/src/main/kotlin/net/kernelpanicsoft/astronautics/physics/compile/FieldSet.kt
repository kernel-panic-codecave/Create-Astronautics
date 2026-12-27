package net.kernelpanicsoft.astronautics.physics.compile

import net.kernelpanicsoft.astronautics.physics.field.Combine
import net.kernelpanicsoft.astronautics.physics.field.FieldType
import net.kernelpanicsoft.astronautics.physics.field.SourceInstance
import java.util.Arrays

/**
 * Sources together, as light feels them: H(x, p) = ½ (|p|² − 1) + Σ δH, superposed kinds added, a union kind's sources
 * joined group by group (only each group's strongest where they overlap: the one whose weight is largest). The CPU's
 * side of what FieldGlsl's include computes on the GPU, the same way.
 *
 * [compiled] gives each source's compiled type (one compile per type, shared).
 */
class FieldSet(val sources: List<SourceInstance>, private val compiled: (FieldType) -> CompiledField) {
	private val fields = sources.map { compiled(it.type) }

	/** Scratch per thread (no allocation per evaluation: the integrator calls this millions of times). */
	private class Scratch {
		val local = DoubleArray(3)
		val term = DoubleArray(8)
		val best = DoubleArray(7)
	}

	private val scratch = ThreadLocal.withInitial { Scratch() }

	/** H and its gradients at [x] for momentum [p] (energy 1), into [out]: H, ∂H/∂x (3), ∂H/∂p (3). */
	fun evaluate(x: DoubleArray, p: DoubleArray, out: DoubleArray) {
		out[0] = 0.5 * (p[0] * p[0] + p[1] * p[1] + p[2] * p[2] - 1.0)
		out[1] = 0.0; out[2] = 0.0; out[3] = 0.0
		out[4] = p[0]; out[5] = p[1]; out[6] = p[2]
		val s = scratch.get()
		val local = s.local
		val term = s.term
		val best = s.best
		// (A union's best so far: its kind, group, weight and terms; added when the group ends.)
		var bestGroup = Int.MIN_VALUE
		var bestType: Any? = null
		var bestWeight = Double.NEGATIVE_INFINITY
		var holding = false
		for (i in sources.indices) {
			val source = sources[i]
			val centre = source.centre
			local[0] = x[0] - centre[0]; local[1] = x[1] - centre[1]; local[2] = x[2] - centre[2]
			fields[i].evaluate(local, p, source.parameters, term)
			if (source.type.combine == Combine.SUPERPOSE) {
				for (k in 0..6) out[k] += term[k]
				continue
			}
			if (source.type !== bestType || source.group != bestGroup) {
				if (holding) for (k in 0..6) out[k] += best[k]
				holding = false
				bestWeight = Double.NEGATIVE_INFINITY
				bestType = source.type
				bestGroup = source.group
			}
			if (term[7] > bestWeight) {
				bestWeight = term[7]
				System.arraycopy(term, 0, best, 0, 7)
				holding = true
			}
		}
		if (holding) for (k in 0..6) out[k] += best[k]
	}

	/**
	 * −∂H/∂t at [x] for momentum [p] (energy 1): the moving sources' Σ V·∂H/∂x (a source carried at V has H(x − V t)),
	 * a union kind's group its most-weighted source's, as [evaluate] takes it. dp_t/dλ for matter: what carries a body
	 * a moving bubble holds. 0 with no source moving.
	 */
	fun timeRate(x: DoubleArray, p: DoubleArray): Double {
		if (sources.none { it.velocity != null }) return 0.0
		val local = DoubleArray(3)
		val term = DoubleArray(8)
		var sum = 0.0
		var bestGroup = Int.MIN_VALUE
		var bestType: Any? = null
		var bestWeight = Double.NEGATIVE_INFINITY
		var best = 0.0
		var holding = false
		for (i in sources.indices) {
			val source = sources[i]
			for (k in 0..2) local[k] = x[k] - source.centre[k]
			val v = source.velocity
			fields[i].evaluate(local, p, source.parameters, term)
			val drift = if (v == null) 0.0 else v[0] * term[1] + v[1] * term[2] + v[2] * term[3]
			if (source.type.combine == Combine.SUPERPOSE) {
				sum += drift
				continue
			}
			if (source.type !== bestType || source.group != bestGroup) {
				if (holding) sum += best
				holding = false
				bestWeight = Double.NEGATIVE_INFINITY
				bestType = source.type
				bestGroup = source.group
			}
			if (term[7] > bestWeight) {
				bestWeight = term[7]
				best = drift
				holding = true
			}
		}
		if (holding) sum += best
		return sum
	}

	/**
	 * The moving sources' explicit time dependence at [x] for momentum [p] (a source carried at V has H(x − V t)), into
	 * [out] (8): 0 −∂H/∂t (= dp_t/dλ), 1..3 ∂u/∂t (u = ∂H/∂p), 4 ∂c/∂t (c = g^tt), 5..7 ∂b/∂t (b = g^ti), each Σ over
	 * the moving sources (V·∂/∂x of theirs, signed). For matter's acceleration through a carried bubble (FieldPhysics).
	 * False (out zero) if no source moves. Superposed kinds only (union kinds, tubes, don't move).
	 */
	fun timeTerms(x: DoubleArray, p: DoubleArray, out: DoubleArray): Boolean {
		Arrays.fill(out, 0, 8, 0.0)
		if (sources.none { it.velocity != null }) return false
		val local = DoubleArray(3)
		val term = DoubleArray(8)
		val hess = DoubleArray(37)
		val zero = DoubleArray(3)
		for (i in sources.indices) {
			val source = sources[i]
			val v = source.velocity ?: continue
			if (source.type.combine != Combine.SUPERPOSE) continue
			val field = fields[i]
			for (k in 0..2) local[k] = x[k] - source.centre[k]
			// At p: −∂H/∂t = V·H_x; ∂u/∂t = −H_px V.
			field.evaluate(local, p, source.parameters, term)
			out[0] += v[0] * term[1] + v[1] * term[2] + v[2] * term[3]
			if (field.hessianProgram == null) continue
			field.hessian(local, p, source.parameters, hess)
			for (a in 0..2) out[1 + a] -= hess[6 * (3 + a)] * v[0] + hess[6 * (3 + a) + 1] * v[1] + hess[6 * (3 + a) + 2] * v[2]
			// At p = 0: c = 2 H, so ∂c/∂t = −2 V·H_x; b = −H_p, so ∂b/∂t = H_px V.
			field.evaluate(local, zero, source.parameters, term)
			out[4] -= 2.0 * (v[0] * term[1] + v[1] * term[2] + v[2] * term[3])
			field.hessian(local, zero, source.parameters, hess)
			for (a in 0..2) out[5 + a] += hess[6 * (3 + a)] * v[0] + hess[6 * (3 + a) + 1] * v[1] + hess[6 * (3 + a) + 2] * v[2]
		}
		return true
	}

	/**
	 * H's second derivatives at [x] for momentum [p] (energy 1), summed as [evaluate] sums H, into [out] (36): entry
	 * 6 i + j is ∂²H/∂z_i∂z_j with z = (x, p); flat space's ∂²H/∂p² is the identity. A union kind's group takes its
	 * most-weighted source's, as [evaluate] does. For matter's motion (the acceleration's dp/dλ chain) and tidal tensors.
	 */
	fun hessian(x: DoubleArray, p: DoubleArray, out: DoubleArray) {
		Arrays.fill(out, 0, 36, 0.0)
		for (k in 3..5) out[6 * k + k] = 1.0
		val local = DoubleArray(3)
		val term = DoubleArray(37)
		val best = DoubleArray(36)
		var bestGroup = Int.MIN_VALUE
		var bestType: Any? = null
		var bestWeight = Double.NEGATIVE_INFINITY
		var holding = false
		for (i in sources.indices) {
			val source = sources[i]
			val field = fields[i]
			if (field.hessianProgram == null) continue
			for (k in 0..2) local[k] = x[k] - source.centre[k]
			field.hessian(local, p, source.parameters, term)
			if (source.type.combine == Combine.SUPERPOSE) {
				for (k in 0 until 36) out[k] += term[k]
				continue
			}
			if (source.type !== bestType || source.group != bestGroup) {
				if (holding) for (k in 0 until 36) out[k] += best[k]
				holding = false
				bestWeight = Double.NEGATIVE_INFINITY
				bestType = source.type
				bestGroup = source.group
			}
			val weight = if (field.hessianProgram.outputs.size > 36) term[36] else 0.0
			if (weight > bestWeight) {
				bestWeight = weight
				System.arraycopy(term, 0, best, 0, 36)
				holding = true
			}
		}
		if (holding) for (k in 0 until 36) out[k] += best[k]
	}

	/**
	 * Whether [x] is inside some source's capture surface (a horizon), or within [margin] of it (its capture expression
	 * below [margin]: light followed back, which only creeps toward a horizon, is lost there).
	 */
	fun captured(x: DoubleArray, margin: Double = 0.0): Boolean {
		val local = DoubleArray(3)
		for ((i, source) in sources.withIndex()) {
			val capture = fields[i].capture ?: continue
			for (k in 0..2) local[k] = x[k] - source.centre[k]
			if (capture(local, source.parameters) < margin) return true
		}
		return false
	}

	/**
	 * Whether light at [x] moving along [v] is past saving: inside some source's doomed region (a hole's innermost photon
	 * orbit) heading in toward its centre.
	 */
	fun doomed(x: DoubleArray, v: DoubleArray): Boolean {
		val local = DoubleArray(3)
		for ((i, source) in sources.withIndex()) {
			val doomed = fields[i].doomed ?: continue
			for (k in 0..2) local[k] = x[k] - source.centre[k]
			if (local[0] * v[0] + local[1] * v[1] + local[2] * v[2] < 0.0 && doomed(local, source.parameters) < 0.0) return true
		}
		return false
	}

	companion object {
		/**
		 * [sources] in the order the sum takes them (and FieldGlsl packs them): by kind in [types]' order, a union kind's
		 * sources by group, so a group's sources follow one another.
		 */
		fun ordered(sources: List<SourceInstance>, types: List<FieldType>): List<SourceInstance> =
			sources.sortedWith(compareBy({ types.indexOf(it.type) }, { it.group }))
	}
}
