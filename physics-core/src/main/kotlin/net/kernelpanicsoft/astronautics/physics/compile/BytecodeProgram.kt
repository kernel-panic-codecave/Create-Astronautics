package net.kernelpanicsoft.astronautics.physics.compile

import net.kernelpanicsoft.astronautics.physics.compile.ExpressionGraph.Apply
import net.kernelpanicsoft.astronautics.physics.compile.ExpressionGraph.Const
import net.kernelpanicsoft.astronautics.physics.compile.ExpressionGraph.Input
import net.kernelpanicsoft.astronautics.physics.compile.ExpressionGraph.Op
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.floor
import kotlin.math.sqrt

/** A program compiled to the JVM: its outputs for its inputs, straight-line, primitive. */
fun interface CompiledProgram {
	fun evaluate(values: DoubleArray, out: DoubleArray)
}

/**
 * [Program]s as JVM classes (ASM): one method, `evaluate(double[] values, double[] out)`, every step a local double,
 * arithmetic the JVM's own double instructions, functions Math's (with the GLSL's clamps: sqrt of max(x, 0), acos of a
 * clamped x, tanh), whole powers multiplied out. Loaded as a hidden class through this package's lookup (unloaded with
 * its last use, no class loader of its own). Null where it can't be (ASM missing, a method too large): the program
 * then runs interpreted.
 */
object BytecodeProgram {
	private val counter = AtomicInteger()
	private const val OWNER = "net/kernelpanicsoft/astronautics/physics/compile/Generated"
	private const val INTERFACE = "net/kernelpanicsoft/astronautics/physics/compile/CompiledProgram"

	/** clamp01 and inside01, for the generated code. */
	@JvmStatic fun clamp01(x: Double): Double = if (x < 0.0) 0.0 else if (x > 1.0) 1.0 else x
	@JvmStatic fun inside01(x: Double): Double = if (x > 0.0 && x < 1.0) 1.0 else 0.0
	@JvmStatic fun safeSqrt(x: Double): Double = sqrt(if (x > 0.0) x else 0.0)
	@JvmStatic fun safeAcos(x: Double): Double = acos(if (x < -1.0) -1.0 else if (x > 1.0) 1.0 else x)

	fun compile(program: Program): CompiledProgram? = try {
		val bytes = generate(program)
		val lookup = MethodHandles.lookup().defineHiddenClass(bytes, true)
		lookup.findConstructor(lookup.lookupClass(), MethodType.methodType(Void.TYPE)).invoke() as CompiledProgram
	} catch (e: Throwable) {
		null
	}

	private fun generate(program: Program): ByteArray {
		val graph = program.graph
		val name = "$OWNER${counter.incrementAndGet()}"
		val cw = ClassWriter(ClassWriter.COMPUTE_MAXS or ClassWriter.COMPUTE_FRAMES)
		cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER, name, null, "java/lang/Object", arrayOf(INTERFACE))
		cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null).apply {
			visitCode()
			visitVarInsn(Opcodes.ALOAD, 0)
			visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
			visitInsn(Opcodes.RETURN)
			visitMaxs(0, 0)
			visitEnd()
		}
		val mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "evaluate", "([D[D)V", null, null)
		mv.visitCode()
		// (Locals: 0 this, 1 values, 2 out, then two slots a step.)
		val local = HashMap<Int, Int>()
		var next = 3
		val inputIndex = program.inputs.withIndex().associate { it.value to it.index }
		val helpers = "net/kernelpanicsoft/astronautics/physics/compile/BytecodeProgram"
		fun load(id: Int) = mv.visitVarInsn(Opcodes.DLOAD, local.getValue(id))
		fun math(method: String) = mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Math", method, "(D)D", false)
		fun helper(method: String) = mv.visitMethodInsn(Opcodes.INVOKESTATIC, helpers, method, "(D)D", false)
		for (id in program.steps) {
			when (val node = graph[id]) {
				is Input -> {
					mv.visitVarInsn(Opcodes.ALOAD, 1)
					mv.visitLdcInsn(inputIndex.getValue(node.name))
					mv.visitInsn(Opcodes.DALOAD)
				}
				is Const -> mv.visitLdcInsn(node.value)
				is Apply -> {
					load(node.a)
					when (node.op) {
						Op.ADD -> { load(node.b); mv.visitInsn(Opcodes.DADD) }
						Op.SUB -> { load(node.b); mv.visitInsn(Opcodes.DSUB) }
						Op.MUL -> { load(node.b); mv.visitInsn(Opcodes.DMUL) }
						Op.DIV -> { load(node.b); mv.visitInsn(Opcodes.DDIV) }
						Op.NEG -> mv.visitInsn(Opcodes.DNEG)
						Op.SQRT -> helper("safeSqrt")
						Op.EXP -> math("exp")
						Op.LN -> math("log")
						Op.SIN -> math("sin")
						Op.COS -> math("cos")
						Op.ACOS -> helper("safeAcos")
						Op.TANH -> math("tanh")
						Op.CLAMP01 -> helper("clamp01")
						Op.INSIDE01 -> helper("inside01")
						Op.POW -> {
							val n = node.exponent
							if (n == floor(n) && abs(n) in 1.0..8.0) {
								// (Whole powers multiplied out: exact, and defined below 0.)
								repeat(abs(n).toInt() - 1) { load(node.a); mv.visitInsn(Opcodes.DMUL) }
								if (n < 0) {
									val temp = next
									mv.visitVarInsn(Opcodes.DSTORE, temp)
									mv.visitLdcInsn(1.0)
									mv.visitVarInsn(Opcodes.DLOAD, temp)
									mv.visitInsn(Opcodes.DDIV)
								}
							} else {
								mv.visitLdcInsn(n)
								mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Math", "pow", "(DD)D", false)
							}
						}
					}
				}
			}
			local[id] = next
			mv.visitVarInsn(Opcodes.DSTORE, next)
			next += 2
		}
		for ((k, id) in program.outputs.withIndex()) {
			mv.visitVarInsn(Opcodes.ALOAD, 2)
			mv.visitLdcInsn(k)
			load(id)
			mv.visitInsn(Opcodes.DASTORE)
		}
		mv.visitInsn(Opcodes.RETURN)
		mv.visitMaxs(0, 0)
		mv.visitEnd()
		cw.visitEnd()
		return cw.toByteArray()
	}
}
