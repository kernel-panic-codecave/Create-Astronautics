package net.kernelpanicsoft.astronautics.physics.field

import space.kscience.kmath.expressions.MST
import space.kscience.kmath.expressions.Symbol

/**
 * A kind of field source: what it adds to spacetime's inverse metric, written as KMath expressions ([MST]) and
 * compiled at runtime for the physics and the lens alike (compile/FieldCompiler). Mods add their own (the mod's
 * astronautics:field_type registry holds them); nothing else is needed: no shader to write, no physics to hand-code.
 *
 * The expressions are in the source's own terms: [X], [Y], [Z] the place relative to its centre (physics axes,
 * geometric units: blocks), and its [parameters]' symbols ([FieldParameter.symbols]). Static: what's here is the field
 * at one moment (a moving source is placed afresh each moment).
 */
interface FieldType {
	/** Its id, namespaced (`astronautics:kerr_hole`). */
	val id: String

	/** Its parameters besides its centre, in the order a source's values list them. */
	val parameters: List<FieldParameter>

	/** What it adds to the inverse metric: g^μν = η^μν + Σ δg^μν over every source. */
	val metric: InverseMetric

	/**
	 * Where it captures light and anything else, if anywhere: inside where this is negative (a horizon), null if
	 * nowhere.
	 */
	val capture: MST? get() = null

	/**
	 * Where light heading in can't come back out, if anywhere: inside where this is negative (a hole's innermost photon
	 * orbit). Both ways in time: light followed back, which only creeps toward a horizon, is lost there too.
	 */
	val doomed: MST? get() = null

	/**
	 * Whether light winds round its sources, so the images of a point are told apart by how far round each one the
	 * light went (its order: ⌊swept angle / π⌋, 0 the short way round): holes, wormhole mouths. Not walls or weak masses.
	 */
	val winding: Boolean get() = false

	/**
	 * How its sources join others of the same kind: [Combine.SUPERPOSE] adds them all (holes, masses, bubbles);
	 * [Combine.UNION] keeps, where several overlap, only the one whose [weight] is largest (a tube's segments: one
	 * smooth tube, not a doubled one at each joint).
	 */
	val combine: Combine get() = Combine.SUPERPOSE

	/** With [Combine.UNION]: how much a point is this source's (its wall's profile: 1 inside, 0 outside). */
	val weight: MST? get() = null

	companion object {
		/** The place relative to a source's centre. */
		val X: Symbol = Symbol("x")
		val Y: Symbol = Symbol("y")
		val Z: Symbol = Symbol("z")
	}
}

/** How sources of one kind join ([FieldType.combine]). */
enum class Combine { SUPERPOSE, UNION }

/** A parameter: [components] numbers (1 a scalar, 3 a vector: symbols `name.x`, `name.y`, `name.z`). */
class FieldParameter(val name: String, val components: Int = 1) {
	init {
		require(components == 1 || components == 3) { "A field parameter is a scalar or a 3-vector" }
	}

	/** Its symbols, one a component. */
	val symbols: List<Symbol> = if (components == 1) listOf(Symbol(name)) else listOf("x", "y", "z").map { Symbol("$name.$it") }

	/** Its scalar symbol. */
	val scalar: Symbol get() = symbols.single()
}

/**
 * δg^μν: [tt], [ti] (t-x, t-y, t-z) and [ij] (xx, xy, xz, yy, yz, zz). Light of energy 1 then has the Hamiltonian
 * H = ½ (g^tt − 2 g^ti p_i + g^ij p_i p_j) (p_t = −1).
 */
class InverseMetric(val tt: MST, val ti: List<MST>, val ij: List<MST>) {
	init {
		require(ti.size == 3 && ij.size == 6) { "δg^ti has 3 components and δg^ij 6" }
	}
}
