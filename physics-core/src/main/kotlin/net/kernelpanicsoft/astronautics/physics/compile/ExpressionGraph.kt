package net.kernelpanicsoft.astronautics.physics.compile

import space.kscience.kmath.expressions.MST
import space.kscience.kmath.expressions.Symbol
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * A set of scalar expressions as one graph: every distinct subexpression is a single node (hash-consed), so expressions
 * that share work share nodes, and so do their derivatives ([gradient]). Built from KMath expressions ([add]); compiled
 * to a straight-line [Program] for the CPU or printed as GLSL.
 *
 * Nodes: named inputs, constants and operations ([Op]). Constants fold and the trivial identities (x + 0, x · 1, x · 0,
 * x / 1, −(−x)) simplify as nodes are made.
 */
class ExpressionGraph {
	/**
	 * An operation's kind; [POW] has a constant exponent. [CLAMP01] clamps to [0, 1]; [INSIDE01] is 1 strictly inside
	 * (0, 1), else 0 (clamp's derivative; its own is 0).
	 */
	enum class Op(val arity: Int) { ADD(2), SUB(2), MUL(2), DIV(2), NEG(1), SQRT(1), EXP(1), LN(1), SIN(1), COS(1), ACOS(1), TANH(1), CLAMP01(1), INSIDE01(1), POW(1) }

	sealed interface Node
	data class Input(val name: String) : Node
	data class Const(val value: Double) : Node
	data class Apply(val op: Op, val a: Int, val b: Int = -1, val exponent: Double = 0.0) : Node

	private val nodes = ArrayList<Node>()
	private val index = HashMap<Node, Int>()

	/** How many nodes there are. */
	val size: Int get() = nodes.size

	/** Node [id]. */
	operator fun get(id: Int): Node = nodes[id]

	private fun intern(node: Node): Int = index.getOrPut(node) { nodes += node; nodes.size - 1 }

	/** The input named [name] (made the first time it's asked for). */
	fun input(name: String): Int = intern(Input(name))

	/** Constant [value]. */
	fun constant(value: Double): Int = intern(Const(if (value == 0.0) 0.0 else value))

	private fun valueOf(id: Int): Double? = (nodes[id] as? Const)?.value

	/** [op] applied to [a] (and [b]), folded and simplified where it can be. */
	fun apply(op: Op, a: Int, b: Int = -1, exponent: Double = 0.0): Int {
		val x = valueOf(a)
		val y = if (b >= 0) valueOf(b) else null
		if (x != null && (op.arity == 1 || y != null)) return constant(evaluate(op, x, y ?: 0.0, exponent))
		when (op) {
			Op.ADD -> { if (x == 0.0) return b; if (y == 0.0) return a }
			Op.SUB -> { if (y == 0.0) return a; if (x == 0.0) return apply(Op.NEG, b); if (a == b) return constant(0.0) }
			Op.MUL -> {
				if (x == 0.0 || y == 0.0) return constant(0.0)
				if (x == 1.0) return b
				if (y == 1.0) return a
				if (x == -1.0) return apply(Op.NEG, b)
				if (y == -1.0) return apply(Op.NEG, a)
			}
			Op.DIV -> { if (x == 0.0) return constant(0.0); if (y == 1.0) return a }
			Op.NEG -> (nodes[a] as? Apply)?.takeIf { it.op == Op.NEG }?.let { return it.a }
			Op.POW -> { if (exponent == 1.0) return a; if (exponent == 0.0) return constant(1.0) }
			else -> {}
		}
		// (Commutative operations keep their operands in one order, so a + b and b + a are one node.)
		val (first, second) = if ((op == Op.ADD || op == Op.MUL) && b < a) b to a else a to b
		return intern(Apply(op, first, second, exponent))
	}

	fun add(a: Int, b: Int) = apply(Op.ADD, a, b)
	fun sub(a: Int, b: Int) = apply(Op.SUB, a, b)
	fun mul(a: Int, b: Int) = apply(Op.MUL, a, b)
	fun div(a: Int, b: Int) = apply(Op.DIV, a, b)
	fun neg(a: Int) = apply(Op.NEG, a)

	/**
	 * KMath expression [mst] as a node: its symbols are inputs by name, or [bindings]' nodes where given (so one
	 * expression can be written in terms of another's).
	 */
	fun add(mst: MST, bindings: Map<String, Int> = emptyMap()): Int = when (mst) {
		is MST.Numeric -> constant(mst.value.toDouble())
		is Symbol -> bindings[mst.identity] ?: input(mst.identity)
		is MST.Unary -> {
			val v = add(mst.value, bindings)
			when (mst.operation) {
				"-" -> neg(v)
				"+" -> v
				"sqrt" -> apply(Op.SQRT, v)
				"exp" -> apply(Op.EXP, v)
				"ln" -> apply(Op.LN, v)
				"sin" -> apply(Op.SIN, v)
				"cos" -> apply(Op.COS, v)
				"acos" -> apply(Op.ACOS, v)
				"tanh" -> apply(Op.TANH, v)
				"clamp01" -> apply(Op.CLAMP01, v)
				"inside01" -> apply(Op.INSIDE01, v)
				else -> error("Field expression: unsupported operation ${mst.operation}")
			}
		}
		is MST.Binary -> {
			if (mst.operation == "pow") {
				val exponent = (mst.right as? MST.Numeric)?.value?.toDouble() ?: error("Field expression: pow needs a constant exponent")
				apply(Op.POW, add(mst.left, bindings), exponent = exponent)
			} else {
				val l = add(mst.left, bindings)
				val r = add(mst.right, bindings)
				when (mst.operation) {
					"+" -> add(l, r)
					"-" -> sub(l, r)
					"*" -> mul(l, r)
					"/" -> div(l, r)
					else -> error("Field expression: unsupported operation ${mst.operation}")
				}
			}
		}
		else -> error("Field expression: unsupported node ${mst::class.simpleName}")
	}

	/**
	 * The derivatives of [output] along each of [wrt] (input nodes), as nodes of this graph: reverse mode, each node's
	 * adjoint built once and handed to its operands, so the gradient costs a few times [output] itself, however many
	 * inputs.
	 */
	fun gradient(output: Int, wrt: List<Int>): List<Int> {
		// (The nodes output depends on, in order: operands before what uses them.)
		val order = ArrayList<Int>()
		val seen = HashSet<Int>()
		fun visit(id: Int) {
			if (!seen.add(id)) return
			(nodes[id] as? Apply)?.let { visit(it.a); if (it.b >= 0) visit(it.b) }
			order += id
		}
		visit(output)
		val adjoint = HashMap<Int, Int>()
		adjoint[output] = constant(1.0)
		fun give(id: Int, amount: Int) {
			if (nodes[id] is Const) return
			adjoint[id] = adjoint[id]?.let { add(it, amount) } ?: amount
		}
		for (id in order.asReversed()) {
			val g = adjoint[id] ?: continue
			val node = nodes[id] as? Apply ?: continue
			val a = node.a
			val b = node.b
			when (node.op) {
				Op.ADD -> { give(a, g); give(b, g) }
				Op.SUB -> { give(a, g); give(b, neg(g)) }
				Op.MUL -> { give(a, mul(g, b)); give(b, mul(g, a)) }
				Op.DIV -> { give(a, div(g, b)); give(b, neg(div(mul(g, id), b))) }
				Op.NEG -> give(a, neg(g))
				Op.SQRT -> give(a, div(mul(g, constant(0.5)), id))
				Op.EXP -> give(a, mul(g, id))
				Op.LN -> give(a, div(g, a))
				Op.SIN -> give(a, mul(g, apply(Op.COS, a)))
				Op.COS -> give(a, neg(mul(g, apply(Op.SIN, a))))
				Op.ACOS -> give(a, neg(div(g, apply(Op.SQRT, sub(constant(1.0), mul(a, a))))))
				Op.TANH -> give(a, mul(g, sub(constant(1.0), mul(id, id))))
				Op.CLAMP01 -> give(a, mul(g, apply(Op.INSIDE01, a)))
				Op.INSIDE01 -> {}
				Op.POW -> give(a, mul(g, mul(constant(node.exponent), apply(Op.POW, a, exponent = node.exponent - 1.0))))
			}
		}
		return wrt.map { adjoint[it] ?: constant(0.0) }
	}

	/**
	 * The derivatives of [outputs] along one direction, as nodes of this graph: forward mode, each node's tangent from
	 * its operands' ([seeds]: an input's tangent, a node of this graph; inputs not given have none). One pass costs a few
	 * times [outputs] themselves, and a second direction shares their values (the graph's hash-consing).
	 */
	fun tangent(outputs: List<Int>, seeds: Map<Int, Int>): List<Int> {
		val order = ArrayList<Int>()
		val seen = HashSet<Int>()
		fun visit(id: Int) {
			if (!seen.add(id)) return
			(nodes[id] as? Apply)?.let { visit(it.a); if (it.b >= 0) visit(it.b) }
			order += id
		}
		outputs.forEach(::visit)
		val zero = constant(0.0)
		val tangent = HashMap<Int, Int>()
		for (id in order) {
			when (val node = nodes[id]) {
				is Input -> seeds[id]?.let { tangent[id] = it }
				is Const -> {}
				is Apply -> {
					val ta = tangent[node.a] ?: zero
					val tb = if (node.b >= 0) tangent[node.b] ?: zero else zero
					if (ta == zero && tb == zero) continue
					val a = node.a
					val b = node.b
					tangent[id] = when (node.op) {
						Op.ADD -> add(ta, tb)
						Op.SUB -> sub(ta, tb)
						Op.MUL -> add(mul(ta, b), mul(a, tb))
						Op.DIV -> div(sub(ta, mul(id, tb)), b)
						Op.NEG -> neg(ta)
						Op.SQRT -> div(mul(ta, constant(0.5)), id)
						Op.EXP -> mul(ta, id)
						Op.LN -> div(ta, a)
						Op.SIN -> mul(ta, apply(Op.COS, a))
						Op.COS -> neg(mul(ta, apply(Op.SIN, a)))
						Op.ACOS -> neg(div(ta, apply(Op.SQRT, sub(constant(1.0), mul(a, a)))))
						Op.TANH -> mul(ta, sub(constant(1.0), mul(id, id)))
						Op.CLAMP01 -> mul(ta, apply(Op.INSIDE01, a))
						Op.INSIDE01 -> zero
						Op.POW -> mul(ta, mul(constant(node.exponent), apply(Op.POW, a, exponent = node.exponent - 1.0)))
					}
				}
			}
		}
		return outputs.map { tangent[it] ?: zero }
	}

	companion object {
		fun evaluate(op: Op, x: Double, y: Double, exponent: Double): Double = when (op) {
			Op.ADD -> x + y
			Op.SUB -> x - y
			Op.MUL -> x * y
			Op.DIV -> x / y
			Op.NEG -> -x
			// (As the GLSL: rounding just below 0, by a ring or a throat, is 0.)
			Op.SQRT -> sqrt(maxOf(x, 0.0))
			Op.EXP -> exp(x)
			Op.LN -> ln(x)
			Op.SIN -> sin(x)
			Op.COS -> cos(x)
			Op.ACOS -> acos(x.coerceIn(-1.0, 1.0))
			Op.TANH -> tanh(x)
			Op.CLAMP01 -> x.coerceIn(0.0, 1.0)
			Op.INSIDE01 -> if (x > 0.0 && x < 1.0) 1.0 else 0.0
			Op.POW -> power(x, exponent)
		}

		/** x to a constant power: whole powers by multiplication (exact, and defined for x < 0), else pow. */
		fun power(x: Double, n: Double): Double {
			if (n == floor(n) && abs(n) <= 8.0) {
				var r = 1.0
				repeat(abs(n).toInt()) { r *= x }
				return if (n < 0) 1.0 / r else r
			}
			return x.pow(n)
		}
	}
}
