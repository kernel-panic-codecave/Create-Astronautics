package net.kernelpanicsoft.relativity.physics.compile

import net.kernelpanicsoft.relativity.physics.field.Combine
import net.kernelpanicsoft.relativity.physics.field.FieldType
import space.kscience.kmath.expressions.MST

/**
 * A field type compiled ([FieldCompiler.compile]): its light Hamiltonian term δH(x, p) and its gradients in one
 * program, for the CPU ([evaluate]) and the GPU ([glsl]).
 *
 * Inputs: x, y, z (the place relative to the source's centre), p.x, p.y, p.z (light's momentum, energy 1), then the
 * type's parameters' components in order. Outputs: δH, ∂δH/∂x (3), ∂δH/∂p (3).
 */
class CompiledField(
	val type: FieldType, val program: Program, private val captureProgram: Program? = null, private val doomedProgram: Program? = null,
	/**
	 * δH's second derivatives (symbolic: the gradient's gradient, ExpressionGraph.gradient twice): 36 outputs, row by row
	 * over (x, y, z, p.x, p.y, p.z), then a union type's weight; the light's Jacobi fields (its derivatives by where it
	 * starts) follow them exactly (lens_fields/march.glsl).
	 */
	val hessianProgram: Program? = null,
) {
	/** How many numbers a source of this type carries (its parameters' components). */
	val parameterCount: Int = type.parameters.sumOf { it.components }

	/** How many outputs: δH and its 6 gradient components, and a union type's weight. */
	val outputCount: Int get() = program.outputs.size

	/**
	 * δH and its gradients at ([x] relative to the centre, momentum [p]) for a source with [parameters], into [out]
	 * ([outputCount]: 7, and a union type's weight 8th).
	 */
	private val inputs = ThreadLocal.withInitial { DoubleArray(6 + parameterCount) }

	fun evaluate(x: DoubleArray, p: DoubleArray, parameters: DoubleArray, out: DoubleArray) {
		val values = inputs.get()
		for (k in 0..2) { values[k] = x[k]; values[3 + k] = p[k] }
		System.arraycopy(parameters, 0, values, 6, parameterCount)
		program.evaluate(values, out)
	}

	/**
	 * Its GLSL: `void <name>(vec3 x, vec3 p, <its parameters>, out float h, out vec3 dhdx, out vec3 dhdp)`, x relative to
	 * the centre; scalar parameters `float`, vectors `vec3`, named as the type names them (dots made underscores).
	 */
	fun glsl(name: String): String {
		val parameters = type.parameters.joinToString("") { ", ${if (it.components == 1) "float" else "vec3"} ${glslName(it.name)}" }
		val inputs = listOf("x.x", "x.y", "x.z", "p.x", "p.y", "p.z") + type.parameters.flatMap { param ->
			if (param.components == 1) listOf(glslName(param.name)) else listOf("x", "y", "z").map { "${glslName(param.name)}.$it" }
		}
		val union = type.combine == Combine.UNION
		val outputs = listOf("h", "dhdx.x", "dhdx.y", "dhdx.z", "dhdp.x", "dhdp.y", "dhdp.z") + if (union) listOf("weight") else emptyList()
		return "// ${type.id}: generated from its metric (FieldCompiler).\n" +
			"void $name(vec3 x, vec3 p$parameters, out float h, out vec3 dhdx, out vec3 dhdp${if (union) ", out float weight" else ""}) {\n" +
			program.glsl(inputs, outputs) + "}\n"
	}

	/** Its capture surface, if it has one: negative inside (at [x] relative to the centre, for a source with [parameters]). */
	val capture: ((DoubleArray, DoubleArray) -> Double)? = captureProgram?.let(::positional)

	/** Where light heading in is lost, if anywhere: negative there (FieldType.doomed). */
	val doomed: ((DoubleArray, DoubleArray) -> Double)? = doomedProgram?.let(::positional)

	private fun positional(program: Program): (DoubleArray, DoubleArray) -> Double =
		{ x: DoubleArray, parameters: DoubleArray ->
			val values = DoubleArray(3 + parameterCount)
			System.arraycopy(x, 0, values, 0, 3)
			System.arraycopy(parameters, 0, values, 3, parameterCount)
			val out = DoubleArray(1)
			program.evaluate(values, out)
			out[0]
		}

	/** Its capture surface's GLSL, if it has one: `float <name>(vec3 x, <its parameters>)`, negative inside. */
	fun captureGlsl(name: String): String? = captureProgram?.let { positionalGlsl(name, it) }

	/** Its doomed region's GLSL, if it has one: `float <name>(vec3 x, <its parameters>)`, negative inside. */
	fun doomedGlsl(name: String): String? = doomedProgram?.let { positionalGlsl(name, it) }

	private fun positionalGlsl(name: String, program: Program): String {
		val parameters = type.parameters.joinToString("") { ", ${if (it.components == 1) "float" else "vec3"} ${glslName(it.name)}" }
		val inputs = listOf("x.x", "x.y", "x.z") + type.parameters.flatMap { param ->
			if (param.components == 1) listOf(glslName(param.name)) else listOf("x", "y", "z").map { "${glslName(param.name)}.$it" }
		}
		return "float $name(vec3 x$parameters) {\n    float inside;\n" + program.glsl(inputs, listOf("inside")) + "    return inside;\n}\n"
	}

	/** δH's second derivatives at ([x], [p]) for a source with [parameters], into [out] (36, row by row: x, y, z, p.x, p.y, p.z). */
	fun hessian(x: DoubleArray, p: DoubleArray, parameters: DoubleArray, out: DoubleArray) {
		val program = hessianProgram ?: error("${type.id}: compiled without its Hessian")
		val values = DoubleArray(6 + parameterCount)
		for (k in 0..2) { values[k] = x[k]; values[3 + k] = p[k] }
		System.arraycopy(parameters, 0, values, 6, parameterCount)
		program.evaluate(values, out)
	}

	/**
	 * Its Hessian's GLSL: `void <name>(vec3 x, vec3 p, <its parameters>, out mat3 hxx, out mat3 px, out mat3 hpp[, out
	 * float weight])`: hxx the second derivatives in x, hpp in p, px[j][i] = ∂²δH/∂p_i∂x_j (so px * v is the mixed part's
	 * action on a change v of x, transpose(px) on a change of p). Null if compiled without it.
	 */
	fun hessianGlsl(name: String): String? {
		val program = hessianProgram ?: return null
		val parameters = type.parameters.joinToString("") { ", ${if (it.components == 1) "float" else "vec3"} ${glslName(it.name)}" }
		val inputs = listOf("x.x", "x.y", "x.z", "p.x", "p.y", "p.z") + type.parameters.flatMap { param ->
			if (param.components == 1) listOf(glslName(param.name)) else listOf("x", "y", "z").map { "${glslName(param.name)}.$it" }
		}
		val union = type.combine == Combine.UNION
		// (Row i, column j of the 6 x 6: i, j < 3 x's, else p's.)
		val targets = ArrayList<String>()
		for (i in 0..5) for (j in 0..5) targets += when {
			i < 3 && j < 3 -> "hxx[$j][$i]"
			i >= 3 && j >= 3 -> "hpp[${j - 3}][${i - 3}]"
			i >= 3 -> "px[$j][${i - 3}]" // ∂²/∂p_(i-3)∂x_j
			else -> "unused[${j - 3}][$i]" // (∂²/∂x_i∂p: px's transpose, already)
		}
		if (union) targets += "weight"
		return "// ${type.id}: its Hessian, generated (FieldCompiler).\n" +
			"void $name(vec3 x, vec3 p$parameters, out mat3 hxx, out mat3 px, out mat3 hpp${if (union) ", out float weight" else ""}) {\n" +
			"    mat3 unused;\n" + program.glsl(inputs, targets) + "}\n"
	}

	/** A parameter's GLSL name. */
	fun glslName(name: String) = "f_" + name.replace(Regex("[^A-Za-z0-9]"), "_")
}

/** Compiles field types' metrics into light's Hamiltonian terms and their gradients ([CompiledField]). */
object FieldCompiler {
	fun compile(type: FieldType): CompiledField {
		val g = ExpressionGraph()
		val x = listOf("x", "y", "z").map(g::input)
		val p = listOf("p.x", "p.y", "p.z").map(g::input)
		val metric = type.metric
		val tt = g.add(metric.tt)
		val ti = metric.ti.map { g.add(it) }
		val ij = metric.ij.map { g.add(it) }
		// δH = ½ (δg^tt − 2 δg^ti p_i + δg^ij p_i p_j), the off-diagonal δg^ij twice.
		var quadratic = g.constant(0.0)
		for ((k, pair) in listOf(0 to 0, 0 to 1, 0 to 2, 1 to 1, 1 to 2, 2 to 2).withIndex()) {
			val (i, j) = pair
			val term = g.mul(ij[k], g.mul(p[i], p[j]))
			quadratic = g.add(quadratic, if (i == j) term else g.mul(g.constant(2.0), term))
		}
		var linear = g.constant(0.0)
		for (i in 0..2) linear = g.add(linear, g.mul(ti[i], p[i]))
		val h = g.mul(g.constant(0.5), g.add(g.sub(tt, g.mul(g.constant(2.0), linear)), quadratic))
		val gradient = g.gradient(h, x + p)
		val names = listOf("x", "y", "z", "p.x", "p.y", "p.z") + type.parameters.flatMap { param -> param.symbols.map { it.identity } }
		// (A union's sources also say how much a point is theirs: their weight, the eighth output.)
		val weight = if (type.combine == Combine.UNION) listOf(g.add(type.weight ?: error("${type.id}: a union type needs a weight"))) else emptyList()
		fun positional(mst: MST) = ExpressionGraph().let { c ->
			listOf("x", "y", "z").forEach(c::input)
			Program(c, listOf("x", "y", "z") + names.drop(6), listOf(c.add(mst)))
		}
		// The Hessian: each first derivative differentiated again (reverse mode over the same graph), 6 x 6.
		val hessian = gradient.flatMap { first -> g.gradient(first, x + p) }
		return CompiledField(type, Program(g, names, listOf(h) + gradient + weight), type.capture?.let(::positional), type.doomed?.let(::positional),
			hessianProgram = Program(g, names, hessian + weight))
	}
}
