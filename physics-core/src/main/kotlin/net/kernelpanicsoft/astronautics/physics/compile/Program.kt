package net.kernelpanicsoft.astronautics.physics.compile

import net.kernelpanicsoft.astronautics.physics.compile.ExpressionGraph.Apply
import net.kernelpanicsoft.astronautics.physics.compile.ExpressionGraph.Const
import net.kernelpanicsoft.astronautics.physics.compile.ExpressionGraph.Input
import net.kernelpanicsoft.astronautics.physics.compile.ExpressionGraph.Op
import kotlin.math.abs
import kotlin.math.floor

/**
 * Some of a graph's nodes ([outputs]) as a straight-line program: every node they need once, operands first, its
 * inputs [inputs] by name in that order. Run on the CPU ([evaluate]) or printed as a GLSL function ([glsl]): the same
 * steps either way, so the GPU and the physics compute the same thing.
 */
class Program(val graph: ExpressionGraph, val inputs: List<String>, val outputs: List<Int>) {
	/** The steps: node ids, operands before users (inputs and constants included). */
	val steps: IntArray

	/** Each step's slot in the scratch array, by node id. */
	private val slot = HashMap<Int, Int>()

	init {
		val order = ArrayList<Int>()
		val seen = HashSet<Int>()
		fun visit(id: Int) {
			if (!seen.add(id)) return
			(graph[id] as? Apply)?.let { visit(it.a); if (it.b >= 0) visit(it.b) }
			order += id
		}
		outputs.forEach(::visit)
		steps = order.toIntArray()
		for ((i, id) in steps.withIndex()) slot[id] = i
		for (id in steps) (graph[id] as? Input)?.let { require(it.name in inputs) { "Program: input ${it.name} isn't among $inputs" } }
	}

	/** How many operations it runs (the cost of one evaluation). */
	val operations: Int get() = steps.count { graph[it] is Apply }

	private val inputIndex = inputs.withIndex().associate { it.value to it.index }

	// The steps as flat arrays, for evaluate's loop (no maps, no boxing): each step's kind (−1 an input, −2 a constant,
	// else its operation's ordinal), its operands' slots (or the input's index), its constant or exponent.
	private val kinds = IntArray(steps.size)
	private val first = IntArray(steps.size)
	private val second = IntArray(steps.size)
	private val numbers = DoubleArray(steps.size)
	private val outputSlots: IntArray
	private val ops = Op.entries.toTypedArray()

	init {
		for ((i, id) in steps.withIndex()) {
			when (val node = graph[id]) {
				is Input -> { kinds[i] = -1; first[i] = inputIndex.getValue(node.name) }
				is Const -> { kinds[i] = -2; numbers[i] = node.value }
				is Apply -> {
					kinds[i] = node.op.ordinal
					first[i] = slot.getValue(node.a)
					second[i] = if (node.b >= 0) slot.getValue(node.b) else 0
					numbers[i] = node.exponent
				}
			}
		}
		outputSlots = IntArray(outputs.size) { slot.getValue(outputs[it]) }
	}

	/** Scratch per thread: one value a step. */
	private val scratch = ThreadLocal.withInitial { DoubleArray(steps.size) }

	/** As JVM bytecode (BytecodeProgram), or null if it couldn't be compiled (it then runs [interpreted]). */
	val compiled: CompiledProgram? by lazy { BytecodeProgram.compile(this) }

	/** The outputs for [values] (in [inputs]' order) into [out]: compiled, or interpreted where it couldn't be. */
	fun evaluate(values: DoubleArray, out: DoubleArray) {
		val program = compiled
		if (program != null) program.evaluate(values, out) else interpreted(values, out)
	}

	/** The outputs for [values] into [out], step by step (no bytecode). */
	fun interpreted(values: DoubleArray, out: DoubleArray) {
		val v = scratch.get()
		for (i in v.indices) {
			v[i] = when (val kind = kinds[i]) {
				-1 -> values[first[i]]
				-2 -> numbers[i]
				else -> {
					val x = v[first[i]]
					when (ops[kind]) {
						Op.ADD -> x + v[second[i]]
						Op.SUB -> x - v[second[i]]
						Op.MUL -> x * v[second[i]]
						Op.DIV -> x / v[second[i]]
						Op.NEG -> -x
						else -> ExpressionGraph.evaluate(ops[kind], x, v[second[i]], numbers[i])
					}
				}
			}
		}
		for (k in outputSlots.indices) out[k] = v[outputSlots[k]]
	}

	/**
	 * As a GLSL function body: [inputs] read from the expressions [inputExpressions] (GLSL, one each, e.g. `x.y`), each
	 * output assigned to [outputTargets] (GLSL lvalues). Temporaries are `t<n>`, floats.
	 */
	fun glsl(inputExpressions: List<String>, outputTargets: List<String>, indent: String = "    "): String {
		require(inputExpressions.size == inputs.size && outputTargets.size == outputs.size)
		val name = HashMap<Int, String>()
		val out = StringBuilder()
		fun literal(v: Double): String {
			val s = if (v == floor(v) && abs(v) < 1e9) "%.1f".format(v) else "%.9g".format(v)
			return if (v < 0) "($s)" else s
		}
		for (id in steps) {
			when (val node = graph[id]) {
				is Input -> name[id] = "(${inputExpressions[inputIndex.getValue(node.name)]})"
				is Const -> name[id] = literal(node.value)
				is Apply -> {
					val a = name.getValue(node.a)
					val b = if (node.b >= 0) name.getValue(node.b) else ""
					val e = when (node.op) {
						Op.ADD -> "$a + $b"
						Op.SUB -> "$a - $b"
						Op.MUL -> "$a * $b"
						Op.DIV -> "$a / $b"
						Op.NEG -> "-$a"
						Op.SQRT -> "sqrt(max($a, 0.0))"
						Op.EXP -> "exp($a)"
						Op.LN -> "log($a)"
						Op.SIN -> "sin($a)"
						Op.COS -> "cos($a)"
						// (Drivers compute tanh as (e^x − e^−x) / (e^x + e^−x): NaN past |x| ≈ 89. ±15 is ±1 in floats.)
						Op.ACOS -> "acos(clamp($a, -1.0, 1.0))"
						Op.TANH -> "tanh(clamp($a, -15.0, 15.0))"
						Op.CLAMP01 -> "clamp($a, 0.0, 1.0)"
						// (Not ?:: Veil's GLSL processor loses its brackets.)
						Op.INSIDE01 -> "(step(0.0, $a) * step($a, 1.0) * float($a != 0.0) * float($a != 1.0))"
						Op.POW -> glslPower(a, node.exponent)
					}
					val t = "t$id"
					out.append(indent).append("float ").append(t).append(" = ").append(e).append(";\n")
					name[id] = t
				}
			}
		}
		for ((k, id) in outputs.withIndex()) out.append(indent).append(outputTargets[k]).append(" = ").append(name.getValue(id)).append(";\n")
		return out.toString()
	}

	/** x to a constant power in GLSL: whole powers by multiplication (pow is undefined for x < 0), else pow. */
	private fun glslPower(a: String, n: Double): String {
		if (n == floor(n) && abs(n) in 1.0..8.0) {
			val product = List(abs(n).toInt()) { a }.joinToString(" * ")
			return if (n < 0) "1.0 / ($product)" else product
		}
		if (n == -1.0) return "1.0 / $a"
		if (n == 0.5) return "sqrt(max($a, 0.0))"
		return "pow($a, ${"%.9g".format(n)})"
	}
}
